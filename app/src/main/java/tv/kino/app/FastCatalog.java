package tv.kino.app;

import android.content.Context;
import android.net.Uri;
import android.util.LruCache;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import android.webkit.CookieManager;
import android.webkit.WebResourceResponse;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import okhttp3.FormBody;
import okhttp3.Request;
import okhttp3.Response;
import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

final class FastCatalog {
    private final Context app;
    private final LruCache<String,String> posterOrigins=new LruCache<>(600);
    private final String browserAgent;
    private final Set<String> liveCatalogues=ConcurrentHashMap.newKeySet();

    // Only the exact HTTPS images from this catalogue can use its session.
    void registerPosters(String host,JSONObject catalogue){
        JSONArray entries=catalogue.optJSONArray("entries");
        if(entries==null)return;
        if(!catalogue.has("cachedAt") && entries.length()>0)liveCatalogues.add(host);
        String origin="https://"+host+"/";
        for(int i=0;i<entries.length();i++){
            JSONObject item=entries.optJSONObject(i);
            if(item==null)continue;
            String image=item.optString("image","");
            if(image.startsWith(origin))posterOrigins.put(image,origin);
        }
    }
    volatile boolean small;
    private final DeviceTier detected;
    volatile DeviceTier tier;
    private volatile boolean playing;
    private final Set<Transport.Job> posters=ConcurrentHashMap.newKeySet();
    void playback(boolean value){
        playing=value;
        if(value)for(Transport.Job job:posters)job.cancel();
    }
    private final Map<String,Long> dynamic=new java.util.concurrent.ConcurrentHashMap<>();
    private volatile long generation;
    private final ExecutorService disk;
    private final AtomicInteger pending=new AtomicInteger();
    private final LruCache<String,LibraryDb.Entry> images=new LruCache<>(2*1024*1024){
        @Override protected int sizeOf(String key, LibraryDb.Entry e){return e.body.length+256;}
    };
    void trim(){images.evictAll();}
    void mode(boolean light){
        small=light;
        tier=light?DeviceTier.LIGHT:detected;
        images.resize(tier.imageKiB*1024);
    }
    FastCatalog(Context context,ExecutorService executor){
        disk=executor;
        app=context.getApplicationContext();
        browserAgent=android.webkit.WebSettings.getDefaultUserAgent(context);
        detected=DeviceTier.detect(app);
        mode(app.getSharedPreferences("sources",0).getBoolean("light",detected==DeviceTier.LIGHT));
    }
    private LibraryDb.Store db(){return LibraryDb.open(app);}
    synchronized void clear(){
        generation++;trim();posterOrigins.evictAll();liveCatalogues.clear();
        try{db().clear();}catch(RuntimeException ignored){}
    }
    private LibraryDb.Entry find(String key,long age){
        long now=System.currentTimeMillis();
        try{return db().get(key,now-age,now);}catch(RuntimeException e){return null;}
    }
    private synchronized void put(long version,String url,String kind,byte[] body,int limit){
        if(version!=generation || body.length>256*1024)return;
        LibraryDb.Entry e=new LibraryDb.Entry();
        e.url=url;e.kind=kind;e.stamp=System.currentTimeMillis();e.body=body;
        try{db().save(e,limit);}catch(RuntimeException ignored){}
    }
    void savePage(String url,String data){
        long version=generation;
        disk.execute(()->put(version,"page:"+url,"page",data.getBytes(StandardCharsets.UTF_8),small?12:32));
    }
    JSONObject page(String url,boolean fresh,Transport.Job job) {
        if(!fresh){
            Uri u=Uri.parse(url);
            String host=u.getEncodedAuthority();
            boolean home="/".equals(u.getPath()) && u.getQuery()==null;
            // A saved listing alone cannot establish the WebView session for
            // uncached artwork on a dynamic mirror. Open its root once per run.
            if(home && !CatalogHtml.supported(host) && !liveCatalogues.contains(host))return null;
            LibraryDb.Entry e=find("page:"+url,home && CatalogHtml.supported(host)?86400000:180000);
            if(e!=null)try{return new JSONObject(new String(e.body,StandardCharsets.UTF_8)).put("cachedAt",e.stamp);}catch(JSONException ignored){}
        }
        try{
            Document doc=document(url,job);
            return doc==null?null:convert(CatalogHtml.read(doc,url,false));
        }catch(Exception ignored){return null;}
    }
    private static JSONObject convert(CatalogHtml data)throws JSONException{
        if(data==null)return null;
        JSONArray entries=new JSONArray();
        for(CatalogHtml.Card card:data.cards)
            entries.put(new JSONObject().put("name",card.name).put("url",card.url)
                    .put("description",card.description).put("genre",card.genre).put("rating",card.rating)
                    .put("info",card.info).put("image",card.image));
        return new JSONObject().put("entries",entries).put("brand",data.title)
                .put("films",data.films).put("series",data.series).put("canonical",data.canonical)
                .put("search",data.search).put("empty",data.empty).put("next",data.next);
    }
    JSONObject search(String host,String query,Transport.Job job){
        String path=CatalogHtml.endpoint(host);
        if(path==null)return null;
        String url="https://"+host+path;
        try{
            FormBody form=new FormBody.Builder(CatalogHtml.charset(host)).add("do","search")
                .add("subaction","search").add("story",query).build();
            byte[] html=request(url,null,job,form);
            if(html==null)return null;
            Document doc=Jsoup.parse(new String(html,CatalogHtml.charset(host)),url);
            return convert(CatalogHtml.read(doc,url,true));
        }catch(Exception unavailable){return null;}
    }
    private Document document(String url,Transport.Job job)throws IOException{
        String host=Uri.parse(url).getHost();
        if(!(CatalogHtml.supported(host)||liveCatalogues.contains(host)&&MirrorDiscovery.lordHost(host)) || dynamic.getOrDefault(host,0L)>System.currentTimeMillis())return null;
        byte[] source=request(url,null,job,null);
        if(source==null){dynamic.put(host,System.currentTimeMillis()+90000);return null;}
        return Jsoup.parse(new String(source,CatalogHtml.charset(host)),url);
    }
    Playlist prepare(String url,Transport.Job job){
        try{
            Document doc=document(url,job);
            if(doc==null)return null;
            for(Element frame:doc.select("iframe[src],.ps-item[data-src],[data-iframe]:not(.trail)")){
                String link=frame.absUrl(frame.hasAttr("data-iframe")?"data-iframe":frame.hasAttr("data-src")?"data-src":"src");
                if(!Playlist.supported(link))continue;
                if(Thread.currentThread().isInterrupted())return null;
                Playlist list=Playlist.parse(Playlist.fetch(link,"https://"+Uri.parse(url).getHost()+"/",job));
                if(!list.items.isEmpty())return list;
            }
        }catch(Exception ignored){}
        return null;
    }
    private void cache(long version,String url,LibraryDb.Entry e){
        if(version==generation){
            images.put(url,e);
            if(version!=generation)images.remove(url);
        }
    }
    WebResourceResponse poster(String url){
        if(playing)return blocked();
        long version=generation;
        LibraryDb.Entry e=images.get(url);
        if(e==null){
            e=find("image:"+url,7L*86400000);
            if(e!=null)cache(version,url,e);
        }
        if(e!=null)return new WebResourceResponse(e.kind,null,new ByteArrayInputStream(e.body));
        String origin=posterOrigins.get(url);
        if(origin==null)return null;
        Transport.Job job=new Transport.Job();
        posters.add(job);
        try{
            if(playing)return blocked();
            byte[] data=request(url,origin,job,null);
            if(playing)return blocked();
            if(data==null||data.length<12)return null;
            String mime;
            if(data[0]==(byte)0xff && data[1]==(byte)0xd8)mime="image/jpeg";
            else if(data[0]==(byte)137 && data[1]=='P')mime="image/png";
            else if(data[0]=='R'&&data[8]=='W')mime="image/webp";
            else return null;
            if(data.length<=256*1024){
                LibraryDb.Entry image=new LibraryDb.Entry();
                image.kind=mime;image.body=data;
                cache(version,url,image);
                // Never wait on SQLite while the first row is being painted.
                if(pending.incrementAndGet()<=(small?4:12)){
                    try{disk.execute(()->{
                        try{put(version,"image:"+url,mime,data,small?48:128);}
                        finally{pending.decrementAndGet();}
                    });}catch(RejectedExecutionException closed){pending.decrementAndGet();}
                }else pending.decrementAndGet();
            }
            return new WebResourceResponse(mime,null,new ByteArrayInputStream(data));
        }catch(Exception ignored){return playing?blocked():null;}
        finally{posters.remove(job);}
    }
    private WebResourceResponse blocked(){
        // Returning null here would make Chromium issue the same network request.
        return new WebResourceResponse("text/plain","utf-8",503,"Paused",null,new ByteArrayInputStream(new byte[0]));
    }
    // Public, same-host requests only. Redirects to other origins go through the normal mirror flow.
    private byte[] request(String url,String posterOrigin,Transport.Job job,FormBody form)throws IOException{
        if(!url.startsWith("https://"))return null;
        Uri uri=Uri.parse(url);
        boolean image=posterOrigin!=null;
        if(image){
            if(!posterOrigin.equals("https://"+uri.getEncodedAuthority()+"/"))return null;
        }else if(!CatalogHtml.supported(uri.getEncodedAuthority())&&
            !(liveCatalogues.contains(uri.getEncodedAuthority())&&MirrorDiscovery.lordHost(uri.getEncodedAuthority())))return null;
        for(int pass=0;pass<2;pass++){
            Request.Builder request=new Request.Builder().url(url);
            if(image)request.header("Referer",posterOrigin).header("User-Agent",browserAgent)
                    .header("Accept","image/webp,image/*,*/*;q=0.8");
            if(form!=null)request.post(form);
            String cookies=CookieManager.getInstance().getCookie(url);
            if(cookies!=null)request.header("Cookie",cookies);
            try(Response c=job.get(Transport.PAGE,request.build())){
                if(c.code()==302 && url.equals(c.header("Location")) && c.header("Set-Cookie")!=null){
                    CookieManager.getInstance().setCookie(url,c.header("Set-Cookie"));continue;
                }
                if(c.code()!=200)return null;
                return Transport.read(c,image?512*1024:1024*1024);
            }
        }
        return null;
    }
}
