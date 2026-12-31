package tv.kino.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import java.util.Collections;

/** One main-thread lease for the current video OR the focused poster, never both. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class PlaybackEngine {
    private final Context app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable expire=this::trim;
    private ExoPlayer player;
    private TrackSelectionParameters defaults;
    private boolean leased;
    private String origin;
    TvBuffer buffer;
    boolean reused;
    PlaybackEngine(Context context){app=context.getApplicationContext();}

    void warm(DeviceTier tier,String referer){
        if(leased)return;
        if(player!=null && (buffer.tier!=tier || !referer.equals(origin)))trim();
        if(player==null){
            origin=referer;
            OkHttpDataSource.Factory http=new OkHttpDataSource.Factory(Transport.VIDEO.newBuilder()
                .addInterceptor(new SegmentGuard(Transport.VIDEO)).build())
                .setDefaultRequestProperties(Collections.singletonMap("Referer",origin));
            buffer=new TvBuffer(app,tier);
            player=new ExoPlayer.Builder(app).setLoadControl(buffer)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(http))
                .setAudioAttributes(AudioAttributes.DEFAULT,false).build();
            defaults=player.getTrackSelectionParameters();
            reused=false;
        }
        main.removeCallbacks(expire);
        main.postDelayed(expire,tier.idleMs);
    }
    ExoPlayer acquire(DeviceTier tier,String referer,boolean active){
        if(leased)throw new IllegalStateException("Player already in use");
        warm(tier,referer);
        main.removeCallbacks(expire);
        buffer.stage(!active);
        player.setAudioAttributes(AudioAttributes.DEFAULT,active);
        leased=true;
        return player;
    }
    // The owner detaches every view and listener before returning the player.
    void recycle(boolean healthy){
        leased=false;
        if(!healthy || buffer.tier.idleMs==0 || player.getPlayerError()!=null){trim();return;}
        player.pause();
        player.stop();
        player.clearMediaItems();
        player.clearVideoSurface();
        player.setAudioAttributes(AudioAttributes.DEFAULT,false);
        player.setTrackSelectionParameters(defaults);
        player.setPreloadConfiguration(ExoPlayer.PreloadConfiguration.DEFAULT);
        player.setPlaybackSpeed(1f);
        buffer.stage(false);
        reused=true;
        main.postDelayed(expire,buffer.tier.idleMs);
    }
    void trim(){
        if(leased)return;
        main.removeCallbacks(expire);
        if(player!=null)player.release();
        player=null;defaults=null;buffer=null;
    }
}
