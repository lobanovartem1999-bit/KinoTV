package tv.kino.app;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.*;

final class LiftMirror {
    private static final Pattern BUTTON=Pattern.compile(
        "(?is)<(button|a)\\b([^>]*?\\s+id\\s*=\\s*['\"]site-link['\"][^>]*)>\\s*Перейти(?=\\s|<).*?</\\1\\s*>");
    private static final Pattern CLICK=Pattern.compile(
        "getElementById\\(\\s*['\"]site-link['\"]\\s*\\)\\s*\\.addEventListener\\(\\s*['\"]click['\"]\\s*,[^{}]*\\{([^{}]*)\\}");
    private static final Pattern LINK=Pattern.compile(
        "\\burl\\s*=\\s*atob\\(\\s*['\"]([A-Za-z0-9+/=]+)['\"]\\s*\\)\\s*;\\s*window\\.open\\(\\s*url\\s*[,)]");

    static String discover(String html)throws IOException{
        Matcher button=BUTTON.matcher(html);
        if(!button.find())throw new IOException("Lift button missing");
        try{
            String url;
            Matcher href=Pattern.compile("(?i)\\shref\\s*=\\s*['\"]([^'\"]+)['\"]").matcher(button.group(2));
            if(href.find())url=href.group(1);
            else{
                Matcher click=CLICK.matcher(html);
                if(!click.find())throw new IOException("Lift handler missing");
                Matcher link=LINK.matcher(click.group(1));
                if(!link.find())throw new IOException("Lift destination missing");
                url=new String(Base64.getDecoder().decode(link.group(1)),StandardCharsets.UTF_8);
            }
            URI target=URI.create(url);
            String host=target.getHost();
            if(!"https".equalsIgnoreCase(target.getScheme())||host==null||
                !host.equals(target.getRawAuthority())||!host.matches("(?i)[a-z0-9-]+[.][a-z]{2,63}"))
                throw new IOException("Invalid Lift destination");
            return host.toLowerCase(Locale.ROOT);
        }catch(IllegalArgumentException e){throw new IOException("Invalid Lift link",e);}
    }
}
