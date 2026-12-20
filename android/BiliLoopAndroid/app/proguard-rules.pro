# Keep JavaScript bridge methods available to WebView.
-keepclassmembers class com.bililoop.app.PlayerBridge {
    @android.webkit.JavascriptInterface <methods>;
}
