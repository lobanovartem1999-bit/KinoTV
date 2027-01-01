package tv.kino.app;

import java.nio.file.*;
import java.io.IOException;
import java.util.Base64;
import java.nio.charset.StandardCharsets;

public class LiftMirrorTest {
    static void reject(String html)throws Exception{
        try{LiftMirror.discover(html);throw new AssertionError();}
        catch(IOException expected){}
    }
    public static void main(String[] args)throws Exception{
        String button="<button id='site-link'>Перейти</button>";
        String handler="document.getElementById('site-link').addEventListener('click', function(){const url=atob('%s'); window.open(url,'_blank');});";
        for(String host:new String[]{"first.example","second.example"}){
            String encoded=Base64.getEncoder().encodeToString(("https://"+host+"/?utm_source=x").getBytes(StandardCharsets.UTF_8));
            String html=button+"atob('AAAA');"+String.format(handler,encoded);
            if(!LiftMirror.discover(html).equals(host))throw new AssertionError();
            reject(button+String.format(handler.replace("site-link","other"),encoded));
        }
        reject("<a id='site-link' href='http://wrong.example'>Перейти</a>");
        reject(button+"atob('AAAA')");
        if(args.length>0)System.out.println(LiftMirror.discover(new String(Files.readAllBytes(Paths.get(args[0])),StandardCharsets.UTF_8)));
    }
}
