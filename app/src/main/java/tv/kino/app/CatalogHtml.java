package tv.kino.app;

import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/** Public HTML only. A response without a recognizable list falls back to the site view. */
final class CatalogHtml {
    static boolean supported(String host){
        return MirrorDiscovery.family(host)!=null || "filmix.day".equals(host) || "www.zetflix.club".equals(host);
    }
    static Charset charset(String host){
        return "filmix.day".equals(host)?Charset.forName("windows-1251"):StandardCharsets.UTF_8;
    }
    static String endpoint(String host){
        if("lordfilm.md".equals(MirrorDiscovery.family(host)))return "/search-result/";
        if("filmix.day".equals(host)||"www.zetflix.club".equals(host))return "/";
        return null;
    }
    static final class Card {
        final String name,url,info,image;
        String description,genre,rating;
        Card(String n,String u,String i,String img){name=n;url=u;info=i;image=img;}
    }
    final List<Card> cards=new ArrayList<>();
    String title,films="",series="",canonical="",next="";
    boolean search,empty;
    private static String text(Element e){
        if(e==null)return "";
        String s=e.text().trim();
        return s.substring(0,Math.min(s.length(),160));
    }
    private static String local(Element a,String root){
        if(a==null)return "";
        String link=a.absUrl("href");
        return link.startsWith(root) && link.length()<2048 && !link.contains("#")?link:"";
    }
    static CatalogHtml read(Document doc,String url,boolean query){
        String host=URI.create(url).getHost(),root="https://"+host+"/";
        CatalogHtml data=new CatalogHtml();
        data.title=doc.title();
        String kind="lordfilm.md".equals(MirrorDiscovery.family(host))?".th-item":
            "filmix.day".equals(host)?"article.movie-item":
            "www.zetflix.club".equals(host)?"main .item, #dle-content .item":
            ".b-content__inline_item,.th-item,.poster";
        Element scope=doc.selectFirst("#dle-content");
        if(scope==null||scope.selectFirst(kind)==null)scope=doc;
        Set<String> seen=new HashSet<>();
        for(Element block:scope.select(kind)){
            if(block.closest("aside,footer,header,.sidebar,.sb,.carou")!=null)continue;
            Element a=block.selectFirst("a.th-in[href],.movie-title a[href],.b-content__inline_item-link a[href],a.item-card__title[href],a.item-poster__title[href],a.poster__title[href]");
            if(a==null)a=block.selectFirst("a[href]:has(img)");
            String link=local(a,root);
            Element img=block.selectFirst("img");
            if(link.isEmpty()||link.equals(url)||img==null||seen.contains(link))continue;
            String name=text(block.selectFirst(".th-title,.movie-title a,.b-content__inline_item-link a,.item-card__title,.item-poster__title,.poster__title"));
            if(name.isEmpty())name=img.attr("alt").trim();
            if(name.isEmpty())continue;
            String info=text(block.selectFirst(".th-series,.b-content__inline_item-link div,.poster-label,.poster__year,.year"));
            String image="";
            for(String attr:new String[]{"data-src","data-original","data-lazy-src","src"}){
                String v=img.absUrl(attr);
                if(v.startsWith("https://")&&v.length()<2048){image=v;break;}
            }
            seen.add(link);
            Card card=new Card(name.substring(0,Math.min(name.length(),160)),link,info,image);
            String summary=text(block.selectFirst(".th-desc,.poster__desc,.short-text,.description"));
            card.description=summary.substring(0,Math.min(600,summary.length()));
            card.genre=text(block.selectFirst(".genre,.genres,.poster__genre"));
            card.rating=text(block.selectFirst(".rating-kp,.kp,.poster__rating-kp"));
            data.cards.add(card);
            if(data.cards.size()>=(query?40:100))break;
        }
        if(query){
            String body=scope.text().toLowerCase(Locale.ROOT);
            data.empty=body.contains("ничего не найдено")||body.contains("не дал результатов")
                ||body.contains("не найдено ответов")||body.contains("не найдено ни")
                ||(data.cards.isEmpty()&&"filmix.day".equals(host)&&doc.selectFirst("#fullsearch #searchinput[value]")!=null);
            if(data.empty)data.cards.clear();
        }
        if(data.cards.isEmpty()&&!data.empty)return null;
        if(!query && data.cards.size()<3)return null;
        for(Element a:doc.select("a[href]")){
            String label=text(a).toLowerCase(Locale.ROOT);
            if(label.equals("фильмы")||label.equals("все фильмы"))data.films=local(a,root);
            if(label.equals("сериалы")||label.equals("все сериалы"))data.series=local(a,root);
        }
        if("www.zetflix.club".equals(host)){
            if(data.films.isEmpty())data.films=root+"filmy";
            if(data.series.isEmpty())data.series=root+"serialy/";
        }
        Element canonical=doc.selectFirst("link[rel=canonical]");
        if(canonical!=null)data.canonical=canonical.absUrl("href");
        data.next=query?"":local(doc.selectFirst("#pagi-load a, a[rel=next],.pnext a,.navigation span:not(.nav_ext) + a,.b-navigation .current + a"),root);
        data.search=doc.selectFirst("form input[name=story],form input[name=q],form input[type=search]")!=null;
        return data;
    }
}
