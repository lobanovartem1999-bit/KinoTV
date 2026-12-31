-keepclassmembers class tv.kino.app.MainActivity$Controls {
    @android.webkit.JavascriptInterface <methods>;
}
# Room 2.6 instantiates this generated class through reflection.
-keep class tv.kino.app.LibraryDb_Impl { public <init>(); }
-keepnames class tv.kino.app.LibraryDb
