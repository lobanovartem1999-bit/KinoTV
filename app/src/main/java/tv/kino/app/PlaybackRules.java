package tv.kino.app;

final class PlaybackRules {
    static boolean autoNext(boolean cancelled,boolean timer,int seconds,int unattended){
        return !cancelled&&!timer&&seconds>0&&unattended<2;
    }
    static long skip(long at,long end,long intro,long start,long finish,long credits){
        if(intro>0&&intro<end){
            if(at<intro)return intro;
        }else if(start>=0&&at>=start&&at<finish&&finish<end)return finish;
        return credits>0&&at>=credits&&at<end-1000?end:-1;
    }
    static String latest(Playlist list){
        int season=-1,episode=-1;
        for(Playlist.Item item:list.items){
            if(item.season<0||item.episode==null||!item.episode.matches("[0-9]{1,5}"))continue;
            int number=Integer.parseInt(item.episode);
            if(item.season>season||item.season==season&&number>episode){
                season=item.season;episode=number;
            }
        }
        return season<0?null:"С"+season+" · Э"+episode;
    }
}
