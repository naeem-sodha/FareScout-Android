# Retain WebView bridge names called by bundled JavaScript.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
