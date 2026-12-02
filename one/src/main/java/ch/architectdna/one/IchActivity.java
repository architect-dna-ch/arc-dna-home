package ch.architectdna.one;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.WebSettings;
import android.webkit.WebView;

/** "Wer ich bin": who I was, who I am, who I could be, what I put down. Offline, only on this phone. */
public class IchActivity extends Activity {
    private WebView web;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // the roles are kept in this app's own storage
        s.setAllowFileAccess(true);
        web.setBackgroundColor(0xFF131119);
        web.loadUrl("file:///android_asset/ich.html");
        setContentView(web);
    }

    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
}
