package ch.architectdna.notes;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * ARC Notes as an app: architect-dna.ch/notes in a full-screen WebView. Encryption happens in the page
 * (Web Crypto); the notes are kept encrypted in this app's storage and work offline (service worker).
 * Sharing text to ARC Notes from any app opens it with that text ready to paste.
 */
public class NotesActivity extends Activity {
    private WebView web;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(0xFF0E0E0D);
        getWindow().setNavigationBarColor(0xFF0E0E0D);
        web = new WebView(this);
        web.setBackgroundColor(0xFF0E0E0D);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("architect-dna.ch".equals(u.getHost()) && u.getPath() != null && u.getPath().startsWith("/notes")) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }
        });
        if (b != null) web.restoreState(b); else web.loadUrl("https://architect-dna.ch/notes");
        setContentView(web);
        shared(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); shared(i); }

    /** Text shared from another app goes to the clipboard, ready to paste into a note. */
    private void shared(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction())) return;
        String t = i.getStringExtra(Intent.EXTRA_TEXT);
        if (t == null || t.isEmpty()) return;
        android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("ARC Notes", t));
        android.widget.Toast.makeText(this, "Kopiert – in einer Notiz einfügen", android.widget.Toast.LENGTH_SHORT).show();
    }

    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); web.saveState(o); }

    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
}
