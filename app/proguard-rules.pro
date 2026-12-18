# WebView에서 호출하는 JavaScript 인터페이스 메서드는 지우지 않습니다.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
