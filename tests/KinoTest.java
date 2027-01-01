package tv.kino.app;

import org.junit.Test;

public class KinoTest {
    private static final String[] NONE = {};
    @Test public void catalog() throws Exception { CatalogHtmlTest.main(NONE); }
    @Test public void lift() throws Exception { LiftMirrorTest.main(NONE); }
    @Test public void login() throws Exception { LordLoginTest.main(NONE); }
    @Test public void mirrors() throws Exception { MirrorDiscoveryTest.main(NONE); }
    @Test public void segments() throws Exception { SegmentGuardTest.main(NONE); }
}
