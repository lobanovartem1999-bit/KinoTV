package tv.kino.app;

import android.net.Uri;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import okhttp3.*;
import org.json.*;

final class Lift {
    static final String HOST="liftapp.ink";
    private static final String ROOT="https://"+HOST+"/";
    private static final int SIZE=40;
    private static String get(Transport.Job job,String url,String ref)throws IOException{
        Request.Builder request=new Request.Builder().url(url).header("Referer",ref);
        if(ROOT.equals(url))request.cacheControl(CacheControl.FORCE_NETWORK);
        Request req=request.build();
        try(Response r=job.get(Transport.EMBED,req)){
            if(r.code()!=200)throw new IOException();
            return new String(Transport.read(r,6*1024*1024),StandardCharsets.UTF_8);
        }
    }
    private static String domain(Transport.Job job)throws IOException{
        return LiftMirror.discover(get(job,ROOT,ROOT));
    }
    private static String api(Transport.Job job,String host,String path)throws IOException{
        return get(job,"https://api."+host+path,"https://"+host+"/");
    }
    static JSONObject catalog(Transport.Job job,String type,int page,String query)throws Exception{
        if(page<1||page>5000||query.length()>100||!type.matches("film|serial|home"))throw new IOException();
        String path=query.isEmpty()?"/list?type="+("home".equals(type)?"film&last=true":type)+"&limit="+SIZE+"&page="+page:
            "/search?q="+Uri.encode(query);
        Object raw=new JSONTokener(api(job,domain(job),path)).nextValue();
        JSONArray list=raw instanceof JSONArray rows?rows:((JSONObject)raw).getJSONArray("items");
        JSONArray entries=new JSONArray();
        for(int i=0;i<list.length();i++){
            JSONObject row=list.getJSONObject(i);
            long id=row.optLong("id");
            String name=row.optString("name","");
            if(id<=0||name.isEmpty())continue;
            String poster=row.optString("poster","");
            String info=row.optString("year","");
            for(String key:new String[]{"quality","kp_rating"}){
                String v=row.optString(key,"");
                if(!v.isEmpty()&&!v.equals("0"))info+=" · "+(key.equals("kp_rating")?"КП ":"")+v;
            }
            entries.put(new JSONObject().put("provider","Lift").put("url",ROOT+"info/"+id)
                .put("description",row.optString("description","")).put("genre",row.optString("genre",""))
                .put("rating",row.optString("kp_rating","")).put("name",name).put("image",poster.startsWith("https://")?poster:"").put("info",info));
        }
        return new JSONObject().put("entries",entries).put("next",query.isEmpty()&&list.length()==SIZE?page+1:0);
    }
    static Playlist prepare(String url,Transport.Job job){
        try{
            String path=Uri.parse(url).getPath();
            if(path==null||!path.matches("/info/[0-9]+"))return null;
            String host=domain(job);
            String link=new JSONObject(api(job,host,path)).getString("iframe_uri");
            String origin="https://embed."+host+"/";
            if(!link.startsWith(origin+"embed/movie/"))return null;
            Playlist data=Playlist.parse(get(job,link,"https://"+host+"/"),origin);
            return data.items.isEmpty()?null:data;
        }catch(Exception e){return null;}
    }
}
