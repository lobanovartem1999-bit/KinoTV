package tv.kino.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class Release231Test {
    @Test public void manualIntroReplacesSource(){
        assertEquals(30000,PlaybackRules.skip(10,180000,30000,0,90000,150000));
        assertEquals(-1,PlaybackRules.skip(31000,180000,30000,0,90000,150000));
        assertEquals(90000,PlaybackRules.skip(31000,180000,0,0,90000,150000));
        assertEquals(180000,PlaybackRules.skip(160000,180000,30000,0,90000,150000));
    }
    @Test public void allCountdownModes(){
        assertFalse(PlaybackRules.autoNext(false,false,0,0));
        for(int seconds:new int[]{5,10,20}){
            assertTrue(PlaybackRules.autoNext(false,false,seconds,1));
            assertFalse(PlaybackRules.autoNext(false,false,seconds,2));
            assertFalse(PlaybackRules.autoNext(true,false,seconds,0));
            assertFalse(PlaybackRules.autoNext(false,true,seconds,0));
        }
    }
    @Test public void newestEpisodeByNumber(){
        Playlist p=new Playlist("");
        p.items.add(new Playlist.Item(2,"спец","",null));
        assertNull(PlaybackRules.latest(p));
        p.items.add(new Playlist.Item(2,"10","",null));
        p.items.add(new Playlist.Item(2,"9","",null));
        p.items.add(new Playlist.Item(1,"20","",null));
        p.items.add(new Playlist.Item(2,"спец","",null));
        assertEquals("С2 · Э10",PlaybackRules.latest(p));
    }
    @Test public void playerTypes(){
        assertEquals(100L,PlayerBackup.value("host/path#1-2",100));
        assertEquals(1f,PlayerBackup.value("speed",1));
        assertEquals(30,PlayerBackup.value("intro:host/path",30));
        assertEquals(true,PlayerBackup.value("done:host/path#1-2",true));
        assertEquals("host/path",PlayerBackup.value("resume-path:/path","host/path"));
        assertEquals("voice",PlayerBackup.value("host/path@1","voice"));
        assertEquals(-256,PlayerBackup.value("color",-256));
    }
    @Test public void rejectBrokenPreferences(){
        for(String key:new String[]{"speed","size","scale","seek","countdown","intro:host/path","color","host/path","done:host/path#1-2","resume-path:/path"})
            assertThrows(IllegalArgumentException.class,()->PlayerBackup.value(key,999));
        assertThrows(IllegalArgumentException.class,()->PlayerBackup.value("host/path#1-2","100"));
    }
}
