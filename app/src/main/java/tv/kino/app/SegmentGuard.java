package tv.kino.app;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.*;
import okhttp3.*;

/** Datavex VOD only. Never skip time or invent signed segment URLs. */
final class SegmentGuard implements Interceptor {
    private static final Pattern TRACK=Pattern.compile("(?m)^(https://[^\\s]+)|URI=\"(https://[^\"]+)\"");
    private static final int LIMIT=512*1024;
    private final OkHttpClient backup;
    private final Map<String,HttpUrl> mirrors=bounded(64);
    private final Map<HttpUrl,Map<String,HttpUrl>> playlists=bounded(12);

    private static <K,V> Map<K,V> bounded(int limit){
        return Collections.synchronizedMap(new LinkedHashMap<K,V>(){
            protected boolean removeEldestEntry(Map.Entry<K,V> e){return size()>limit;}
        });
    }
    SegmentGuard(OkHttpClient client){
        backup=client.newBuilder().callTimeout(4,TimeUnit.SECONDS).followRedirects(false).build();
    }
    private static boolean allowed(HttpUrl url){
        return url!=null && url.isHttps() && url.port()==443 && url.host().endsWith(".interkh.com")
            && url.username().isEmpty() && url.password().isEmpty();
    }
    private static String key(HttpUrl url){return url.host()+url.encodedPath();}
    private void master(String text){
        Map<String,HttpUrl> first=new HashMap<>();
        Matcher matcher=TRACK.matcher(text);
        while(matcher.find()){
            HttpUrl track=HttpUrl.parse(matcher.group(1)!=null?matcher.group(1):matcher.group(2));
            if(!allowed(track) || !track.encodedPath().endsWith(".m3u8"))continue;
            HttpUrl other=first.putIfAbsent(track.encodedPath(),track);
            if(other!=null && !other.host().equals(track.host())){
                mirrors.put(key(track),other);
                mirrors.put(key(other),track);
            }
        }
    }
    private Response fetch(HttpUrl url) throws IOException {
        return backup.newCall(new Request.Builder().url(url).header("Referer",Playlist.ORIGIN).build()).execute();
    }
    private HttpUrl alternative(HttpUrl segment,HttpUrl index) throws IOException {
        Map<String,HttpUrl> entries=playlists.get(index);
        if(entries==null){
            try(Response r=fetch(index)){
                if(r.code()!=200)return null;
                String text=r.peekBody(LIMIT).string();
                if(!text.contains("#EXT-X-ENDLIST") || text.contains("#EXT-X-KEY"))return null;
                entries=new HashMap<>();
                for(String line:text.split("\\r?\\n")){
                    if(line.isEmpty() || line.startsWith("#"))continue;
                    HttpUrl target=index.resolve(line);
                    if(allowed(target) && target.host().equals(index.host()))
                        entries.put(target.encodedPath(),target);
                }
                playlists.put(index,entries);
            }
        }
        return entries.get(segment.encodedPath());
    }

    // IDR payload following the variable slice header of the two known Lift encodes.
    static boolean lift(byte[] b){
        for(int i=0;i+26<=b.length;i++){
            if(b[i]!=0 || b[i+1]!=0 || b[i+2]!=1 || b[i+3]!=0x65)continue;
            long a=0,c=0;
            for(int j=0;j<8;j++){
                a=(a<<8)|(b[i+10+j]&255);
                c=(c<<8)|(b[i+18+j]&255);
            }
            if((a==0xf6f0fe05363128d0L && c==0x9711cde89d331fbfL) ||
               (a==0xe103f814d8ee63bcL && c==0xb55cb91b712974cdL))return true;
        }
        return false;
    }
    // Read the ADTS sample rate index only from an AAC PES payload.
    static int rate(byte[] b){
        for(int i=0;i+12<b.length;i++){
            if(b[i]!=0 || b[i+1]!=0 || b[i+2]!=1 || (b[i+3]&0xe0)!=0xc0)continue;
            int p=i+9+(b[i+8]&255);
            if(p+2<b.length && b[p]==-1 && (b[p+1]&0xf6)==0xf0)return (b[p+2]>>2)&15;
        }
        return -1;
    }
    private final Map<String,Boolean> expects48=bounded(32);
    @Override public Response intercept(Chain chain) throws IOException {
        Request request=chain.request();
        Response original=chain.proceed(request);
        HttpUrl url=request.url();
        if(!allowed(url) || original.code()!=200 || request.header("Range")!=null ||
           !Playlist.ORIGIN.equals(request.header("Referer")))return original;
        Response candidate=null;
        try{
            String path=url.encodedPath();
            if(path.endsWith("/master.m3u8")){
                master(original.peekBody(LIMIT).string());
                return original;
            }
            if(path.matches(".*/index-a[0-9]+[.]m3u8")){
                String text=original.peekBody(LIMIT).string();
                // 469 and 468 AAC frames at 48 kHz, rounded to milliseconds.
                expects48.put(key(url),text.contains("#EXTINF:10.005,") && text.contains("#EXTINF:9.984,"));
                return original;
            }
            if(!path.matches(".*/seg-[0-9]+-[av][0-9]+[.]ts"))return original;
            String track=path.substring(path.lastIndexOf('-')+1,path.length()-3);
            boolean audio=track.startsWith("a");
            String index=key(url.resolve("index-"+track+".m3u8"));
            HttpUrl mirror=mirrors.get(index);
            if(mirror==null)return original;
            byte[] head=original.peekBody(4096).bytes();
            if(audio ? !Boolean.TRUE.equals(expects48.get(index)) || rate(head)!=4 : !lift(head))return original;
            HttpUrl target=alternative(url,mirror);
            if(target==null || chain.call().isCanceled())return original;
            candidate=fetch(target);
            if(candidate.code()!=200)return original;
            byte[] next=candidate.peekBody(4096).bytes();
            if(next.length<4096 || next[0]!=0x47 || next[188]!=0x47 || next[376]!=0x47 ||
               (audio ? rate(next)!=3 : lift(next)))return original;
            original.close();
            Response result=candidate;
            candidate=null;
            return result;
        }catch(IOException ignored){
            return original;
        }finally{
            if(candidate!=null)candidate.close();
        }
    }
}
