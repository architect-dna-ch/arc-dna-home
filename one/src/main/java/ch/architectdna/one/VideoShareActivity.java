package ch.architectdna.one;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** "Teilen → Auf ARC One" from YouTube: the video (also live streams) plays in a card on the home screen. */
public class VideoShareActivity extends Activity {
    private static final Pattern ID = Pattern.compile("(?:v=|youtu\\.be/|/live/|/shorts/|/embed/)([A-Za-z0-9_-]{11})");

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String text = getIntent() == null ? null : getIntent().getStringExtra(Intent.EXTRA_TEXT);
        Matcher m = text == null ? null : ID.matcher(text);
        if (m == null || !m.find()) {
            Toast.makeText(this, L.t("Kein YouTube-Link"), Toast.LENGTH_SHORT).show();
            finish(); return;
        }
        getSharedPreferences("home", MODE_PRIVATE).edit().putString("yt_id", m.group(1)).apply();
        startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(getPackageName())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }
}
