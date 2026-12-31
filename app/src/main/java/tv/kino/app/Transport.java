package tv.kino.app;

import java.io.*;
import java.util.concurrent.TimeUnit;
import okhttp3.*;

/** Share TCP/TLS sessions, never cookies or response bodies, between requests. */
final class Transport {
    static final OkHttpClient VIDEO=new OkHttpClient.Builder()
        .connectionPool(new ConnectionPool(6,90,TimeUnit.SECONDS))
        .followSslRedirects(false)
        .connectTimeout(8,TimeUnit.SECONDS).readTimeout(12,TimeUnit.SECONDS).build();
    static final OkHttpClient EMBED=VIDEO.newBuilder().followRedirects(false)
        .connectTimeout(5,TimeUnit.SECONDS).readTimeout(6,TimeUnit.SECONDS).build();
    static final OkHttpClient PAGE=EMBED.newBuilder()
        .connectTimeout(2400,TimeUnit.MILLISECONDS).readTimeout(3,TimeUnit.SECONDS).build();
    private static final OkHttpClient WARM=PAGE.newBuilder().callTimeout(2400,TimeUnit.MILLISECONDS).build();

    // Warm the same host used by the embed, without any title, cookies or body.
    static void prepareConnection(Job job){
        Request req=new Request.Builder().url(Playlist.ORIGIN).head().build();
        try(Response ignored=job.get(WARM,req)){
            // Even a server that declines HEAD can keep its TLS session alive.
        }catch(IOException|RuntimeException ignored){}
    }

    // Future.cancel alone does not interrupt a blocking socket read.
    static final class Job {
        private volatile boolean cancelled;
        private volatile Call current;
        Response get(OkHttpClient client,Request req)throws IOException{
            Call call=client.newCall(req);
            current=call;
            if(cancelled || Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            return call.execute();
        }
        void cancel(){
            cancelled=true;
            Call call=current;
            if(call!=null)call.cancel();
        }
    }
    static byte[] read(Response response,int max)throws IOException{
        ResponseBody body=response.body();
        if(body==null || body.contentLength()>max)throw new IOException();
        try(InputStream in=body.byteStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[16384];
            for(int n;(n=in.read(buf))!=-1;){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(out.size()+n>max)throw new IOException();
                out.write(buf,0,n);
            }
            return out.toByteArray();
        }
    }
}
