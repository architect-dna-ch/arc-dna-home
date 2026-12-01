package ch.architectdna.home;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/** ARC Stark lives on the web (architect-dna.ch/sticker), so it can be shared with anyone; this opens it. */
public class StickerStudioActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://architect-dna.ch/sticker"))); }
        catch (RuntimeException ignored) { }
        finish();
    }
}
