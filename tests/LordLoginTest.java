package tv.kino.app;

import okhttp3.*;

public class LordLoginTest implements LordLogin.Session {
    static final String FORM="<form action='/account'><input name=login_name><input name=login_password type=password><input type=hidden name=csrf value=token></form>";
    String cookie;
    int calls;
    final String mode;
    LordLoginTest(String mode){this.mode=mode;}
    public String cookies(String url){return cookie;}
    public void accept(String url,String header){cookie=header;}
    public Response execute(Request req){
        assert req.url().host().equals("tv.example") && req.url().isHttps();
        Response.Builder result=new Response.Builder().request(req).protocol(Protocol.HTTP_1_1).message("OK").code(200);
        String html=FORM;
        switch(++calls){
            case 1 -> {
                assert req.method().equals("GET");
                result.header("Set-Cookie","session=guest");
                if(mode.equals("external"))html=FORM.replace("/account","//other.example/");
                if(mode.equals("missing"))html="<h1>Unavailable</h1>";
            }
            case 2 -> {
                assert req.url().encodedPath().equals("/account");
                assert "session=guest".equals(req.header("Cookie"));
                FormBody body=(FormBody)req.body();
                assert body.value(0).equals("тест") && body.value(1).equals(" +&=");
                assert body.name(2).equals("csrf") && body.value(2).equals("token");
                result.header("Set-Cookie","session=changed");
                if(!mode.equals("invalid"))result.code(302).header("Location",mode.equals("redirect")?"https://other.example/":"/");
            }
            case 3 -> {
                assert req.method().equals("GET") && "session=changed".equals(req.header("Cookie"));
                if(mode.equals("success"))html="<a href='/?action=logout'>Выход</a>";
            }
            default -> throw new AssertionError();
        }
        return result.body(ResponseBody.create(html,MediaType.get("text/html"))).build();
    }
    public static void main(String[] args){
        for(String mode:new String[]{"external","missing","invalid","redirect","success"}){
            LordLoginTest test=new LordLoginTest(mode);
            String error=LordLogin.signIn("tv.example","тест"," +&=","TV",test);
            assert (error==null)==mode.equals("success"):mode;
            assert test.calls==switch(mode){case "missing","external"->1;case "redirect"->2;default->3;}:mode;
        }
        System.out.println("5 login scenarios passed");
    }
}
