# Keep JavascriptInterface methods used by WebView
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
