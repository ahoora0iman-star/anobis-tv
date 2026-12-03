# Keep the WebView JS bridge and the activity: R8 must not rename or
# strip the @JavascriptInterface methods, or the site bridge breaks.
-keepattributes JavascriptInterface
-keepclassmembers class com.anobis.tv.MainActivity$BusyBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.anobis.tv.MainActivity { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
