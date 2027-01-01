package tv.kino.app;

import android.annotation.SuppressLint;
import android.app.*;
import android.content.SharedPreferences;
import android.graphics.*;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private static final String LOCAL = "https://kinotv.invalid/";
    private static final Set<String> ASSETS = new HashSet<>(Arrays.asList("index.html","style.css","mirrors.js","lord.webp","rezka.webp","app.js"));
    private FrameLayout root;
    private WebView ui, site;
    private Cinema cinema,standby;
    private PlaybackEngine engine;
    private Transport.Job job;
    private Transport.Job warmup;
    private long nextWarmup;
    private volatile boolean playing;
    private volatile String details="";
    private volatile long streamMs;
    private String focusedUrl,focusedName;
    private long stageAfter;
    private final Runnable stageSelected=this::stageIfPossible;
    private final Runnable expireStage=this::cancelPrime;
    private final Runnable warmPlayer=this::warmSelected;
    private void warmSelected(){
        if(focusedName!=null && !paused && cinema==null && standby==null && !isDestroyed() &&
                watchingNetwork && !network.isActiveNetworkMetered() && prefs.getBoolean("instant",true)){
            try{engine.warm(fast.tier,Playlist.ORIGIN);}
            catch(RuntimeException unsupported){engine.trim();}
        }
    }
    private volatile String startup="";
    private ConnectivityManager network;
    private boolean watchingNetwork;
    private final ConnectivityManager.NetworkCallback connection=new ConnectivityManager.NetworkCallback(){
        @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities caps){
            if(!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)){
                stopWarmup();cancelPrime();
                if(cinema!=null)cinema.cancelPrefetch();
            }
        }
        @Override public void onLost(Network n){stopWarmup();cancelPrime();if(cinema!=null)cinema.cancelPrefetch();}
    };
    private Updates updater;
    private long videoStart;
    private volatile long firstFrame;
    private boolean pressing,held;
    private final Handler keys=new Handler(Looper.getMainLooper());
    private final Runnable hold=()->{held=true;send("favorite()");};
    private final ExecutorService streams=Executors.newFixedThreadPool(2);
    private Future<?> download;
    private CatalogRequest listing;
    private final Map<Integer,CatalogRequest> searches=new HashMap<>();
    private volatile String lastFailure="";
    private FastCatalog fast;
    private int generation;
    private String pendingUrl;
    private static final class CachedStream {
        final Playlist data;
        final long expires=SystemClock.elapsedRealtime()+45000;
        CachedStream(Playlist data){this.data=data;}
    }
    private final LinkedHashMap<String,CachedStream> recent=new LinkedHashMap<>();
    private final Runnable expireStreams=this::trimStreams;
    private volatile boolean paused;
    private final ExecutorService disk=Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private String extract;
    private final ExecutorService resolver = Executors.newFixedThreadPool(2);
    private int requestId;
    private int refreshId;
    private String refreshHost;
    private final Runnable revalidate=this::refreshWhenIdle;
    private final Handler timer = new Handler(Looper.getMainLooper());
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        people=new Profiles(this);
        fast=new FastCatalog(this,disk);
        engine=new PlaybackEngine(this);
        prefs = getSharedPreferences("sources", MODE_PRIVATE);
        PostMirrorJob.schedule(this);
        updater=new Updates(this,prefs);
        network=getSystemService(ConnectivityManager.class);
        try{
            network.registerDefaultNetworkCallback(connection,keys);
            watchingNetwork=true;
        }catch(RuntimeException unavailable){watchingNetwork=false;}
        root = new FrameLayout(this);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(0xff0d0f16);
        setContentView(root);
        try (InputStream stream = getAssets().open("extract.js")) {
            BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            StringBuilder script = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) script.append(line).append('\n');
            extract = script.toString();
        } catch (IOException e) { throw new IllegalStateException(e); }
        ui = createView();
        ui.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest r) { return true; }
            @Override public WebResourceResponse shouldInterceptRequest(WebView w, WebResourceRequest r) {
                String url = r.getUrl().toString();
                if (url.startsWith(LOCAL)) {
                    String name = url.substring(LOCAL.length());
                    String type = name.endsWith(".webp") ? "image/webp" : name.endsWith(".js") ? "application/javascript" :
                            name.endsWith(".css") ? "text/css" : "text/html";
                    try {
                        if (ASSETS.contains(name)) return new WebResourceResponse(type,"UTF-8", getAssets().open(name));
                    } catch (IOException ignored) {}
                } else if (!r.isForMainFrame() && "https".equals(r.getUrl().getScheme())) {
                    // The local UI allows only images from remote hosts.
                    return fast.poster(url);
                }
                return denied();
            }
        });
        // Only packaged code gets the local interface. Site pages run in a different WebView.
        ui.addJavascriptInterface(new Controls(), "Kino");
        root.addView(ui);
        ui.requestFocus();
        ui.loadUrl(LOCAL+"index.html");
        keys.postDelayed(()->{if(!paused && cinema==null)updater.check(false);},5000);
    }
    private static WebResourceResponse denied(){
        return new WebResourceResponse("text/plain","utf-8",403,"Blocked",null,new ByteArrayInputStream(new byte[0]));
    }
    @SuppressLint("SetJavaScriptEnabled")
    private WebView createView() {
        WebView v = new WebView(this);
        v.setBackgroundColor(0xff0d0f16);
        WebSettings s = v.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowContentAccess(false);
        s.setAllowFileAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setSupportMultipleWindows(true);
        s.setMediaPlaybackRequiresUserGesture(true);
        v.setVerticalScrollBarEnabled(false);
        v.setHorizontalScrollBarEnabled(false);
        return v;
    }
    private void send(String js) {
        if(!isDestroyed()) ui.evaluateJavascript(js,null);
    }
    private void toast(String text){ Toast.makeText(this,text,Toast.LENGTH_LONG).show(); }
    private static boolean sameSite(String host,String address) {
        if(address==null || !validHost(host)) return false;
        Uri u = Uri.parse(address);
        return "https".equals(u.getScheme()) && host.equalsIgnoreCase(u.getEncodedAuthority());
    }
    private static boolean validHost(String host) {
        return host!=null && host.length()<=253 &&
                host.matches("([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}") &&
                !host.endsWith(".invalid") && !host.endsWith(".local");
    }
    public final class Controls {
        @JavascriptInterface public void liftCatalog(int id,String type,int page,String query){
            runOnUiThread(()->{
                if(cinema!=null||isDestroyed())return;
                cancelLoad();
                Transport.Job http=job=new Transport.Job();
                int token=generation;
                download=streams.submit(()->{
                    String result="null";
                    try{result=Lift.catalog(http,type,page,query).toString();}
                    catch(Exception | LinkageError error){
                        android.util.Log.w("KinoTV","Lift catalog: "+error.getClass().getSimpleName());
                    }
                    String callback="liftResult("+id+","+result+")";
                    runOnUiThread(()->{if(token==generation)send(callback);});
                });
            });
        }
        @JavascriptInterface public void login(String host){
            runOnUiThread(()->{if(validHost(host))loginDialog(host,null);});
        }
        @JavascriptInterface public int profileId(){return people.id;}
        @JavascriptInterface public String profileName(){return people.name(people.id);}
        @JavascriptInterface public void profiles(){runOnUiThread(people::menu);}
        @JavascriptInterface public void childMode(){runOnUiThread(people::child);}
        @JavascriptInterface public void voice(){
            if(people.id<0)return;
            runOnUiThread(()->{
                try{startActivityForResult(new android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,"free_form")
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE,"ru-RU"),231);}
                catch(android.content.ActivityNotFoundException e){toast("Распознавание речи недоступно");prompt(-2);}
            });
        }
        @JavascriptInterface public String lastRestore(){
            return getSharedPreferences(Profiles.history(MainActivity.this),0).getString(PlayerBackup.TRANSACTION,"");
        }
        // Called on the WebView bridge thread only during a confirmed restore.
        @JavascriptInterface public boolean finishRestore(String token){
            Map<String,Object> next=restoring;
            restoring=null;
            if(people.id<0||next==null||!token.equals(next.get(PlayerBackup.TRANSACTION)))return false;
            SharedPreferences history=getSharedPreferences(Profiles.history(MainActivity.this),0);
            Map<String,?> before=history.getAll();
            if(PlayerBackup.replace(history,next))return true;
            PlayerBackup.replace(history,before);
            return false;
        }
        @JavascriptInterface public void exportProfile(String data){runOnUiThread(()->fileDialog(data));}
        @JavascriptInterface public void importProfile(){runOnUiThread(()->fileDialog(null));}
        @JavascriptInterface public void episodes(String urls,boolean force){
            if(people.id<0)return;
            String stamp="checked"+people.id;
            if(!force&&(network.isActiveNetworkMetered()||System.currentTimeMillis()-prefs.getLong(stamp,0)<21600000))return;
            if(!checking.compareAndSet(false,true)){
                if(force)notice("Проверка уже идёт");
                return;
            }
            Transport.Job request=new Transport.Job();
            episodeJob=request;
            scans.execute(()->{
                JSONObject results=new JSONObject();
                boolean completed=false;
                try{
                    JSONArray rows=new JSONArray(urls);
                    int limit=force?rows.length():Math.min(rows.length(),12);
                    for(int i=0;i<limit;i++){
                        if(episodeJob!=request||playing||paused||!force&&network.isActiveNetworkMetered())return;
                        String url=rows.getString(i),host=Uri.parse(url).getHost();
                        if(!url.startsWith("https://")||host==null)continue;
                        try{
                            Playlist p=Lift.HOST.equals(host)?Lift.prepare(url,request):
                                MirrorDiscovery.lordHost(host)?fast.prepare(url,request):null;
                            String last=p==null?null:PlaybackRules.latest(p);
                            if(last!=null)results.put(url,last);
                        }catch(RuntimeException ignored){ /* Skip a malformed playlist. */ }
                        if(force&&(i+1)%12==0&&i+1<limit)notice("Проверено "+(i+1)+" из "+limit);
                    }
                    completed=episodeJob==request;
                    if(completed&&results.length()>0)prefs.edit().putLong(stamp,System.currentTimeMillis()).apply();
                }catch(JSONException ignored){}finally{
                    episodeJob=null;
                    checking.set(false);
                    boolean notify=force&&completed;
                    if(notify||results.length()>0)runOnUiThread(()->send("episodeResults("+results+","+notify+")"));
                }
            });
        }
        @JavascriptInterface public void notice(String t){runOnUiThread(()->toast(t));}
        @JavascriptInterface public boolean canWarm(){
            return !fast.small && !getSystemService(android.net.ConnectivityManager.class).isActiveNetworkMetered();
        }
        @JavascriptInterface public boolean instant(){return prefs.getBoolean("instant",true);}
        @JavascriptInterface public void setInstant(boolean enabled){
            prefs.edit().putBoolean("instant",enabled).apply();
            if(!enabled)runOnUiThread(()->{stopWarmup();cancelPrime();engine.trim();});
        }
        @JavascriptInterface public boolean light(){return fast.small;}
        @JavascriptInterface public void setLight(boolean value){
            fast.mode(value);prefs.edit().putBoolean("light",value).apply();
            runOnUiThread(()->{if(cinema==null){stopWarmup();cancelLoad();clearStreams();engine.trim();}});
        }
        @JavascriptInterface public void updates(){runOnUiThread(updater::settings);}
        @JavascriptInterface public String stats(){
            Runtime r=Runtime.getRuntime();
            android.content.pm.PackageInfo web=WebView.getCurrentWebViewPackage();
            return (firstFrame>0?"До первого кадра · "+firstFrame+" мс   •   "+startup+
                "   •   Поиск потока · "+streamMs+" мс\n"+details+"\n":"")+
                fast.tier.label+" режим · Java "+((r.totalMemory()-r.freeMemory())>>20)+" из " + (r.maxMemory()>>20)+" МБ"+
                "\nAndroid "+Build.VERSION.RELEASE+" · WebView "+(web==null?"—":web.versionName)+
                (lastFailure.isEmpty()?"":"\nПоследняя ошибка · "+lastFailure);
        }
        @JavascriptInterface public String read(){return prefs.getString("hosts","null");}
        @JavascriptInterface public void refreshMirror(int token,boolean force){
            resolver.execute(()->{
                try{PostMirrorJob.update(prefs,force);}
                catch(Exception unavailable){/* Keep the last working address. */}
                runOnUiThread(()->send("mirrorReady("+token+")"));
            });
        }
        @JavascriptInterface public String postEntry(){return prefs.getString("postEntry","303.lordfilm64.com");}
        @JavascriptInterface public String postHost(){return prefs.getString("postHost","");}
        @JavascriptInterface public String sourceOptions(){return prefs.getString("sourceOptions","null");}
        @JavascriptInterface public void store(String json,String options){
            prefs.edit().putString("hosts",json).putString("sourceOptions",options).apply();
        }
        @JavascriptInterface public int discover(int source,int token,String last,String peers) {
            if(playing || (source!=0 && source!=1))return 0;
            String[] origins=source==0 ? new String[]{"mg.lordfilm.md","m.lordfilm.md"}
                    : new String[]{"hdrezka.se","ru3.hdreskaz.top"};
            Set<String> targets=new LinkedHashSet<>(Arrays.asList(origins));
            String family=MirrorDiscovery.family(last);
            if(family!=null && (source==0)==family.equals("lordfilm.md"))targets.add(last);
            for(String peer:peers.split(",")){
                if(targets.size()>=5)break;
                String root=MirrorDiscovery.family(peer);
                if(root!=null && (source==0)==root.equals("lordfilm.md"))targets.add(peer);
            }
            int count=0;
            for(String origin:targets){
                try {
                    resolver.execute(()->{
                        long start=SystemClock.elapsedRealtime();
                    List<String> found=playing?Collections.emptyList():MirrorDiscovery.read(origin);
                    long latency=SystemClock.elapsedRealtime()-start;
                        if(Thread.currentThread().isInterrupted())return;
                        runOnUiThread(()->send("published("+source+","+token+","+JSONObject.quote(origin)+","+new JSONArray(found)+","+latency+")"));
                    });
                    count++;
                } catch(RejectedExecutionException stopped) {break;}
            }
            return count;
        }
        @JavascriptInterface public void catalog(String host,String url,String query,int id,boolean initial,boolean fresh){
            runOnUiThread(()->{
                if(cinema!=null)return;
                stopRefresh();
                cancelLoad();
                requestId=id;
                listing=new CatalogRequest(host,url,query,id,false);
                listing.start(initial,fresh);
            });
        }
        @JavascriptInterface public void find(String host,String query,int id){
            runOnUiThread(()->{
                if(isDestroyed())return;
                if(playing||searches.size()>=2||query.trim().isEmpty()||!validHost(host)){
                    send("result(null,"+id+",false,'Поиск недоступен')");return;
                }
                CatalogRequest search=new CatalogRequest(host,"https://"+host+"/",query,id,true);
                searches.put(id,search);
                search.start(false,true);
            });
        }
        @JavascriptInterface public void stopFind(){runOnUiThread(MainActivity.this::stopSearches);}
        @JavascriptInterface public void addSource(){runOnUiThread(MainActivity.this::sourceDialog);}
        @JavascriptInterface public void refreshHome(String host,int id){
            if(!validHost(host)||!CatalogHtml.supported(host))return;
            runOnUiThread(()->{
                if(playing||paused||isDestroyed())return;
                refreshHost=host;refreshId=id;
                keys.removeCallbacks(revalidate);keys.postDelayed(revalidate,850);
            });
        }
        @JavascriptInterface public void stopRefreshHome(int id){
            runOnUiThread(()->{if(refreshId==id)stopRefresh();});
        }
        @JavascriptInterface public void storePage(String url,String data){
            if(data.length()<=100000 && url.startsWith("https://") && !disk.isShutdown())
                fast.savePage(url,data);
        }
        @JavascriptInterface public void prime(String host,String url,String name){
            runOnUiThread(()->{
                if(cinema!=null||paused||isDestroyed()||!sameSite(host,url)||!canWarm())return;
                // Empty name means a verified source preview. Resolve metadata only.
                boolean preview=name.isEmpty();
                if(preview && (!instant() || !watchingNetwork))return;
                if(url.equals(focusedUrl)){
                    if(preview || focusedName!=null)return;
                }else cancelPrime();
                boolean cached=lookup(url)!=null;
                if(!cached && instant() && watchingNetwork && MirrorDiscovery.family(host)!=null)
                    warmConnection();
                if(!cached&&!url.equals(pendingUrl))resolve(host,url);
                focusedUrl=url;focusedName=preview?null:name;
                if(preview)return;
                // Rapid navigation is already debounced by the grid. Once a listing has
                // resolved, avoid adding another quarter second to the first segment.
                stageAfter=SystemClock.uptimeMillis()+(fast.tier==DeviceTier.HIGH?120:150);
                if(instant() && watchingNetwork)keys.postDelayed(warmPlayer,95);
                if(cached)stageIfPossible();
            });
        }
        @JavascriptInterface public void unprime(String url){
            runOnUiThread(()->{if(url.equals(focusedUrl))cancelPrime();});
        }
        @JavascriptInterface public void playWithBackup(String url,String name,String backup){
            runOnUiThread(()->{
                String host=Uri.parse(url).getHost();
                if(cinema!=null||host==null||!sameSite(host,url))return;
                playMovie(host,url,name);
                if(cinema==null||!sameSite(Lift.HOST,backup)||!backup.matches("https://liftapp[.]ink/info/[0-9]+"))return;
                Cinema owner=cinema;
                owner.onStartupFailure=()->{
                    if(cinema!=owner||isDestroyed())return;
                    if(paused){owner.error("Не удалось запустить видео");return;}
                    stopMovie(false);
                    toast("Пробуем Lift");
                    playMovie(Lift.HOST,backup,name);
                };
            });
        }
        @JavascriptInterface public void play(String host,String url,String name){
            runOnUiThread(()->playMovie(host,url,name));
        }
        @JavascriptInterface public void input(int source){runOnUiThread(()->prompt(source));}
        @JavascriptInterface public void closeSite(){runOnUiThread(()->{if(cinema==null)cancelLoad();});}
        @JavascriptInterface public void exit(){runOnUiThread(MainActivity.this::finish);}
        @JavascriptInterface public void logout(){
            runOnUiThread(()->new AlertDialog.Builder(MainActivity.this)
                .setTitle("Выйти из LordFilm?")
                .setMessage("На этом телевизоре будут удалены cookies всех зеркал. История и избранное сохранятся.")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Выйти",(d,id)->{
                    resetSessionCache();
                    CookieManager.getInstance().removeAllCookies(done->{
                        CookieManager.getInstance().flush();
                        if(isDestroyed())return;
                        toast("Сеансы на телевизоре завершены");
                        send("home()");
                    });
                }).show());
        }
        @JavascriptInterface public void clearSessions(){
            runOnUiThread(()->new AlertDialog.Builder(MainActivity.this)
                .setTitle("Очистить данные просмотра?")
                .setMessage("Будут удалены избранное, история, позиции просмотра, кеш и данные источников.")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Очистить",(d,id)->{
                    stopWarmup();stopSearches();stopRefresh();cancelLoad();clearStreams();engine.trim();disk.execute(fast::clear);
                    getSharedPreferences(Profiles.history(MainActivity.this),0).edit().clear().apply();
                    WebStorage.getInstance().deleteAllData();
                    ui.clearCache(true);
                    CookieManager.getInstance().removeAllCookies(done->{
                        CookieManager.getInstance().flush();
                        toast("Данные сайтов удалены");
                        send("clearCatalogs();putLocal('recent',[]);putLocal('favorites',[]);save();home()");
                    });
                }).show());
        }
    }
    private void sourceDialog(){
        LinearLayout form=new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(22*getResources().getDisplayMetrics().density);
        form.setPadding(p,0,p,0);
        EditText name=new EditText(this),domain=new EditText(this);
        name.setSingleLine();name.setHint("Название, например Cinema");
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(32)});
        name.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        domain.setSingleLine();domain.setHint("example.org");
        domain.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(262)});
        domain.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        domain.setImeOptions(EditorInfo.IME_ACTION_DONE);
        form.addView(name);form.addView(domain);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Добавить источник")
            .setMessage("Укажите доверенный сайт с каталогом и поиском. Он будет получать общие запросы. Поддержка видео зависит от плеера сайта.")
            .setView(form).setNegativeButton("Отмена",null).setPositiveButton("Проверить",null).create();
        d.show();
        Button verify=d.getButton(AlertDialog.BUTTON_POSITIVE);
        verify.setOnClickListener(v->{
            String host=domain.getText().toString().trim().toLowerCase(Locale.ROOT).replaceFirst("^https://","").replaceFirst("/$","");
            if(!validHost(host)){domain.setError("Нужен домен HTTPS без пути и порта");return;}
            String label=name.getText().toString().trim();
            send("checkSource("+JSONObject.quote(label.isEmpty()?host:label)+","+JSONObject.quote(host)+")");
            d.dismiss();
        });
        domain.setOnEditorActionListener((v,a,e)->{verify.performClick();return true;});
        name.requestFocus();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }
    private AlertDialog accountDialog;
    private void loginDialog(String host,Runnable afterLogin){
        if(accountDialog!=null||isDestroyed()||isFinishing())return;
        LinearLayout form=new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(24*getResources().getDisplayMetrics().density);
        form.setPadding(pad,0,pad,0);
        EditText login=new EditText(this), password=new EditText(this);
        login.setSingleLine();login.setHint("Логин или e-mail");
        login.setSaveEnabled(false);
        login.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        login.setImeOptions(EditorInfo.IME_ACTION_NEXT|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        password.setSingleLine();password.setHint("Пароль");
        password.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        password.setSaveEnabled(false);
        form.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        form.addView(login);form.addView(password);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Вход в LordFilm")
            .setMessage("Аккаунт на "+host).setView(form).setNegativeButton("Отмена",null)
            .setPositiveButton("Войти",null).create();
        accountDialog=dialog;
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        Button submit=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Transport.Job call=new Transport.Job();
        dialog.setOnDismissListener(ignored->{accountDialog=null;call.cancel();password.setText("");});
        submit.setOnClickListener(v->{
            String user=login.getText().toString().trim(),secret=password.getText().toString();
            if(user.isEmpty()){login.setError("Введите логин");login.requestFocus();return;}
            if(secret.isEmpty()){password.setError("Введите пароль");password.requestFocus();return;}
            String agent=WebSettings.getDefaultUserAgent(this);
            submit.setEnabled(false);dialog.setMessage("Выполняется вход на "+host);
            resolver.execute(()->{
                String error=signIn(host,user,secret,agent,call);
                runOnUiThread(()->{
                    if(!dialog.isShowing()||isDestroyed())return;
                    if(error!=null){dialog.setMessage(host+" · "+error);submit.setEnabled(true);password.setText("");password.requestFocus();return;}
                    dialog.dismiss();resetSessionCache();toast("Вход выполнен · "+host);
                    if(afterLogin!=null)afterLogin.run();
                    else send("begin(0,"+JSONObject.quote(host)+")");
                });
            });
        });
        password.setOnEditorActionListener((v,a,e)->{if(submit.isEnabled())submit.performClick();return true;});
        login.requestFocus();
    }
    private String signIn(String host,String user,String password,String agent,Transport.Job call){
        CookieManager cookies=CookieManager.getInstance();
        String result=LordLogin.signIn(host,user,password,agent,new LordLogin.Session(){
            public String cookies(String url){return cookies.getCookie(url);}
            public void accept(String url,String header){cookies.setCookie(url,header);}
            public okhttp3.Response execute(okhttp3.Request req)throws IOException{
                return call.get(Transport.EMBED,req);
            }
        });
        cookies.flush();
        return result;
    }
    private void resetSessionCache(){
        stopRefresh();stopSearches();cancelLoad();clearStreams();
        ui.clearCache(true);
        send("clearCatalogs()");
    }
    private Profiles people;
    private final java.util.concurrent.atomic.AtomicBoolean checking=new java.util.concurrent.atomic.AtomicBoolean();
    private final ExecutorService scans=Executors.newSingleThreadExecutor();
    private volatile Transport.Job episodeJob;
    private void stopScan(){
        Transport.Job request=episodeJob;
        episodeJob=null;
        if(request!=null)request.cancel();
    }
    private volatile Map<String,Object> restoring;
    private String pendingBackup;
    private void fileDialog(String data){
        if(people.id<0)return;
        new AlertDialog.Builder(this).setTitle(data==null?"Откуда восстановить?":"Где сохранить?")
            .setItems(new String[]{"В памяти приложения","В файле JSON"},(d,i)->{
                if(i==0)localCopy(data);else selectFile(data);
            }).show();
    }
    private void selectFile(String data){
        pendingBackup=data;
        android.content.Intent it=new android.content.Intent(data==null?android.content.Intent.ACTION_OPEN_DOCUMENT:android.content.Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("application/json");
        if(data!=null)it.putExtra(android.content.Intent.EXTRA_TITLE,"KinoTV-"+people.id+".json");
        try{startActivityForResult(it,data==null?233:232);}
        catch(android.content.ActivityNotFoundException e){
            pendingBackup=null;toast("Системный выбор файлов недоступен");
        }
    }
    private void localCopy(String data){
            if(data==null){transfer(233,null,null);return;}
            new AlertDialog.Builder(this).setTitle("Сохранить копию на телевизоре?")
                .setMessage("Копия заменит предыдущую копию профиля и удалится вместе с приложением.")
                .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,k)->transfer(232,null,data)).show();
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent intent){
        super.onActivityResult(request,result,intent);
        if(result!=RESULT_OK||intent==null||people.id<0)return;
        if(request==231){
            ArrayList<String> words=intent.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
            if(words!=null&&!words.isEmpty())send("search("+JSONObject.quote(words.get(0))+",true)");
            return;
        }
        if((request!=232&&request!=233)||intent.getData()==null)return;
        Uri uri=intent.getData();
        if(!"content".equals(uri.getScheme()))return;
        String snapshot=pendingBackup;pendingBackup=null;
        transfer(request,uri,snapshot);
    }
    private void transfer(int request,Uri uri,String snapshot){
        android.util.AtomicFile local=new android.util.AtomicFile(new File(getFilesDir(),"profile-"+people.id+".json"));
        SharedPreferences history=getSharedPreferences(Profiles.history(this),0);
        disk.execute(()->{
            try{
                if(request==232){
                    JSONObject player=new JSONObject(history.getAll());
                    player.remove(PlayerBackup.TRANSACTION);
                    JSONObject root=new JSONObject(snapshot).put("version",1).put("player",player);
                    byte[] bytes=root.toString().getBytes(StandardCharsets.UTF_8);
                    if(bytes.length>4194304)throw new IOException();
                    if(uri==null){
                        FileOutputStream out=local.startWrite();
                        try{out.write(bytes);local.finishWrite(out);}
                        catch(IOException e){local.failWrite(out);throw e;}
                    }else try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){out.write(bytes);}
                    runOnUiThread(()->toast("Копия сохранена"));
                }else{
                    ByteArrayOutputStream buf=new ByteArrayOutputStream();
                    try(InputStream in=uri==null?local.openRead():getContentResolver().openInputStream(uri)){
                        byte[] bytes=new byte[8192];int n;
                        while((n=in.read(bytes))!=-1){if(buf.size()+n>4194304)throw new IOException();buf.write(bytes,0,n);}
                    }
                    JSONObject root=new JSONObject(buf.toString("UTF-8"));
                    if(root.getInt("version")!=1)throw new IOException();
                    Map<String,Object> player=PlayerBackup.parse(root.getJSONObject("player"));
                    String token=UUID.randomUUID().toString();
                    player.put(PlayerBackup.TRANSACTION,token);
                    root.remove("player");
                    runOnUiThread(()->{
                        if(isDestroyed())return;
                        new AlertDialog.Builder(this).setTitle("Заменить библиотеку и настройки профиля?")
                            .setMessage("Используйте только собственные копии КиноТВ.")
                            .setNegativeButton("Отмена",null).setPositiveButton("Восстановить",(d,k)->{
                                stopScan();
                                restoring=player;
                                ui.evaluateJavascript("restoreBackup("+JSONObject.quote(root.toString())+","+JSONObject.quote(token)+")",ok->{
                                    restoring=null;
                                    if(!"true".equals(ok)){toast("Некорректная копия или мало места");return;}
                                    prefs.edit().remove("checked"+people.id).apply();
                                    recreate();
                                });
                            }).show();
                    });
                }
            }catch(Exception e){runOnUiThread(()->toast("Не удалось прочитать или записать копию"));}
        });
    }
    private void prompt(int source){
        boolean search=source<0;
        EditText edit=new EditText(this);
        edit.setSingleLine();
        edit.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(search?100:262)});
        edit.setHint(search?"Название фильма или сериала":"example.org");
        edit.setInputType(InputType.TYPE_CLASS_TEXT | (search?InputType.TYPE_TEXT_VARIATION_NORMAL:InputType.TYPE_TEXT_VARIATION_URI));
        edit.setImeOptions(search?EditorInfo.IME_ACTION_SEARCH:EditorInfo.IME_ACTION_DONE);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(search?"Поиск":"Новый адрес HTTPS")
                .setMessage(search?(source==-2?"Запрос будет отправлен включённым источникам":"Введите название"):"Добавляйте только те сайты, которым доверяете.")
                .setView(edit).setNegativeButton("Отмена",null)
                .setPositiveButton(search?"Найти":"Добавить",null).create();
        dialog.show();
        Button ok=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        ok.setOnClickListener(v->{
            String text=edit.getText().toString().trim();
            if(text.isEmpty())return;
            if(search)send("search("+JSONObject.quote(text)+","+(source==-2)+")");
            else {
                String host=text.toLowerCase(Locale.ROOT).replaceFirst("^https://","").replaceFirst("/$","");
                if(!validHost(host)){edit.setError("Укажите домен без пути и порта");return;}
                send("added("+source+","+JSONObject.quote(host)+")");
            }
            dialog.dismiss();
        });
        edit.setOnEditorActionListener((v,a,e)->{ok.performClick();return true;});
        edit.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }
    // A cached home page never displaces a foreground lookup or a staged player.
    private void refreshWhenIdle(){
        if(refreshHost==null||paused||playing||isDestroyed())return;
        if(pendingUrl!=null||site!=null||listing!=null){
            keys.postDelayed(revalidate,750);return;
        }
        requestId=refreshId;
        listing=new CatalogRequest(refreshHost,"https://"+refreshHost+"/","",refreshId,false);
        listing.start(true,true);
    }
    private void stopRefresh(){
        keys.removeCallbacks(revalidate);
        if(refreshHost!=null && requestId==refreshId && pendingUrl==null){
            if(listing!=null)listing.cancel();
        }
        refreshHost=null;
    }
    private Cinema newCinema(String host,String url,String name){
        String path=Uri.parse(url).getPath();
        String key=host+path;
        // Reuse the original preference key after a mirror change.
        if(!Lift.HOST.equals(host)&&path!=null&&path.length()>1){
            String alias="resume-path:"+path;
            android.content.SharedPreferences history=getSharedPreferences(Profiles.history(this),0);
            key=history.getString(alias,key);
            if(!history.contains(alias))history.edit().putString(alias,key).apply();
        }
        return new Cinema(this,engine,fast.tier,name,key,()->{
            stopMovie();playMovie(host,url,name);
        },this::stopMovie,()->{
            loginDialog(host,()->{stopMovie(false);playMovie(host,url,name);});
        },(episode,finished)->send("watched("+JSONObject.quote(url)+","+JSONObject.quote(episode)+","+finished+")"),
            percent->send("progressFor("+JSONObject.quote(url)+","+percent+")"),
            ()->{stopMovie();send("chooseSource("+JSONObject.quote(url)+")");},
            ()->firstFrame=Math.max(1,SystemClock.elapsedRealtime()-videoStart));
    }
    private void warmConnection(){
        long now=SystemClock.elapsedRealtime();
        if(now<nextWarmup || warmup!=null)return;
        nextWarmup=now+80000;
        Transport.Job request=warmup=new Transport.Job();
        streams.execute(()->{
            Transport.prepareConnection(request);
            runOnUiThread(()->{if(warmup==request)warmup=null;});
        });
    }
    private void stopWarmup(){
        if(warmup!=null){warmup.cancel();warmup=null;}
    }
    private void cancelPrime(){
        // A catalog request can use the same WebView. Never cancel it on blur.
        if(cinema==null && focusedUrl!=null)cancelLoad();
    }
    private void clearStage(){
        keys.removeCallbacks(warmPlayer);
        keys.removeCallbacks(stageSelected);keys.removeCallbacks(expireStage);
        focusedUrl=null;focusedName=null;
        if(standby!=null){standby.release();standby=null;}
    }
    private void stageIfPossible(){
        String url=focusedUrl;
        CachedStream cached=lookup(url);
        if(url==null||focusedName==null||cinema!=null||standby!=null||paused||isDestroyed()||cached==null
                ||fast.small||!watchingNetwork||!prefs.getBoolean("instant",true)
                ||network.isActiveNetworkMetered())return;
        if(SystemClock.uptimeMillis()<stageAfter){
            keys.postAtTime(stageSelected,stageAfter);return;
        }
        // Keep at most one paused player and never retain it beyond the playlist TTL.
        long lifetime=Math.min(30000,cached.expires-SystemClock.elapsedRealtime());
        if(lifetime<1500)return;
        try{
            Cinema candidate=newCinema(Uri.parse(url).getHost(),url,focusedName);
            standby=candidate;
            candidate.stage(cached.data,()->{if(standby==candidate)clearStage();});
            keys.postDelayed(expireStage,lifetime);
        }catch(RuntimeException unsupported){
            // A TV without spare decoder resources can still open on demand.
            clearStage();
        }
    }
    private void playMovie(String host,String url,String name){
        if(cinema!=null)return;
        if(!sameSite(host,url)){send("restore()");return;}
        videoStart=SystemClock.elapsedRealtime();firstFrame=0;streamMs=0;details="";
        playing=true;stopScan();fast.playback(true);stopRefresh();stopSearches();
        // Snapshot the TTL once. It may expire while the view is constructed.
        CachedStream entry=lookup(url);
        Playlist cached=entry==null?null:entry.data;
        boolean reuse=standby!=null && url.equals(focusedUrl) && cached!=null && !standby.failed();
        boolean joining=url.equals(pendingUrl);
        if(reuse){
            cinema=standby;standby=null;
            startup=cinema.buffered()?"Буфер готов":"Буфер загружался";
        }else{
            startup=cached!=null?"Поток найден":joining?"Поиск потока начат":"Обычный запуск";
        }
        if(cached!=null)cancelLoad();
        else if(joining)clearStage(); // Keep the active network request and its generation.
        else resolve(host,url);
        if(!reuse)cinema=newCinema(host,url,name);
        root.addView(cinema,new FrameLayout.LayoutParams(-1,-1));
        ui.setVisibility(View.INVISIBLE);
        cinema.activate();
        if(!reuse && cached!=null)startPrepared(cinema,cached);
        else if(!reuse && fast.tier!=DeviceTier.LIGHT){
            // Initialize the decoder stack in parallel with the metadata request.
            Cinema owner=cinema;
            keys.post(()->{
                if(cinema==owner && pendingUrl!=null && !paused){
                    try{engine.warm(fast.tier,Playlist.ORIGIN);}
                    catch(RuntimeException unsupported){engine.trim();}
                }
            });
        }
    }
    private void startPrepared(Cinema current,Playlist data){
        if(paused){current.error("Вернитесь к просмотру");return;}
        try{current.start(data);}
        catch(RuntimeException unavailable){current.error("Не удалось запустить плеер");}
    }
    private CachedStream lookup(String url){
        CachedStream item=recent.get(url);
        return item!=null && item.expires>SystemClock.elapsedRealtime()?item:null;
    }
    private void clearStreams(){
        recent.clear();keys.removeCallbacks(expireStreams);
    }
    private void trimStreams(){
        keys.removeCallbacks(expireStreams);
        long now=SystemClock.elapsedRealtime();
        Iterator<CachedStream> it=recent.values().iterator();
        while(it.hasNext()){
            CachedStream item=it.next();
            if(item.expires<=now||recent.size()>3)it.remove();
            else{keys.postDelayed(expireStreams,item.expires-now);break;}
        }
    }
    private void cancelLoad(){
        generation++;pendingUrl=null;clearStage();
        if(job!=null){job.cancel();job=null;}
        if(listing!=null)listing.cancel();
        if(download!=null){download.cancel(true);download=null;}
        closeSite();
    }
    private void resolve(String host,String url){
        cancelLoad();
        pendingUrl=url;
        int token=generation;
        Transport.Job task=job=new Transport.Job();
        if(Lift.HOST.equals(host)){
            download=streams.submit(()->{
                Playlist data=Lift.prepare(url,task);
                runOnUiThread(()->resolved(token,data));
            });
            return;
        }
        if("lordfilm.md".equals(MirrorDiscovery.family(host))){
            download=streams.submit(()->{
                Playlist list=fast.prepare(url,task);
                runOnUiThread(()->{
                    if(token!=generation)return;
                    if(list!=null)resolved(token,list);else resolveWeb(host,url,token);
                });
            });
        }else resolveWeb(host,url,token);
    }
    private void resolved(int token,Playlist data){
        if(token!=generation)return;
        if(data!=null&&!data.items.isEmpty()&&!fast.small&&!paused){
            // Do not keep multiple very large series in memory.
            if(data.items.size()>200)clearStreams();
            recent.remove(pendingUrl);
            recent.put(pendingUrl,new CachedStream(data));trimStreams();
        }
        pendingUrl=null;
        job=null;
        if(cinema!=null){
            streamMs=SystemClock.elapsedRealtime()-videoStart;
            startPrepared(cinema,data);
        }
        else if(data!=null)stageIfPossible();
    }
    private void resolveWeb(String host,String url,int token){
        WebView w=site=createView();
        w.setFocusable(false);
        w.getSettings().setLoadsImagesAutomatically(false);
        w.setWebViewClient(new WebViewClient(){
            @Override public void onPageStarted(WebView v,String address,Bitmap icon){
                if(w==site && sameSite(host,address))
                    timer.postAtTime(()->readVideo(w,token,host),w,SystemClock.uptimeMillis()+120);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
                return !sameSite(host,r.getUrl().toString());
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                String dest=r.getRequestHeaders().get("Sec-Fetch-Dest");
                String address=r.getUrl().toString();
                if(!sameSite(host,address)){
                    if(!r.isForMainFrame() && "iframe".equals(dest) && Playlist.supported(address))
                        timer.post(()->fetchEmbed(w,token,host,address));
                    return denied();
                }
                if("image".equals(dest)||"font".equals(dest)||"video".equals(dest))return denied();
                return null;
            }
            @Override public void onPageCommitVisible(WebView v,String address){
                if(w==site && sameSite(host,address))readVideo(w,token,host);
            }
            @Override public void onPageFinished(WebView v,String address){
                if(w==site && sameSite(host,address))readVideo(w,token,host);
            }
        });
        root.addView(w,0);
        timer.postDelayed(()->{if(w==site){closeSite();resolved(token,null);}},MirrorDiscovery.family(host)==null?5500:12500);
        w.loadUrl(url);
    }
    private void readVideo(WebView w,int token,String host){
        if(w!=site)return;
        w.evaluateJavascript("""
            (function(){

              const docs=[document];
              for(const f of document.querySelectorAll('iframe')){
                try{if(f.contentDocument)docs.push(f.contentDocument)}catch(e){}
              }
              for(const d of docs){
                for(const block of d.querySelectorAll('.berrors,.alert,.error,.player-error,.player-message,#player,.player,[role=alert]')){
                  const msg=(block.innerText||'').replace(/\\s+/g,' ');
                  if(/только (?:для )?(?:зарегистрированных|зарегистрированным|авторизованных|авторизованным) пользовател|(?:для просмотра|чтобы (?:смотреть|посмотреть)).{0,90}(?:войдите|войти|авториз|зарегистрир)|(?:войдите|авторизуйтесь).{0,70}(?:для просмотра|чтобы (?:смотреть|посмотреть))/i.test(msg))
                    return 'login-required';
                }
                for(const node of d.querySelectorAll('iframe[src],.ps-item[data-src],[data-iframe]:not(.trail)')){
                  const url=node.dataset.iframe||node.dataset.src||node.src;
                  if(url && url.startsWith('https://api.datavex.ws/embed/movie/'))return url;
                }
              }
              for(const d of docs){
                for(const node of d.querySelectorAll('video[src],video source[src]')){
                  if(!node.closest('aside,header,footer,.trailer,.ad,[id*="trailer"]') && node.src.startsWith('https://'))
                    return node.src;
                }
              }
              return null;
            })()
            """,raw->{
                if(w!=site)return;
                String link="";
                try{Object val=new JSONTokener(raw).nextValue();if(val instanceof String str)link=str;}
                catch(JSONException ignored){}
                if("login-required".equals(link)){
                    closeSite();pendingUrl=null;job=null;
                    if(cinema!=null)cinema.loginRequired();
                    return;
                }
                if(Playlist.media(link)){
                    Playlist direct=new Playlist("https://"+host+"/");
                    direct.items.add(new Playlist.Item(0,"",link,null));
                    closeSite();resolved(token,direct);return;
                }
                if(!Playlist.supported(link)){
                    timer.removeCallbacksAndMessages(w);
                    timer.postAtTime(()->readVideo(w,token,host),w,SystemClock.uptimeMillis()+150);
                    return;
                }
                fetchEmbed(w,token,host,link);
            });
    }
    // The iframe request and DOM callback can race. Only the first owns the load.
    private void fetchEmbed(WebView w,int token,String host,String embed){
        if(w!=site || token!=generation || pendingUrl==null || !Playlist.supported(embed))return;
        Transport.Job task=job;
        download=streams.submit(()->{
            Playlist data=null;
            try{data=Playlist.parse(Playlist.fetch(embed,"https://"+host+"/",task));}
            catch(IOException|JSONException|RuntimeException ignored){}
            Playlist result=data;
            runOnUiThread(()->resolved(token,result));
        });
        closeSite();
    }
    private void stopMovie(){stopMovie(true);}
    private void stopMovie(boolean restore){
        if(cinema==null)return;
        cancelLoad();
        if(fast.small||cinema.failed())clearStreams();
        details=cinema.summary();
        cinema.release();root.removeView(cinema);cinema=null;
        playing=false;fast.playback(false);
        if(restore){ui.setVisibility(View.VISIBLE);ui.requestFocus();send("restore()");}
    }
    // Each search owns its own timeout, HTTP call and (only if needed) site view.
    // The local UI and playback resolver never share a JavaScript bridge with a site.
    private final class CatalogRequest extends WebViewClient {
        final String host,url,query;
        final int id;
        final boolean parallel;
        final Handler handler=new Handler(Looper.getMainLooper());
        final Transport.Job http=new Transport.Job();
        Future<?> worker;
        WebView view;
        int version;
        boolean closed,submitted,awaitingPage;
        String reason="Источник не ответил вовремя";
        CatalogRequest(String host,String url,String query,int id,boolean parallel){
            this.host=host;this.url=url;this.query=query;this.id=id;this.parallel=parallel;
        }
        void start(boolean initial,boolean fresh){
            if(!sameSite(host,url)||query.length()>100){finish(null,"Неверный адрес или запрос");return;}
            handler.postDelayed(()->finish(null,reason),parallel?12000:initial?14500:16000);
            worker=streams.submit(()->{
                JSONObject data=query.isEmpty()?fast.page(url,fresh,http):fast.search(host,query,http);
                runOnUiThread(()->{
                    if(closed||isDestroyed())return;
                    worker=null;
                    if(data!=null)finish(data,"");
                    else{
                        view=createView();
                        view.getSettings().setLoadsImagesAutomatically(false);
                        view.setFocusable(false);
                        view.setWebViewClient(this);
                        root.addView(view,0);
                        view.loadUrl(url);
                    }
                });
            });
        }
        void cancel(){
            if(closed)return;
            closed=true;handler.removeCallbacksAndMessages(null);
            if(worker!=null){http.cancel();worker.cancel(true);}
            if(view!=null){
                WebView old=view;view=null;
                root.removeView(old);old.stopLoading();old.destroy();
            }
            if(parallel)searches.remove(id);
            if(listing==this)listing=null;
        }
        void finish(JSONObject data,String message){
            if(closed)return;
            if(data!=null)fast.registerPosters(host,data);
            cancel();
            if(!message.isEmpty())lastFailure=host+" · "+message;
            send("result("+(data==null?"null":data)+","+id+",false,"+JSONObject.quote(message)+")");
        }
        void redirect(String address){
            if(closed)return;
            String candidate=MirrorDiscovery.catalogueDestination(host,address);
            if(candidate!=null)send("redirectHint("+id+","+JSONObject.quote(candidate)+")");
            finish(null,candidate==null?"Переход на другой домен":"Адрес изменился");
        }
        @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
            String address=r.getUrl().toString();
            if(!r.isForMainFrame()||sameSite(host,address))return false;
            handler.post(()->redirect(address));return true;
        }
        @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){
            if(r.isForMainFrame()&&!sameSite(host,r.getUrl().toString()))return denied();
            return null;
        }
        @Override public void onPageStarted(WebView w,String address,Bitmap icon){
            if(closed)return;
            if(!sameSite(host,address)){handler.post(()->redirect(address));return;}
            awaitingPage=false;
            int next=++version;
            handler.postDelayed(()->probe(next),260);
        }
        @Override public void onReceivedHttpError(WebView w,WebResourceRequest r,WebResourceResponse response){
            if(!r.isForMainFrame()||closed)return;
            int code=response.getStatusCode();
            // Some sites return an intermediate HTML document with a non-2xx
            // status. Give its normal navigation time to finish.
            reason="Ответ HTTP "+code;
            if(code==403||code==429||code==451)reason+=" · доступ ограничен";
        }
        @Override public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError e){
            if(closed||!r.isForMainFrame())return;
            String message=switch(e.getErrorCode()){
                case ERROR_HOST_LOOKUP -> "Не найден адрес DNS";
                case ERROR_CONNECT -> "Нет соединения с сервером";
                case ERROR_FAILED_SSL_HANDSHAKE -> "Ошибка защищённого соединения";
                case ERROR_TIMEOUT -> "Сервер не ответил вовремя";
                case ERROR_REDIRECT_LOOP -> "Циклическая переадресация";
                default -> "Ошибка WebView "+e.getErrorCode();
            };
            handler.post(()->finish(null,message));
        }
        @Override public void onReceivedSslError(WebView w,SslErrorHandler h,android.net.http.SslError e){
            h.cancel();
            if(e.getUrl()!=null && e.getUrl().equals(w.getUrl()))
                handler.post(()->finish(null,"Не удалось проверить сертификат HTTPS"));
        }
        @Override public void onPageCommitVisible(WebView w,String address){
            if(!closed&&sameSite(host,address))probe(++version);
        }
        @Override public void onPageFinished(WebView w,String address){
            if(!closed&&sameSite(host,address))probe(++version);
        }
        private void probe(int token){
            if(closed||awaitingPage||token!=version||view==null||!sameSite(host,view.getUrl()))return;
            view.evaluateJavascript(extract,raw->{
                if(closed||token!=version)return;
                try{
                    JSONObject data=new JSONObject(raw);
                    if(!query.isEmpty()&&!submitted){
                        if(data.optBoolean("search")){
                            submitted=true;awaitingPage=true;
                            int sent=++version;
                            view.evaluateJavascript("""
                                (function(q,origin){
                                  if(location.origin!==origin)return false;
                                  const input=document.querySelector('form input[name="story"],form input[name="q"],form input[type="search"]');
                                  const form=input&&input.form;
                                  if(!form||new URL(form.action,location.href).origin!==origin)return false;
                                  input.value=q;
                                  form.target="_self";
                                  input.dispatchEvent(new Event('input',{bubbles:true}));
                                  HTMLFormElement.prototype.submit.call(form);
                                  return true;
                                })(
                                """+JSONObject.quote(query)+","+JSONObject.quote("https://"+host)+")",ok->{
                                    if(!closed&&sent==version&&!"true".equals(ok))finish(null,"Форма поиска недоступна");
                                });
                            return;
                        }
                        if(data.optJSONArray("entries").length()>0)reason="Не найдена форма поиска";
                    }else if(data.getJSONArray("entries").length()>0||data.optBoolean("empty")){
                        finish(data,"");return;
                    }else if(data.optBoolean("check"))reason="Требуется проверка сайта или обновление WebView";
                    else if(!reason.startsWith("Ответ HTTP"))reason="Не найдены карточки каталога";
                }catch(JSONException|RuntimeException ignored){}
                handler.postDelayed(()->probe(token),400);
            });
        }
    }
    private void stopSearches(){
        for(CatalogRequest r:new ArrayList<>(searches.values()))r.cancel();
    }
    private void closeSite(){
        if(site==null)return;
        timer.removeCallbacksAndMessages(null);
        WebView old=site;site=null;
        root.removeView(old);old.stopLoading();old.destroy();
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        int key=e.getKeyCode();
        if(key==KeyEvent.KEYCODE_ENTER || key==KeyEvent.KEYCODE_NUMPAD_ENTER)key=23;
        if(cinema==null && key==23){
            if(e.getAction()==KeyEvent.ACTION_DOWN && !pressing){
                pressing=true;held=false;keys.postDelayed(hold,ViewConfiguration.getLongPressTimeout());
            }else if(e.getAction()==KeyEvent.ACTION_DOWN && e.isLongPress() && !held){
                keys.removeCallbacks(hold);hold.run();
            }else if(e.getAction()==KeyEvent.ACTION_UP){
                keys.removeCallbacks(hold);
                if(pressing&&!held&&!e.isCanceled())send("key(23)");
                pressing=false;
            }
            return true;
        }
        if(cinema==null && key==KeyEvent.KEYCODE_MENU){
            if(e.getAction()==KeyEvent.ACTION_DOWN && e.getRepeatCount()==0)send("favorite()");
            return true;
        }
        if((key>=19 && key<=23) || (cinema!=null && ((key>=85 && key<=90)||key==126||key==127))){
            if(e.getAction()==KeyEvent.ACTION_DOWN && (key!=23 || e.getRepeatCount()==0)){
                if(cinema!=null)cinema.key(key,e.getRepeatCount());else send("key("+key+")");
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
    @Override public void onBackPressed(){
        if(cinema==null)send("back()");else if(!cinema.back())stopMovie();
    }
    @Override protected void onPause(){
        pressing=false;keys.removeCallbacks(hold);paused=true;stopScan();stopWarmup();stopRefresh();cancelPrime();
        engine.trim();
        if(site!=null)site.onPause();
        if(listing!=null&&listing.view!=null)listing.view.onPause();
        if(cinema!=null)cinema.pause();
        super.onPause();
    }
    @Override protected void onResume(){
        super.onResume();paused=false;updater.resume();
        if(listing!=null&&listing.view!=null)listing.view.onResume();
        if(site!=null)site.onResume();if(cinema!=null)cinema.resume();
    }
    @Override protected void onStop(){
        if(cinema!=null)cinema.suspend();
        else if(pendingUrl!=null)cancelLoad();
        super.onStop();
        fast.trim();clearStreams();engine.trim();
    }
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if(fast!=null){stopWarmup();cancelPrime();fast.trim();clearStreams();engine.trim();if(cinema!=null)cinema.cancelPrefetch();}
    }
    @Override protected void onDestroy(){
        if(accountDialog!=null)accountDialog.dismiss();
        if(watchingNetwork)network.unregisterNetworkCallback(connection);
        keys.removeCallbacksAndMessages(null);updater.close();stopSearches();stopMovie();cancelLoad();stopScan();scans.shutdownNow();disk.shutdown();streams.shutdownNow();resolver.shutdownNow();
        stopWarmup();closeSite();engine.trim();
        root.removeView(ui);ui.removeJavascriptInterface("Kino");ui.destroy();
        super.onDestroy();
    }
}
