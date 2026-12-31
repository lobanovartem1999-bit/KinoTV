package tv.kino.app;

import java.util.*;

public final class MirrorDiscoveryTest {
    private static void check(boolean value) {
        if(!value)throw new AssertionError();
    }
    public static void main(String[] args) {
        String origin="mg.lordfilm.md";
        check(MirrorDiscovery.published(origin,
            "Host: films.lordfilm.md\r\nSitemap: https://films.lordfilm.md/sitemap.xml\r\n"+
            "# Host: https://fake.lordfilm.md\nSitemap: https://other.example/map.xml")
            .equals(Collections.singletonList("films.lordfilm.md")));
        check("fresh.hdrezka.se".equals(MirrorDiscovery.destination("hdrezka.se","https://fresh.hdrezka.se/robots.txt")));
        check("tv.hdreskaz.top".equals(MirrorDiscovery.destination("ru3.hdreskaz.top","https://tv.hdreskaz.top/")));
        for(String url:new String[]{"https://lordfilm.md.example/","https://notlordfilm.md/",
                "https://x.lordfilm.md@other.example/", "https://name@x.lordfilm.md/",
                "http://films.lordfilm.md/", "https://x.y.lordfilm.md/","https://hdrezka.se/",
                "https://x.lordfilm.md:8888/", "https://127.0.0.1/","//x.lordfilm.md","broken"}){
            check(MirrorDiscovery.destination(origin,url)==null);
        }
        check(MirrorDiscovery.destination("example.org","https://mg.lordfilm.md/")==null);
        String old="rh.lordfilm5.pro";
        check("rm.lordfilm5.pro".equals(MirrorDiscovery.catalogueDestination(old,"https://rm.lordfilm5.pro/filmy/")));
        check("rm.lordfilm5.pro".equals(MirrorDiscovery.catalogueDestination("303.lordfilm64.com","https://rm.lordfilm5.pro/")));
        for(String url:new String[]{"https://rm.lordfilm5.pro.evil.example/", "http://rm.lordfilm5.pro/",
                "https://rm.lordfilm5.pro@other.example/", "https://other.example@rm.lordfilm5.pro/",
                "https://rm.lordfilm5.pro:444/", "https://rh.lordfilm5.pro/","https://127.0.0.1/"})
            check(MirrorDiscovery.catalogueDestination(old,url)==null);
        System.out.println("Publisher rules passed");
    }
}
