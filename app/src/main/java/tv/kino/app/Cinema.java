package tv.kino.app;

import android.app.*;
import android.content.SharedPreferences;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.ui.PlayerView;
import java.util.*;
import java.util.function.IntConsumer;
import static android.view.View.*;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class Cinema extends FrameLayout implements Player.Listener {
    private final Activity ctx;
    private final String title,key;
    private final SharedPreferences history;
    interface Progress { void update(int percent); }
    private final Progress progress;
    private final Runnable retry,exit,alternatives,sourceMenu;
    private LinearLayout bar;
    private final LinearLayout row;
    private final TextView message,label,clock,hint;
    private final ProgressBar seek;
    private final boolean touch;
    private boolean scrubbing;
    private final Handler h=new Handler(Looper.getMainLooper());
    private final List<Runnable> actions=new ArrayList<>();
    private final List<String> captions=new ArrayList<>();
    private final int white=Color.WHITE,accent=0xffffba67;
    private final PlayerView screen;
    private final PlaybackEngine engine;
    private final DeviceTier tier;
    private ExoPlayer player;
    private TvBuffer buffer;
    private boolean active;
    private Runnable abandon;
    private Playlist list;
    private int index,selected,retries;
    private long skipTo=-1;
    private long stableSince;
    private int dropped,stalls,height;
    private long stalledAt,stalledMs;
    private String decoder="";
    private boolean limitAuto;
    private final AnalyticsListener stats=new AnalyticsListener(){
        @Override public void onVideoDecoderInitialized(EventTime t,String name,long at,long cost){decoder=name;}
        @Override public void onDroppedVideoFrames(EventTime t,int count,long elapsed){if(active)dropped+=count;}
        @Override public void onVideoInputFormatChanged(EventTime t,Format format,DecoderReuseEvaluation reuse){
            if(format.height>0)height=format.height;
        }
    };
    String summary(){
        if(player==null)return "";
        return (engine.reused?"Плеер повторно":"Новый плеер")+
            " · "+(height>0?height+"p · ":"")+String.format(Locale.ROOT,"~%.1f Мбит/с",buffer.rate()/1000000.0)+
            " · Пауз загрузки "+stalls+" ("+stalledMs+" мс) · Пропусков кадров "+dropped+
            (decoder.isEmpty()?"":" · "+decoder);
    }
    private boolean queued,suspended;
    private int nextButton=-1;
    private final Runnable previewNext=()->{
        if(this.menu && selected==nextButton)queueNext(true);
    };
    private final Runnable reconnect=()->{
        if(!this.closed&&!this.failed&&player!=null&&!suspended)player.prepare();
    };
    private boolean menu,failed,ready,closed;
    private boolean restoreAudio,restoreVideo;
    private long lastSave;
    private final java.util.function.BiConsumer<String,Boolean> started;
    private Runnable firstFrame;
    private boolean alternate,cancelNext;
    private boolean stopAfterEpisode;
    private int unattended;
    private int countdown(){return history.getInt("countdown",10);}
    private boolean autoNext(){return !cancelNext&&!stopAfterEpisode&&countdown()>0&&unattended<2;}
    private long sleepAt;
    private final Runnable sleep=()->{sleepAt=0;pause();setKeepScreenOn(false);};
    @Override public void onRenderedFirstFrame(){
        if(active&&!closed&&firstFrame!=null){
            firstFrame.run();firstFrame=null;
            if(limitAuto)h.postDelayed(this::clearStartupLimit,1200);
        }
    }
    private void clearStartupLimit(){
        if(!limitAuto||player==null||closed)return;
        limitAuto=false;
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
            .setMaxVideoSize(Integer.MAX_VALUE,Integer.MAX_VALUE).build());
    }
    private void report(boolean done){
        Playlist.Item it=list.items.get(index);
        started.accept(it.episode.isEmpty()?"":"С"+it.season+" · Э"+it.episode,done);
    }
    private void completeEpisode(){
        history.edit().putBoolean("done:"+episodeId(index),true).putLong(episodeId(index),0).apply();
        report(index+1>=list.items.size());
    }
    private AlertDialog popup;
    private final Runnable hide=()->{
        if(!scrubbing && !failed && player!=null && player.isPlaying() && popup==null){
            menu=false;bar.setVisibility(GONE);
        }
    };
    private final Runnable tick=new Runnable(){
        public void run(){
            if(closed)return;
            if(player!=null && bar.getVisibility()==VISIBLE){
                long pos=player.getCurrentPosition(),dur=player.getDuration();
                String finish="";
                if(dur>pos && player.isPlaying()){
                    long remaining=(long)((dur-pos)/player.getPlaybackParameters().speed);
                    finish="   ·   до "+android.text.format.DateFormat.format("HH:mm",System.currentTimeMillis()+remaining);
                }
                clock.setText(time(pos)+" / "+time(dur)+finish);
                if(!scrubbing)seek.setProgress(dur>0?(int)(10000*pos/dur):0);
            }
            if(player!=null && player.isPlaying()){
                if(SystemClock.elapsedRealtime()-lastSave>15000)save();
                if(SystemClock.elapsedRealtime()-stableSince>15000)retries=0;
                long end=player.getDuration();
                long left=end-player.getCurrentPosition();
                Playlist.Item current=list.items.get(index);
                long at=player.getCurrentPosition();
                long target=current.introStart>=0 && at>=current.introStart && at<current.introEnd && current.introEnd<end
                    ?current.introEnd:current.creditsStart>0 && at>=current.creditsStart && at<end-1000?end:-1;
                long intro=history.getInt("intro:"+key,0)*1000L;
                if(!current.episode.isEmpty()&&at<intro&&intro<end)target=intro;
                if(target!=skipTo){
                    skipTo=target;
                    if(target>0)showBar();else if(bar.getVisibility()==VISIBLE)render();
                }
                if(autoNext() && index+1<list.items.size() && left>0 && left<=countdown()*1000L){
                    message.setText("Следующая серия через "+((left+999)/1000)+" с   ·   Назад — отменить");
                    message.setVisibility(VISIBLE);
                }else if(message.getVisibility()==VISIBLE)message.setVisibility(GONE);
                if(left>0 && left<buffer.nextWindowMs())queueNext(false);
            }
            h.postDelayed(this,800);
        }
    };
    private void queueNext(boolean selectedByUser){
        if(closed||failed||queued||!autoNext()||suspended||!ready||player==null||!buffered()||
                tier==DeviceTier.LIGHT || index+1>=list.items.size() ||
                history.getLong(episodeId(index+1),0)!=0)return;
        long end=player.getDuration(),buffered=player.getBufferedPosition();
        if(end<=0 || (buffered<end-1000 && (buffered-player.getCurrentPosition()<10000 ||
                buffer.rate()<(selectedByUser?3000000:5000000))))return;
        if(ctx.getSystemService(android.net.ConnectivityManager.class).isActiveNetworkMetered())return;
        queued=true;
        player.setPreloadConfiguration(new ExoPlayer.PreloadConfiguration(tier==DeviceTier.HIGH?3000000L:1800000L));
        player.addMediaItem(MediaItem.fromUri(list.items.get(index+1).url));
    }
    void cancelPrefetch(){
        h.removeCallbacks(previewNext);
        if(!queued || player==null)return;
        queued=false;
        player.setPreloadConfiguration(ExoPlayer.PreloadConfiguration.DEFAULT);
        if(player.hasNextMediaItem())player.removeMediaItem(player.getCurrentMediaItemIndex()+1);
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private static String time(long millis){
        if(millis<0)return "–:––";
        long sec=millis/1000;
        return String.format(Locale.ROOT,"%d:%02d:%02d",sec/3600,sec/60%60,sec%60);
    }
    private TextView text(int size,int color){
        TextView t=new TextView(ctx);
        t.setTextSize(size);t.setTextColor(color);t.setGravity(Gravity.CENTER_VERTICAL);
        t.setSingleLine();t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }
    Cinema(Activity a,PlaybackEngine engine,DeviceTier tier,String name,String id,Runnable retry,Runnable exit,Runnable alternatives,java.util.function.BiConsumer<String,Boolean> started,Progress progress,Runnable sourceMenu,Runnable frame){
        super(a);this.progress=progress;this.sourceMenu=sourceMenu;
        firstFrame=frame;this.started=started;ctx=a;title=name;key=id;this.retry=retry;this.exit=exit;
        this.alternatives=alternatives;
        this.engine=engine;this.tier=tier;
        history=a.getSharedPreferences(Profiles.history(a),0);
        setBackgroundColor(Color.BLACK);
        screen=new PlayerView(a);screen.setUseController(false);
        screen.setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS);
        addView(screen,new LayoutParams(-1,-1));
        message=text(20,white);if(a.getResources().getConfiguration().screenHeightDp<480){message.setSingleLine(false);message.setMaxLines(2);}message.setGravity(Gravity.CENTER);message.setText("Открываем видео…");
        GradientDrawable bubble=new GradientDrawable();bubble.setColor(0xe6171b25);bubble.setCornerRadius(dp(12));
        message.setBackground(bubble);message.setPadding(dp(18),dp(10),dp(18),dp(10));
        addView(message,new LayoutParams(-2,-2,Gravity.CENTER));
        bar=new LinearLayout(a);bar.setOrientation(LinearLayout.VERTICAL);
        touch=a.getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN);
        if(touch)bar.setPadding(dp(16),dp(12),dp(16),dp(8));
        else bar.setPadding(dp(36),dp(32),dp(36),dp(20));
        bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0,0xd8090c14,0xf1090c14,0xff090c14}));
        LinearLayout header=new LinearLayout(a);
        label=text(22,white);label.setTypeface(Typeface.DEFAULT_BOLD);label.setText(title);
        clock=text(14,white);
        header.addView(label,new LinearLayout.LayoutParams(0,-2,1));header.addView(clock);
        bar.addView(header);
        if(touch){
            screen.setOnClickListener(v->{
                if(failed||player==null||closed)return;
                menu=false;
                if(bar.getVisibility()==VISIBLE)bar.setVisibility(GONE);
                else showBar();
            });
            SeekBar slider=new SeekBar(a);
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onStartTrackingTouch(SeekBar s){scrubbing=true;h.removeCallbacks(hide);}
                public void onProgressChanged(SeekBar s,int progress,boolean user){
                    if(user&&!scrubbing)seekToProgress(progress);
                }
                public void onStopTrackingTouch(SeekBar s){
                    scrubbing=false;
                    seekToProgress(s.getProgress());
                }
            });
            seek=slider;
        }else seek=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        seek.setMax(10000);seek.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        bar.addView(seek,-1,dp(touch?40:22));
        row=new LinearLayout(a);bar.addView(row,-1,dp(touch?48:43));
        hint=text(14,0xffc7cfdf);hint.setText("Назад   ·   Вернуться к каталогу");
        if(!touch)bar.addView(hint,-1,dp(34));
        addView(bar,new LayoutParams(-1,-2,Gravity.BOTTOM));
    }
    private void seekToProgress(int progress){
        if(player==null||failed||closed||player.getDuration()<=0)return;
        player.seekTo(player.getDuration()*progress/seek.getMax());
        showBar();
    }
    // Called with this view detached. No Surface, focus, history, timer or play()
    // until the user actually chooses this title.
    void stage(Playlist data,Runnable onFailure){
        abandon=onFailure;
        start(data);
    }
    boolean buffered(){
        return player!=null && player.getPlaybackState()==Player.STATE_READY;
    }
    void activate(){
        if(active||closed)return;
        active=true;abandon=null;
        setKeepScreenOn(true);
        if(player!=null){
            history.edit().remove("done:"+episodeId(index)).apply();
            buffer.stage(false);
            screen.setPlayer(player);
            player.setAudioAttributes(AudioAttributes.DEFAULT,true);
            player.play();
            if(buffered())onPlaybackStateChanged(Player.STATE_READY);
            showBar();
        }
        tick.run();
    }
    void start(Playlist data){
        if(closed||failed)return;
        if(data==null||data.items.isEmpty()){error("Для этого видео нет доступного потока");return;}
        list=data;
        player=engine.acquire(tier,data.origin,active);
        buffer=engine.buffer;
        Display.Mode display=ctx.getWindowManager().getDefaultDisplay().getMode();
        TrackSelectionParameters.Builder params=player.getTrackSelectionParameters().buildUpon()
            .setViewportSize(display.getPhysicalWidth(),display.getPhysicalHeight(),false);
        String quality=history.getString(key+"@"+C.TRACK_TYPE_VIDEO,history.getString("preferredQuality",""));
        limitAuto=quality.isEmpty() && buffer.rate()<8000000 && display.getPhysicalHeight()>720;
        if(limitAuto)params.setMaxVideoSize(1280,720);
        player.setTrackSelectionParameters(params.build());
        player.addListener(this);
        player.addAnalyticsListener(stats);
        if(active)screen.setPlayer(player);
        player.setPlaybackSpeed(history.getFloat("speed",1f));
        screen.setResizeMode(history.getInt("scale",0));applySubtitles();
        String saved=history.getString(key,"");
        for(int i=0;i<list.items.size();i++)if(episodeId(i).equals(saved)){
            index=i;
            if(history.getBoolean("done:"+saved,false)&&history.getLong(saved,0)==0&&i+1<list.items.size())index++;
            break;
        }
        play(index);
    }
    private String episodeId(int i){
        Playlist.Item it=list.items.get(i);return key+"#"+it.season+"-"+it.episode;
    }
    private void save(){
        if(!active||player==null||!ready||failed)return;
        lastSave=SystemClock.elapsedRealtime();
        if(history.getBoolean("done:"+episodeId(index),false))return;
        long pos=player.getCurrentPosition(),dur=player.getDuration();
        if(dur>0)progress.update((int)Math.min(100,Math.max(pos>5000?1:0,100*pos/dur)));
        history.edit().putString(key,episodeId(index)).putLong(episodeId(index),
            pos>5000 && dur-pos>10000 ? pos:0).apply();
    }
    private void selectEpisode(int i){
        h.removeCallbacks(previewNext);
        h.removeCallbacks(reconnect);retries=0;queued=false;alternate=false;cancelNext=false;
        if(active)history.edit().remove("done:"+episodeId(i)).apply();
        skipTo=-1;index=i;ready=false;selected=0;menu=false;
        Playlist.Item it=list.items.get(i);
        label.setText(title+(it.episode.isEmpty()?"":"   ·   Сезон "+it.season+"   ·   Серия "+it.episode));
        message.setVisibility(GONE);
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().clearOverrides().build());
        restoreAudio=restoreVideo=true;
    }
    private void play(int i){
        boolean useQueue=queued && i==index+1 && player.hasNextMediaItem();
        save();selectEpisode(i);
        if(useQueue){
            // The final seconds of the current episode can already be buffered
            // together with the next one. Don't discard that work on manual OK.
            player.seekToNextMediaItem();
            player.play();
            if(buffered())onPlaybackStateChanged(Player.STATE_READY);
            showBar();
            return;
        }
        player.setMediaItem(MediaItem.fromUri(list.items.get(i).url),history.getLong(episodeId(i),0));
        player.prepare();
        if(active){player.play();showBar();}
    }
    @Override public void onMediaItemTransition(MediaItem item,int reason){
        if(!active||reason!=Player.MEDIA_ITEM_TRANSITION_REASON_AUTO||!queued||closed)return;
        completeEpisode();unattended++;
        if(popup!=null)popup.dismiss();
        selectEpisode(index+1);
        if(player.getPlaybackState()==Player.STATE_READY){ready=true;report(false);save();}
        showBar();
    }
    private void toggle(){
        if(player.getPlaybackState()==Player.STATE_ENDED){cancelNext=false;report(false);player.seekTo(0);player.play();showBar();return;}
        if(player.getPlayWhenReady() && player.getPlaybackState()!=Player.STATE_ENDED)player.pause();else player.play();
        showBar();
    }
    private void action(String name,Runnable action){captions.add(name);actions.add(action);}
    private void render(){
        nextButton=-1;
        actions.clear();captions.clear();
        if(failed){
            if(requiresLogin)action("Войти",alternatives);
            action("Повторить",retry);action("Источники",sourceMenu);action("К каталогу",exit);
        }else if(player!=null){
            action(player.getPlayWhenReady()?"Пауза":"Смотреть",this::toggle);
            if(!list.items.get(index).episode.isEmpty()){
                action("Сезон",this::seasons);action("Серия",()->episodes(list.items.get(index).season));
            }
            action("Озвучка",()->tracks(C.TRACK_TYPE_AUDIO));
            action("Качество",()->tracks(C.TRACK_TYPE_VIDEO));
            if(index+1<list.items.size()){
                nextButton=actions.size();
                action(actions.size()>=5 && skipTo>0?"Далее":"Следующая",()->play(index+1));
            }
            if(skipTo>0)action(skipTo==player.getDuration()?"Титры ›":"Пропуск",()->{
                player.seekTo(skipTo);skipTo=-1;menu=false;showBar();
            });
            action("Ещё",this::options);
            hint.setText(menu?"← →   Выбрать     OK   Открыть     Назад   Скрыть":
                "OK   Пауза / пуск      ← →   "+history.getInt("seek",10)+" сек.      ↑ ↓   Меню      Назад   В каталог");
        }
        selected=Math.min(selected,Math.max(0,actions.size()-1));
        while(row.getChildCount()>actions.size())row.removeViewAt(row.getChildCount()-1);
        for(int i=0;i<actions.size();i++){
            if(i==row.getChildCount()){
                TextView t=text(actions.size()>6?14:16,white);t.setGravity(Gravity.CENTER);
                int k=i;t.setOnClickListener(v->actions.get(k).run());
                GradientDrawable bg=new GradientDrawable();bg.setCornerRadius(dp(9));t.setBackground(bg);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);
                lp.setMargins(0,dp(2),dp(7),dp(2));row.addView(t,lp);
            }
            TextView t=(TextView)row.getChildAt(i);
            if(!captions.get(i).contentEquals(t.getText()))t.setText(captions.get(i));
        }
        highlight();
    }
    private void highlight(){
        h.removeCallbacks(previewNext);
        if(menu && !queued && selected==nextButton)h.postDelayed(previewNext,250);
        for(int i=0;i<row.getChildCount();i++){
            TextView t=(TextView)row.getChildAt(i);
            boolean on=menu&&selected==i;
            if(t.getTag()!=null && Boolean.valueOf(on).equals(t.getTag()))continue;
            t.setTag(on);
            ((GradientDrawable)t.getBackground()).setColor(on?accent:0xe32a303e);
            t.setTextColor(on?Color.BLACK:white);
        }
    }
    private void showBar(){
        bar.setVisibility(VISIBLE);render();h.removeCallbacks(hide);
        if(!menu)h.postDelayed(hide,4100);
    }
    private void choose(String caption,List<String> names,int checked,IntConsumer select){
        if(names.isEmpty()){Toast.makeText(ctx,"Дорожки пока недоступны",Toast.LENGTH_SHORT).show();return;}
        AlertDialog d=new AlertDialog.Builder(ctx,android.R.style.Theme_Material_Dialog_Alert).setTitle(caption)
            .setSingleChoiceItems(names.toArray(new String[0]),checked,(dialog,i)->{
                dialog.dismiss();select.accept(i);
            }).create();
        popup=d;d.setOnDismissListener(v->{if(popup==d)popup=null;});d.show();
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xff171b25);bg.setCornerRadius(dp(14));
        d.getWindow().setBackgroundDrawable(bg);
        d.getWindow().setLayout(Math.min(dp(440),getWidth()*3/4),-2);
        d.getListView().setSelector(new android.graphics.drawable.ColorDrawable(0xff63452c));
        d.getListView().requestFocus();d.getListView().setSelection(Math.max(0,checked));
    }
    private void applySubtitles(){
        androidx.media3.ui.SubtitleView v=screen.getSubtitleView();
        if(v==null)return;
        v.setApplyEmbeddedStyles(false);
        v.setFractionalTextSize(new float[]{.04f,.053f,.07f}[history.getInt("size",1)]);
        v.setStyle(new androidx.media3.ui.CaptionStyleCompat(history.getInt("color",Color.WHITE),0x99000000,0,androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE,Color.BLACK,null));
    }
    private void subtitles(){
        List<String> names=new ArrayList<>();names.add("Выкл");
        List<TrackSelectionOverride> choices=new ArrayList<>();
        int current=0;
        for(Tracks.Group g:player.getCurrentTracks().getGroups()){
            if(g.getType()!=C.TRACK_TYPE_TEXT)continue;
            for(int i=0;i<g.length;i++)if(g.isTrackSupported(i)){
                Format f=g.getTrackFormat(i);
                names.add(f.label!=null?f.label:f.language!=null?f.language:"Субтитры "+names.size());
                choices.add(new TrackSelectionOverride(g.getMediaTrackGroup(),i));
                if(g.isTrackSelected(i))current=choices.size();
            }
        }
        if(choices.isEmpty()){Toast.makeText(ctx,"В потоке нет субтитров",Toast.LENGTH_SHORT).show();return;}
        choose("Субтитры",names,current,i->{
            TrackSelectionParameters.Builder b=player.getTrackSelectionParameters().buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT,i==0);
            if(i>0)b.setOverrideForType(choices.get(i-1));
            player.setTrackSelectionParameters(b.build());
        });
    }
    private void options(){
        String timer=stopAfterEpisode?" · до конца серии":sleepAt>0?" · "+Math.max(1,(sleepAt-SystemClock.elapsedRealtime()+59999)/60000)+" мин":"";
        choose("Параметры",Arrays.asList("Скорость","Перемотка","Масштаб","Таймер сна"+timer,"Субтитры","Размер субтитров","Цвет субтитров",
            history.getBoolean("done:"+episodeId(index),false)?"Снять отметку просмотра":"Отметить просмотренным","Источники","Автопереход","Смотреть с начала","Длина заставки"),-1,k->{
            switch(k){
                case 0 -> {
                    List<Float> speeds=Arrays.asList(.5f,.75f,1f,1.25f,1.5f,1.75f,2f);
                    choose("Скорость",Arrays.asList("0,5×","0,75×","1×","1,25×","1,5×","1,75×","2×"),
                        speeds.indexOf(player.getPlaybackParameters().speed),i->{
                        player.setPlaybackSpeed(speeds.get(i));history.edit().putFloat("speed",speeds.get(i)).apply();
                    });
                }
                case 1 -> choose("Перемотка",Arrays.asList("5 секунд","10 секунд","15 секунд","30 секунд","60 секунд"),
                    Arrays.asList(5,10,15,30,60).indexOf(history.getInt("seek",10)),i->{
                        history.edit().putInt("seek",new int[]{5,10,15,30,60}[i]).apply();showBar();});
                case 2 -> choose("Масштаб",Arrays.asList("По размеру","Приблизить","Растянуть"),
                    Arrays.asList(0,4,3).indexOf(screen.getResizeMode()),i->{
                        int m=new int[]{0,4,3}[i];screen.setResizeMode(m);history.edit().putInt("scale",m).apply();});
                case 3 -> choose("Таймер сна",Arrays.asList("Выкл","15 минут","30 минут","45 минут","60 минут","90 минут","До конца серии / фильма"),stopAfterEpisode?6:sleepAt==0?0:-1,i->{
                    h.removeCallbacks(sleep);
                    sleepAt=0;stopAfterEpisode=i==6;
                    if(stopAfterEpisode){cancelPrefetch();return;}
                    long ms=new int[]{0,15,30,45,60,90}[i]*60000L;
                    sleepAt=i==0?0:SystemClock.elapsedRealtime()+ms;
                    if(i>0)h.postDelayed(sleep,ms);
                });
                case 4 -> subtitles();
                case 5 -> choose("Размер",Arrays.asList("Маленький","Средний","Крупный"),history.getInt("size",1),i->{
                    history.edit().putInt("size",i).apply();applySubtitles();});
                case 6 -> choose("Цвет",Arrays.asList("Белый","Жёлтый"),history.getInt("color",Color.WHITE)==Color.WHITE?0:1,i->{
                    history.edit().putInt("color",i==0?Color.WHITE:Color.YELLOW).apply();applySubtitles();});
                case 8 -> sourceMenu.run();
                case 9 -> choose("Автопереход после серии",Arrays.asList("Выкл","За 5 секунд","За 10 секунд","За 20 секунд"),
                    Arrays.asList(0,5,10,20).indexOf(countdown()),i->{
                        history.edit().putInt("countdown",new int[]{0,5,10,20}[i]).apply();
                        cancelNext=false;if(i==0)cancelPrefetch();
                    });
                case 10 -> {
                    history.edit().remove("done:"+episodeId(index)).putLong(episodeId(index),0).apply();
                    player.seekTo(0);report(false);player.play();menu=false;showBar();
                }
                case 11 -> choose("Заставка с начала серии",Arrays.asList("По данным источника","30 секунд","60 секунд","90 секунд","120 секунд"),
                    Arrays.asList(0,30,60,90,120).indexOf(history.getInt("intro:"+key,0)),
                    i->history.edit().putInt("intro:"+key,new int[]{0,30,60,90,120}[i]).apply());
                case 7 -> {
                    String mark="done:"+episodeId(index);
                    boolean done=!history.getBoolean(mark,false);
                    SharedPreferences.Editor marks=history.edit().putBoolean(mark,done);
                    if(done)marks.putLong(episodeId(index),0);
                    marks.apply();report(done&&index+1==list.items.size());
                }
            }
        });
    }
    private void seasons(){
        List<Integer> nums=new ArrayList<>();List<String> names=new ArrayList<>();
        for(Playlist.Item it:list.items)if(!nums.contains(it.season)){nums.add(it.season);names.add("Сезон "+it.season);}
        choose("Выберите сезон",names,nums.indexOf(list.items.get(index).season),i->episodes(nums.get(i)));
    }
    private void episodes(int season){
        List<Integer> ids=new ArrayList<>();List<String> names=new ArrayList<>();
        for(int j=0;j<list.items.size();j++){
            Playlist.Item it=list.items.get(j);
            if(it.season==season){names.add("Серия "+it.episode+(history.getBoolean("done:"+episodeId(j),false)?"   ✓":""));ids.add(j);}
        }
        choose("Сезон "+season,names,ids.indexOf(index),i->play(ids.get(i)));
    }
    private void tracks(int type){tracks(type,false);}
    private void tracks(int type,boolean restore){
        boolean audio=type==C.TRACK_TYPE_AUDIO;
        List<String> names=new ArrayList<>();List<TrackSelectionOverride> choices=new ArrayList<>();
        names.add(audio?"По умолчанию":"Авто");choices.add(null);
        int checked=0;
        List<String> labels=list.items.get(index).names;
        Map<String,Integer> audioIds=new LinkedHashMap<>();
        for(Tracks.Group g:player.getCurrentTracks().getGroups()){
            if(g.getType()!=type)continue;
            for(int i=0;i<g.length;i++){
                if(!g.isTrackSupported(i))continue;
                Format f=g.getTrackFormat(i);
                String name;
                if(audio){
                    // HLS rendition identifiers can be sparse. Names follow manifest order.
                    String tag=f.label!=null?f.label:String.valueOf(i);
                    int id=audioIds.computeIfAbsent(tag,k->audioIds.size());
                    name=id<labels.size()?labels.get(id):f.label!=null?f.label:"Дорожка "+(names.size());
                }else {
                    if(f.height<=0)continue;
                    name=f.height+"p";
                }
                if(names.contains(name))continue;
                choices.add(new TrackSelectionOverride(g.getMediaTrackGroup(),i));names.add(name);
                if(g.isTrackSelected(i)&&(audio||player.getTrackSelectionParameters().overrides.containsKey(g.getMediaTrackGroup())))checked=names.size()-1;
            }
        }
        String pref=key+"@"+type;
        if(restore){
            if(names.size()<=1)return;
            if(audio)restoreAudio=false;else restoreVideo=false;
            int idx=names.indexOf(history.getString(pref,""));
            if(idx<1 && !history.contains(pref))idx=names.indexOf(history.getString(audio?"preferredVoice":"preferredQuality",""));
            if(idx>0)player.setTrackSelectionParameters(player.getTrackSelectionParameters()
                .buildUpon().setOverrideForType(choices.get(idx)).build());
            return;
        }
        choose(audio?"Озвучка":"Качество видео",names,checked,i->{
            if(!audio)clearStartupLimit();
            String value=i==0?"":names.get(i);
            SharedPreferences.Editor edit=history.edit().putString(pref,value);
            edit.putString(audio?"preferredVoice":"preferredQuality",value);
            edit.apply();
            TrackSelectionParameters.Builder params=player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(type);
            if(i>0)params.setOverrideForType(choices.get(i));
            player.setTrackSelectionParameters(params.build());menu=false;showBar();
        });
    }
    private boolean requiresLogin;
    void loginRequired(){
        requiresLogin=true;
        error("Источник просит войти для просмотра этой карточки");
    }
    Runnable onStartupFailure;
    void error(String reason){
        if(active&&!closed&&!requiresLogin&&firstFrame!=null&&onStartupFailure!=null){
            Runnable fallback=onStartupFailure;
            onStartupFailure=null;
            failed=true;
            h.post(()->{if(!closed)fallback.run();});
            return;
        }
        if(closed)return;
        failed=true;menu=true;selected=0;
        if(popup!=null)popup.dismiss();
        if(player!=null)player.stop();
        message.setText(reason);message.setVisibility(VISIBLE);
        hint.setText("Выберите действие кнопками ← → и нажмите OK");showBar();
    }
    @Override public void onTracksChanged(Tracks tracks){
        if(closed||failed||player==null)return;
        if(restoreAudio)tracks(C.TRACK_TYPE_AUDIO,true);
        if(restoreVideo)tracks(C.TRACK_TYPE_VIDEO,true);
    }
    @Override public void onPlayerError(PlaybackException e){
        if(closed)return;
        if(!active){
            failed=true;
            if(abandon!=null)h.post(abandon);
            return;
        }
        boolean transientError=e.errorCode==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
            || e.errorCode==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
            || e.errorCode==PlaybackException.ERROR_CODE_IO_UNSPECIFIED;
        if(transientError && !closed && retries<3){
            save();message.setText("Восстанавливаем соединение…");message.setVisibility(VISIBLE);
            h.removeCallbacks(reconnect);h.postDelayed(reconnect,1000L<<retries++);return;
        }
        Playlist.Item item=list.items.get(index);
        if(!alternate && item.alternate!=null && !closed){
            alternate=true;queued=false;restoreAudio=restoreVideo=true;
            player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().clearOverrides().build());
            player.setMediaItem(MediaItem.fromUri(item.alternate),player.getCurrentPosition());
            player.prepare();return;
        }
        error("Не удалось воспроизвести видео");
    }
    @Override public void onPlaybackStateChanged(int state){
        if(!active||closed||failed)return;
        if(state==Player.STATE_BUFFERING && ready && player.getPlayWhenReady() && stalledAt==0){
            stalls++;stalledAt=SystemClock.elapsedRealtime();
        }
        if(state!=Player.STATE_BUFFERING && stalledAt!=0){
            stalledMs+=SystemClock.elapsedRealtime()-stalledAt;stalledAt=0;
        }
        if(state==Player.STATE_READY){
            stableSince=SystemClock.elapsedRealtime();message.setVisibility(GONE);
        }
        if(state==Player.STATE_READY&&!ready){ready=true;report(false);save();}
        if(state==Player.STATE_ENDED){
            completeEpisode();
            if(autoNext() && index+1<list.items.size()){unattended++;play(index+1);}
            else {player.pause();showBar();}
        }
    }
    @Override public void onIsPlayingChanged(boolean playing){if(active&&!closed&&!failed){setKeepScreenOn(playing);showBar();}}
    boolean back(){
        if(!failed && player!=null && autoNext() && index+1<list.items.size() &&
           player.getDuration()>0 && player.getDuration()-player.getCurrentPosition()<=countdown()*1000L){
            cancelNext=true;message.setVisibility(GONE);
            cancelPrefetch();
            Toast.makeText(ctx,"Автопереход отменён",Toast.LENGTH_SHORT).show();return true;
        }
        if(menu&&!failed){menu=false;bar.setVisibility(GONE);return true;}
        return false;
    }
    void key(int k,int repeat){
        unattended=0;
        if(player==null&&!failed)return;
        if(k==21||k==22){
            int dir=k==21?-1:1;
            if(menu){selected=(selected+dir+actions.size())%actions.size();highlight();return;}
            long pos=Math.max(0,player.getCurrentPosition()+dir*(repeat>5?Math.max(30000,history.getInt("seek",10)*1000):history.getInt("seek",10)*1000));
            player.seekTo(player.getDuration()>0?Math.min(pos,player.getDuration()):pos);
            showBar();return;
        }
        if(repeat>0)return;
        if(k==23){if(menu)actions.get(selected).run();else toggle();return;}
        if(failed)return;
        if(k==19||k==20){menu=!menu;showBar();}
        if(k==85)toggle();
        if(k==126)player.play();
        if(k==127)player.pause();
        if(k==87&&index+1<list.items.size())play(index+1);
        if(k==88&&index>0)play(index-1);
        if(k==89||k==90){menu=false;key(k==89?21:22,0);}
    }
    void pause(){if(player!=null){save();player.pause();}}
    void suspend(){
        if(player==null||failed||closed)return;
        pause();suspended=true;h.removeCallbacks(reconnect);cancelPrefetch();player.stop();
    }
    void resume(){
        if(!suspended||closed||failed||player==null)return;
        suspended=false;player.prepare();
    }
    boolean failed(){return failed;}
    void release(){
        if(closed)return;
        closed=true;abandon=null;h.removeCallbacksAndMessages(null);if(popup!=null)popup.dismiss();
        if(player!=null){
            save();player.removeListener(this);player.removeAnalyticsListener(stats);
            screen.setPlayer(null);engine.recycle(!failed&&!suspended);player=null;
        }
    }
}
