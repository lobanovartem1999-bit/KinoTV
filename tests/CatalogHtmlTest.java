package tv.kino.app;

import org.jsoup.Jsoup;
import java.nio.charset.Charset;

public final class CatalogHtmlTest {
    private static void check(boolean ok,String message){
        if(!ok)throw new AssertionError(message);
    }
    private static CatalogHtml read(String host,String html){
        String url="https://"+host+"/";
        return CatalogHtml.read(Jsoup.parse(html,url),url,true);
    }
    private static void listing(String host,String block){
        String img="<img src='/placeholder.png' data-src='/poster.jpg' alt='poster'>";
        String link="<a href='/title/5'>Название"+img+"</a>";
        String one=block.formatted(link);
        String html="<main><div id=dle-content>"+one+one+
            one.replace("/title/5","https://different.example/item")+"</div></main>";
        CatalogHtml data=read(host,html);
        check(data!=null&&!data.empty&&data.cards.size()==1,host+" duplicate or foreign link");
        CatalogHtml.Card first=data.cards.get(0);
        check(first.name.equals("Название"),host+" title");
        check(first.image.equals("https://"+host+"/poster.jpg"),host+" poster");
        check(first.url.equals("https://"+host+"/title/5"),host+" url");
        check(read(host,"Ничего не найдено"+"<main>"+one+"</main>").cards.isEmpty(),host+" suggestions");
    }
    public static void main(String[] args){
        listing("mg.lordfilm.md","<div class=th-item><span class=th-title>%s</span></div>");
        listing("serialy.hdrezka.se","<div class=b-content__inline_item><div class=b-content__inline_item-link>%s</div></div>");
        listing("filmix.day","<article class=movie-item><div class=movie-title>%s</div></article>");
        listing("www.zetflix.club","<section class=item><span class=item-card__title>%s</span></section>");
        check(CatalogHtml.charset("filmix.day").equals(Charset.forName("windows-1251")),"Russian titles");
        check(read("filmix.day","<form id=fullsearch><input id=searchinput value='Avatar'></form>").empty,"empty Filmix form");
        check(read("ru3.hdreskaz.top","<div x-intersect></div>")==null,"deferred list must use WebView");
        check(CatalogHtml.endpoint("custom.example")==null,"no blind POST requests");
        System.out.println("Four catalogue formats, encoding, links and fallback passed");
    }
}
