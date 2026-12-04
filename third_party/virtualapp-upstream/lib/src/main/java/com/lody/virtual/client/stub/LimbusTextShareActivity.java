package com.lody.virtual.client.stub;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

/** Non-exported bridge for the TextView selection menu on OEM Android builds. */
public final class LimbusTextShareActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            String text = getIntent().getStringExtra(Intent.EXTRA_TEXT);
            if (text == null || text.isEmpty() || text.length() > 65536) return;
            Intent target = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(target, null));
        } catch (ActivityNotFoundException | SecurityException error) {
            Toast.makeText(this, "当前系统无法打开分享，可使用复制", Toast.LENGTH_SHORT).show();
            Log.w("LimbusVA", "System text chooser unavailable: " + error.getClass().getSimpleName());
        } finally { finish(); }
    }
}
