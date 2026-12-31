package tv.kino.app;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.provider.Settings;
import android.widget.*;
import androidx.core.content.FileProvider;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

@SuppressWarnings("deprecation")
final class Updates {
    private final Activity a;
    private final SharedPreferences prefs;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private boolean busy,waiting;
    private final File apk;
    Updates(Activity activity,SharedPreferences settings){
        a=activity;prefs=settings;
        apk=new File(a.getCacheDir(),"updates/KinoTV.apk");
    }
    void close(){worker.shutdownNow();}
    private void note(String text){Toast.makeText(a,text,Toast.LENGTH_LONG).show();}
    private boolean visible(){return !a.isFinishing()&&!a.isDestroyed()&&a.hasWindowFocus();}
    private String feed(){return prefs.getString("feed","");}
    void settings(){
        if(busy){note("Идёт проверка или загрузка");return;}
        EditText url=new EditText(a);
        url.setSingleLine();url.setHint("https://…/release.json");url.setText(feed());
        new AlertDialog.Builder(a).setTitle("Обновления · 0.9.0")
            .setMessage("Адрес файла релизов HTTPS. После сохранения проверяем при запуске раз в сутки. Пустое поле отключает проверку.")
            .setView(url).setNegativeButton("Назад",null)
            .setPositiveButton("Сохранить и проверить",(d,i)->{
                String value=url.getText().toString().trim();
                if(!value.isEmpty()&&!safe(value)){note("Нужен адрес HTTPS");return;}
                prefs.edit().putString("feed",value).remove("checked").apply();
                if(value.isEmpty())note("Проверка отключена");else check(true);
            }).show();
    }
    private static boolean safe(String url){
        Uri u=Uri.parse(url);
        return "https".equals(u.getScheme())&&u.getHost()!=null&&u.getUserInfo()==null&&url.length()<2048;
    }
    private static void fetch(String address,OutputStream out,int limit,MessageDigest hash)throws Exception{
        for(int i=0;i<5;i++){
            if(!safe(address))throw new IOException();
            URL url=new URL(address);
            HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(12000);
            try{
                int code=c.getResponseCode();
                if(code>=300&&code<400){address=new URL(url,c.getHeaderField("Location")).toString();continue;}
                if(code!=200)throw new IOException();
                try(InputStream in=c.getInputStream()){
                    byte[] buf=new byte[16384];
                    for(int n;(n=in.read(buf))!=-1;){
                        if((limit-=n)<0||Thread.currentThread().isInterrupted())throw new IOException();
                        if(hash!=null)hash.update(buf,0,n);
                        out.write(buf,0,n);
                    }
                }
                return;
            }finally{c.disconnect();}
        }
        throw new IOException();
    }
    private PackageInfo current()throws Exception{
        return a.getPackageManager().getPackageInfo(a.getPackageName(),PackageManager.GET_SIGNATURES);
    }
    void check(boolean manual){
        String address=feed();
        if(busy||address.isEmpty()||(!manual&&System.currentTimeMillis()-prefs.getLong("checked",0)<86400000))return;
        busy=true;
        worker.execute(()->{
            try{
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                fetch(address,data,65536,null);
                JSONObject info=new JSONObject(data.toString(StandardCharsets.UTF_8.name()));
                int code=info.getInt("versionCode");
                String url=info.getString("apk"),sha=info.getString("sha256"),changes=info.optString("changes");
                if(!safe(url)||!sha.matches("[a-fA-F0-9]{64}"))throw new IOException();
                boolean newer=code>current().versionCode;
                a.runOnUiThread(()->{
                    busy=false;
                    if(!visible())return;
                    prefs.edit().putLong("checked",System.currentTimeMillis()).apply();
                    if(!newer){if(manual)note("Установлена актуальная версия");return;}
                    new AlertDialog.Builder(a).setTitle("Доступна версия "+info.optString("versionName",String.valueOf(code)))
                        .setMessage(changes).setNegativeButton("Позже",null)
                        .setPositiveButton("Скачать",(d,i)->download(url,sha,code)).show();
                });
            }catch(Exception e){a.runOnUiThread(()->{busy=false;if(manual&&!a.isDestroyed())note("Не удалось проверить файл релиза");});}
        });
    }
    private void download(String url,String sha,int code){
        busy=true;note("Загружаем обновление…");
        worker.execute(()->{
            try{
                MessageDigest hash=MessageDigest.getInstance("SHA-256");
                apk.getParentFile().mkdirs();
                try(FileOutputStream out=new FileOutputStream(apk)){fetch(url,out,64<<20,hash);}
                StringBuilder hex=new StringBuilder();
                for(byte b:hash.digest())hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
                if(!sha.equalsIgnoreCase(hex.toString()))throw new IOException();
                PackageInfo old=current(),next=a.getPackageManager().getPackageArchiveInfo(apk.getPath(),PackageManager.GET_SIGNATURES);
                if(next==null||!old.packageName.equals(next.packageName)||next.versionCode!=code||code<=old.versionCode||
                    old.signatures==null||old.signatures.length==0||!Arrays.equals(old.signatures,next.signatures))throw new IOException();
                a.runOnUiThread(()->{busy=false;if(!a.isDestroyed())install();});
            }catch(Exception e){
                apk.delete();a.runOnUiThread(()->{busy=false;if(!a.isDestroyed())note("Ошибка загрузки или проверки APK");});
            }
        });
    }
    void resume(){if(waiting){waiting=false;if(a.getPackageManager().canRequestPackageInstalls())install();else note("Установка не разрешена");}}
    private void install(){
        try{
            if(!a.getPackageManager().canRequestPackageInstalls()){
                waiting=true;
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));
                return;
            }
            Uri uri=FileProvider.getUriForFile(a,"tv.kino.app.updates",apk);
            a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(RuntimeException e){waiting=false;note("Системная установка недоступна");}
    }
}
