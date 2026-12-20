# Keep WebView JS bridge methods
-keepclassmembers class com.local.majchartimporter.ui.MainActivity$BlobDownloadBridge {
    @android.webkit.JavascriptInterface <methods>;
}
