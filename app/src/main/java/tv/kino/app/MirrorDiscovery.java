package tv.kino.app;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;

/** Resolve public publisher hints. Never share WebView cookies or follow cross-domain requests. */
final class MirrorDiscovery {
    private static final String[] ROOTS = {"lordfilm.md","hdrezka.se","hdreskaz.top"};
    private static final int TIMEOUT = 2600;
    static String family(String host) {
        if (host==null) return null;
        for (String root : ROOTS) {
            if (host.equals(root)) return root;
            if (host.endsWith("."+root) && host.substring(0,host.length()-root.length()-1)
                    .matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")) return root;
        }
        return null;
    }
    static boolean lordHost(String host) {
        return host!=null && host.length()<=253 &&
            host.matches("(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?[.])?lordfilm[0-9]*[.][a-z]{2,20}");
    }
    static String catalogueDestination(String from,String address) {
        if(!lordHost(from)||address==null||address.length()>2048)return null;
        try {
            URI uri=new URI(address);
            String host=uri.getHost();
            if(host==null||!"https".equalsIgnoreCase(uri.getScheme())||
                    !host.equalsIgnoreCase(uri.getRawAuthority()))return null;
            host=host.toLowerCase(Locale.ROOT);
            return lordHost(host)&&!host.equals(from)?host:null;
        } catch(URISyntaxException invalid){return null;}
    }
    static String destination(String from,String url) {
        String root=family(from);
        if(root==null || url==null || url.length()>2048) return null;
        try {
            URI u=new URI(url);
            String host=u.getHost();
            if(host==null || !"https".equalsIgnoreCase(u.getScheme()) || !host.equalsIgnoreCase(u.getRawAuthority())) return null;
            host=host.toLowerCase(Locale.ROOT);
            return root.equals(family(host)) ? host : null;
        } catch(URISyntaxException ignored) {return null;}
    }
    static List<String> published(String from, String text) {
        Set<String> hosts=new LinkedHashSet<>();
        for(String line:text.split("\n")){
            int colon=line.indexOf(':');
            if(colon<1)continue;
            String field=line.substring(0,colon).trim().toLowerCase(Locale.ROOT);
            if(!field.equals("host") && !field.equals("sitemap"))continue;
            String url=line.substring(colon+1).trim();
            if(field.equals("host") && !url.contains(":"))url="https://"+url;
            String host=destination(from,url);
            if(host!=null)hosts.add(host);
            if(hosts.size()>=3)break;
        }
        return new ArrayList<>(hosts);
    }
    static List<String> read(String origin) {
        if(family(origin)==null)return Collections.emptyList();
        String address="https://"+origin+"/robots.txt";
        String cookie=null;
        for(int i=0;i<2;i++){
            HttpsURLConnection conn=null;
            try {
                conn=(HttpsURLConnection)new URL(address).openConnection();
                conn.setConnectTimeout(TIMEOUT);
                conn.setReadTimeout(TIMEOUT);
                conn.setUseCaches(false);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("Accept","text/plain");
                if(cookie!=null)conn.setRequestProperty("Cookie",cookie);
                int status=conn.getResponseCode();
                if(status>=300 && status<400){
                    String location=conn.getHeaderField("Location");
                    String next=destination(origin,location);
                    if(next!=null && !next.equals(origin))return Collections.singletonList(next);
                    // One ordinary cookie round trip, only to the same URL.
                    String header=conn.getHeaderField("Set-Cookie");
                    if(!address.equals(location)||header==null)break;
                    cookie=header.split(";",2)[0];
                    continue;
                }
                if(status!=200)break;
                try(InputStream stream=conn.getInputStream()){
                    byte[] buf=new byte[16384];
                    int size=0,n;
                    while(size<buf.length && (n=stream.read(buf,size,buf.length-size))>0)size+=n;
                    return published(origin,new String(buf,0,size,StandardCharsets.UTF_8));
                }
            } catch(IOException | IllegalArgumentException ignored){break;}
            finally {if(conn!=null)conn.disconnect();}
        }
        return Collections.emptyList();
    }
}
