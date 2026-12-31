package tv.kino.app;

import okhttp3.*;
import java.util.Arrays;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

// JVM test with an in-memory transport. No live URLs or media required.
public class SegmentGuardTest {
    static final String A="https://a.interkh.com/", B="https://b.interkh.com/";
    static final String INDEX="index-v1.m3u8", SEG="seg-145-v1.ts";
    static final byte[] clean=new byte[4096], ad=new byte[4096];
    static int mode, calls;
    static Response serve(Interceptor.Chain chain) throws IOException {
        Request req=chain.request();
        String url=req.url().toString();
        byte[] body=ad;
        if(url.endsWith("master.m3u8")){
            body=(A+INDEX+"\n"+B+INDEX+"\n").getBytes(StandardCharsets.UTF_8);
        }else if(url.equals(B+INDEX)){
            body=(SEG+"?copy=2\n#EXT-X-ENDLIST\n").getBytes(StandardCharsets.UTF_8);
        }else if(url.equals(B+SEG+"?copy=2")){
            calls++;
            if(mode==2)throw new IOException("offline");
            if(mode==0)body=clean;
        }else if(mode==3)body=clean;
        return new Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200)
            .message("OK").body(ResponseBody.create(body,null)).build();
    }
    static byte[] read(OkHttpClient c,String path)throws IOException{
        try(Response r=c.newCall(new Request.Builder().url(A+path)
                .header("Referer",Playlist.ORIGIN).build()).execute()){return r.body().bytes();}
    }
    public static void main(String[] args)throws Exception{
        for(byte[] b:new byte[][]{clean,ad})b[0]=b[188]=b[376]=0x47;
        ad[457+2]=1;ad[457+3]=0x65;
        String id="f6f0fe05363128d09711cde89d331fbf";
        for(int i=0;i<16;i++)ad[467+i]=(byte)Integer.parseInt(id.substring(i*2,i*2+2),16);
        OkHttpClient raw=new OkHttpClient.Builder().addInterceptor(SegmentGuardTest::serve).build();
        OkHttpClient client=new OkHttpClient.Builder().addInterceptor(new SegmentGuard(raw))
            .addInterceptor(SegmentGuardTest::serve).build();
        read(client,"master.m3u8");
        for(mode=0;mode<4;mode++){
            calls=0;
            byte[] result=read(client,SEG);
            if(!Arrays.equals(result,mode==0||mode==3?clean:ad)||calls!=(mode==3?0:1))
                throw new AssertionError("case "+mode);
        }
        System.out.println("SegmentGuard OK");
    }
}
