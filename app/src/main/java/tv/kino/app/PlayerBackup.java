package tv.kino.app;

import android.content.SharedPreferences;
import java.util.Map;
import java.util.HashMap;
import org.json.JSONObject;

final class PlayerBackup {
    static final String TRANSACTION="restore-transaction";
    static Object value(String key,Object raw){
        if(key.isEmpty()||key.equals(TRANSACTION))throw new IllegalArgumentException();
        if(key.equals("speed")){
            if(raw instanceof Number n&&n.doubleValue()>=.5&&n.doubleValue()<=2)return n.floatValue();
        }else if(key.startsWith("done:")){
            if(raw instanceof Boolean)return raw;
        }else if(key.startsWith("resume-path:")||key.equals("preferredVoice")||key.equals("preferredQuality")){
            if(raw instanceof String)return raw;
        }else if(key.contains("/")&&!key.startsWith("intro:")){
            // The movie key holds the selected episode, the episode key its position.
            if(key.matches(".*#[0-9]+-.*")){
                if(raw instanceof Number n&&n.doubleValue()==n.longValue()&&n.longValue()>=0)return n.longValue();
            }else if(raw instanceof String)return raw;
        }else if(raw instanceof Number n&&n.doubleValue()==n.intValue()){
            int x=n.intValue();
            boolean valid=switch(key){
                case "size" -> x>=0&&x<=2;
                case "scale" -> x==0||x==3||x==4;
                case "color" -> x==-1||x==-256;
                case "countdown" -> x==0||x==5||x==10||x==20;
                case "seek" -> x==5||x==10||x==15||x==30||x==60;
                default -> key.startsWith("intro:")&&x>=0&&x<=120&&x%30==0;
            };
            if(valid)return x;
        }
        throw new IllegalArgumentException("Invalid player preference");
    }
    static Map<String,Object> parse(JSONObject player){
        Map<String,Object> parsed=new HashMap<>();
        player.keys().forEachRemaining(k->parsed.put(k,value(k,player.opt(k))));
        return parsed;
    }
    static boolean replace(SharedPreferences prefs,Map<String,?> values){
        SharedPreferences.Editor edit=prefs.edit().clear();
        for(Map.Entry<String,?> entry:values.entrySet()){
            String key=entry.getKey();Object v=entry.getValue();
            if(v instanceof Integer i)edit.putInt(key,i);
            else if(v instanceof Long l)edit.putLong(key,l);
            else if(v instanceof Float f)edit.putFloat(key,f);
            else if(v instanceof Boolean b)edit.putBoolean(key,b);
            else if(v instanceof String s)edit.putString(key,s);
        }
        return edit.commit();
    }
}
