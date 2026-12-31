package tv.kino.app;

import android.app.job.*;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import org.jsoup.Jsoup;
import org.jsoup.Connection;
import org.jsoup.nodes.Element;
import java.net.URI;
import java.util.concurrent.TimeUnit;

public final class PostMirrorJob extends JobService {
    private static final long HOUR = TimeUnit.HOURS.toMillis(1);
    private Thread worker;
    static void schedule(Context context) {
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);
        ComponentName service=new ComponentName(context,PostMirrorJob.class);
        if(scheduler.getPendingJob(401)==null)
            scheduler.schedule(new JobInfo.Builder(401,service).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(HOUR).setPersisted(true).build());
    }
    private static String host(URI uri) {
        String h=uri.getHost();
        if(!"https".equals(uri.getScheme())||h==null||!h.equals(uri.getRawAuthority())||
           !MirrorDiscovery.lordHost(h))return "";
        return h;
    }
    static synchronized void update(SharedPreferences prefs,boolean force) throws Exception {
        long now=System.currentTimeMillis();
        long elapsed=now-prefs.getLong("postAttempt",0);
        if(elapsed>=0 && elapsed<30000)return;
        long age=System.currentTimeMillis()-prefs.getLong("postChecked",0);
        if(!force && age>=0 && age<TimeUnit.MINUTES.toMillis(50))return;
        prefs.edit().putLong("postAttempt",now).apply();
        // Telegram may show only "View in Telegram" for a post. Resolve the
        // last published entry point again even when the preview is unavailable.
        String entry=prefs.getString("postEntry","303.lordfilm64.com");
        try{
            Element post=Jsoup.connect("https://t.me/s/lordfilm/4").timeout(6500).maxBodySize(1000000)
                    .get().selectFirst("[data-post=lordfilm/4]");
            if(post!=null){
                for(Element link:post.select("a.tgme_widget_message_inline_button[href], .tgme_widget_message_text a[href]")){
                    String candidate=host(URI.create(link.absUrl("href")));
                    if(!candidate.isEmpty()){
                        entry=candidate;
                        prefs.edit().putString("postEntry",entry).apply();
                        break;
                    }
                }
            }
        }catch(java.io.IOException | IllegalArgumentException unavailable){
            // The independently reachable entry point can still change its target.
        }
        URI url=URI.create("https://"+entry+"/");
        java.util.Set<URI> visited=new java.util.HashSet<>();
        for(int hop=0;hop<5 && !host(url).isEmpty() && visited.add(url);hop++){
            Connection.Response response=Jsoup.connect(url.toString()).timeout(5000).followRedirects(false)
                    .maxBodySize(16384).ignoreHttpErrors(true).execute();
            if(response.statusCode()==200){
                prefs.edit().putString("postHost",host(url)).putLong("postChecked",System.currentTimeMillis()).apply();
                return;
            }
            String next=response.header("Location");
            if(response.statusCode()/100!=3||next==null)break;
            url=url.resolve(next);
        }
    }
    @Override public boolean onStartJob(JobParameters params){
        worker=new Thread(()->{
            try{update(getSharedPreferences("sources",0),false);}catch(Exception ignored){}
            if(!Thread.currentThread().isInterrupted())jobFinished(params,false);
        },"post-mirror");
        worker.start();return true;
    }
    @Override public boolean onStopJob(JobParameters params){if(worker!=null)worker.interrupt();return true;}
}
