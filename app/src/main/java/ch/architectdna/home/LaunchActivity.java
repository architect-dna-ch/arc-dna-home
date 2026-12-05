package ch.architectdna.home;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

/** Hub tile "Launch": upload this week so far, then open architect-dna.ch/launch. */
public class LaunchActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Toast.makeText(this, L.t("Lädt deine Musikwoche hoch …"), Toast.LENGTH_SHORT).show();
        final Activity a = this;
        new Thread(() -> {
            int n = LaunchUploader.upload(getApplicationContext(), true);
            runOnUiThread(() -> {
                String msg = n > 0 ? n + L.t(" Songs online") : n == 0 ? L.t("Diese Woche noch keine Musik")
                    : n == -2 ? L.t("Launch gehört einem anderen Gerät") : L.t("Hochladen hat nicht geklappt");
                Toast.makeText(a, msg, Toast.LENGTH_SHORT).show();
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://architect-dna.ch/launch"))); } catch (Exception ignored) { }
                finish();
            });
        }, "arc-launch-now").start();
    }
}
