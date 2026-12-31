package tv.kino.app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import okhttp3.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;

final class LordLogin {
    interface Session {
        String cookies(String url);
        void accept(String url,String header);
        Response execute(Request request) throws IOException;
    }
    private static boolean sameOrigin(HttpUrl root,HttpUrl url){
        return url!=null && url.isHttps() && root.host().equals(url.host()) && root.port()==url.port()
            && url.username().isEmpty() && url.password().isEmpty();
    }
    private static final String MOVED="Адрес входа изменился. Откройте каталог заново.";
    private static final String INVALID="Вход не подтверждён. Проверьте логин и пароль.";

    static String signIn(String host,String user,String password,String agent,Session session){
        HttpUrl root=HttpUrl.get("https://"+host+"/"),url=root;
        FormBody post=null;
        boolean submitted=false;
        try{
            // Establish the mirror's session before posting. Never replay a password on redirects.
            for(int step=0;step<8;step++){
                Request.Builder req=new Request.Builder().url(url).header("User-Agent",agent)
                    .header("Referer",root.toString()).header("Cache-Control","no-cache");
                String cookies=session.cookies(url.toString());
                if(cookies!=null)req.header("Cookie",cookies);
                if(post!=null)req.header("Origin","https://"+host).post(post);
                try(Response response=session.execute(req.build())){
                    for(String header:response.headers("Set-Cookie"))session.accept(url.toString(),header);
                    if(response.isRedirect()){
                        url=url.resolve(response.header("Location",""));
                        if(!sameOrigin(root,url))return MOVED;
                        post=null;
                        continue;
                    }
                    if(response.code()==401)return INVALID;
                    if(!response.isSuccessful())return "Ошибка HTTP "+response.code()+" на "+host+". Попробуйте позже.";
                    if(post!=null){post=null;url=root;continue;}
                    Document page=Jsoup.parse(new String(Transport.read(response,2*1024*1024),StandardCharsets.UTF_8),url.toString());
                    if(page.selectFirst("a[href*=logout],form[action*=logout]")!=null)
                        return submitted?null:"Вы уже вошли на "+host+". Для смены аккаунта выйдите в настройках.";
                    if(submitted)return INVALID;
                    Element field=page.selectFirst("form input[name=login_password]");
                    Element form=field==null?null:field.closest("form");
                    if(form==null||form.selectFirst("input[name=login_name]")==null)
                        return "Форма входа на "+host+" недоступна. Обновите каталог и попробуйте снова.";
                    HttpUrl target=form.attr("action").trim().isEmpty()?url:url.resolve(form.absUrl("action"));
                    if(!sameOrigin(root,target))return MOVED;
                    FormBody.Builder body=new FormBody.Builder().add("login_name",user).add("login_password",password);
                    for(Element hidden:form.select("input[type=hidden][name]:not([disabled])")){
                        String name=hidden.attr("name");
                        if(!name.equals("login_name")&&!name.equals("login_password")&&!name.equals("login"))
                            body.add(name,hidden.val());
                    }
                    post=body.add("login","submit").build();
                    url=target;submitted=true;
                }
            }
        }catch(IOException|RuntimeException unavailable){
            return "Не удалось связаться с "+host+". Повторите попытку.";
        }
        return "Не удалось подтвердить вход на "+host;
    }
}
