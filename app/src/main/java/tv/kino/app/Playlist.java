package tv.kino.app;

import android.net.Uri;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.nio.charset.StandardCharsets;
import okhttp3.Request;
import okhttp3.Response;
import org.json.*;

/** Read only playlists explicitly supplied by a supported embed. No script evaluation. */
final class Playlist {
    static final String ORIGIN="https://api.datavex.ws/";
    private static final Pattern EMBED=Pattern.compile("/embed/movie/[0-9]+/?");
    private static final Pattern HOST=Pattern.compile("[A-Za-z0-9.-]+[.][a-zA-Z]{2,}");
    private static final Pattern MEDIA=Pattern.compile("(?i).*\\.(m3u8|mpd|mp4|webm)");
    static final class Item {
        final int season;
        final String episode, url;
        String alternate;
        long introStart=-1,introEnd=-1,creditsStart=-1;
        void markers(Object intro,Object credits){
            if(intro instanceof JSONObject times){
                introStart=seconds(times.opt("start"));introEnd=seconds(times.opt("end"));
            }
            creditsStart=seconds(credits instanceof JSONObject times?times.opt("start"):credits);
        }
        private static long seconds(Object value){
            if(!(value instanceof Number n))return -1;
            double seconds=n.doubleValue();
            return seconds>=0 && seconds<86400?(long)(seconds*1000):-1;
        }
        final List<String> names=new ArrayList<>();
        Item(int season,String episode,String url,JSONObject audio){
            this.season=season;this.episode=episode;this.url=url;
            JSONArray labels=audio==null?null:audio.optJSONArray("names");
            if(labels!=null)for(int i=0;i<Math.min(64,labels.length());i++)names.add(labels.optString(i));
        }
    }
    final List<Item> items=new ArrayList<>();
    final String origin;
    Playlist(String origin){this.origin=origin;}
    static boolean supported(String url){
        Uri u=Uri.parse(url);
        return "https".equals(u.getScheme()) && "api.datavex.ws".equals(u.getEncodedAuthority())
               && u.getPath()!=null && EMBED.matcher(u.getPath()).matches();
    }
    static String fetch(String url,String referer,Transport.Job job) throws IOException {
        if(!supported(url))throw new IOException();
        Request req=new Request.Builder().url(url).header("Referer",referer).build();
        try(Response r=job.get(Transport.EMBED,req)){
            if(r.code()!=200)throw new IOException();
            return new String(Transport.read(r,6*1024*1024),StandardCharsets.UTF_8);
        }
    }
    static boolean media(String url){
        if(!url.startsWith("https://"))return false;
        Uri u=Uri.parse(url);
        return "https".equals(u.getScheme()) && u.getHost()!=null && u.getHost().equals(u.getEncodedAuthority())
            && HOST.matcher(u.getHost()).matches() && u.getPath()!=null
            && MEDIA.matcher(u.getPath()).matches();
    }
    private static Object field(String src,String key)throws JSONException{
        Matcher m=Pattern.compile("(?m)^\\s*"+key+"\\s*:\\s*").matcher(src);
        if(!m.find())return null;
        return new JSONTokener(src.substring(m.end())).nextValue();
    }
    static Playlist parse(String html)throws JSONException{
        return parse(html,ORIGIN);
    }
    static Playlist parse(String html,String origin)throws JSONException{
        Playlist result=new Playlist(origin);
        int start=html.lastIndexOf("makePlayer({");
        if(start<0)return result;
        String config=html.substring(start);
        if(Boolean.TRUE.equals(field(config,"blocked")))return result;
        Object list=field(config,"seasons");
        if(list instanceof JSONArray seasons){
            TreeMap<Integer,List<Item>> sorted=new TreeMap<>();
            for(int i=0;i<seasons.length();i++){
                JSONObject season=seasons.getJSONObject(i);
                if(season.optBoolean("blocked"))continue;
                int num=season.getInt("season");
                JSONArray episodes=season.getJSONArray("episodes");
                for(int j=0;j<episodes.length();j++){
                    JSONObject e=episodes.getJSONObject(j);
                    if(e.optBoolean("blocked"))continue;
                    String url=e.optString("hls",""),dash=e.optString("dash","");
                    boolean hasDash=media(dash);
                    if(!media(url)){
                        if(!hasDash)continue;
                        url=dash;
                    }
                    Item item=new Item(num,e.optString("episode",String.valueOf(j+1)),url,e.optJSONObject("audio"));
                    item.markers(e.opt("intro"),e.opt("credits"));
                    if(hasDash&&!url.equals(dash))item.alternate=dash;
                    sorted.computeIfAbsent(num,k->new ArrayList<>()).add(item);
                }
            }
            for(List<Item> row:sorted.values())result.items.addAll(row);
        }else{
            Object link=field(config,"hls");
            if(!(link instanceof String first)||!media(first))link=field(config,"dash");
            if(link instanceof String url && media(url)){
                Object audio=field(config,"audio");
                Item item=new Item(0,"",url,audio instanceof JSONObject a?a:null);
                try{item.markers(field(config,"intro"),field(config,"credits"));}catch(JSONException ignored){}
                if(field(config,"dash") instanceof String dash && media(dash)&&!dash.equals(url))item.alternate=dash;
                result.items.add(item);
            }
        }
        return result;
    }
}
