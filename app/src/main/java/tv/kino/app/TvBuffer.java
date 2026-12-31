package tv.kino.app;

import android.content.Context;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.upstream.DefaultAllocator;
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class TvBuffer extends DefaultLoadControl {
    private final DefaultBandwidthMeter meter;
    final DeviceTier tier;
    // Accessed by ExoPlayer's playback thread. One segment can cross either
    // target. No new segment is requested once the preview has enough data.
    private volatile boolean staging;
    void stage(boolean value){staging=value;}
    TvBuffer(Context context,DeviceTier tier){
        super(new DefaultAllocator(true,65536),8000,40000,tier==DeviceTier.LIGHT?850:400,2200,
              tier.bufferMiB*1024*1024,false,0,false);
        this.tier=tier;
        meter=DefaultBandwidthMeter.getSingletonInstance(context);
    }
    long rate(){return meter.getBitrateEstimate();}
    int nextWindowMs(){return rate()>=8000000?60000:35000;}
    @Override public boolean shouldContinueLoading(Parameters p){
        if(staging && (p.bufferedDurationUs>=1800000L ||
                getAllocator().getTotalBytesAllocated()>=3*1024*1024))return false;
        long rate=meter.getBitrateEstimate();
        int seconds=rate>=15000000?15:rate>=5000000?25:40;
        return p.bufferedDurationUs<Math.min(seconds,tier.maxSeconds)*1000000L && super.shouldContinueLoading(p);
    }
}
