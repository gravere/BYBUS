package com.lody.virtual.client.automation;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.*;
import java.io.IOException;
import java.io.InputStream;

public final class OwnedSurfaceActivity extends Activity {
    private TextView glyph;
    private ImageView icon;
    private Typeface[] fonts = new Typeface[2];
    private Bitmap[] icons = new Bitmap[2];
    private int variant;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(1);
        panel.setPadding(20, 20, 20, 20);
        TextView title = new TextView(this); title.setText("BYBUS owned QA — not game acceptance");
        title.setTextSize(20); panel.addView(title);
        glyph = new TextView(this); glyph.setTextSize(76);
        glyph.setTextColor(Color.rgb(24, 92, 124)); panel.addView(glyph);
        icon = new ImageView(this); icon.setScaleType(ImageView.ScaleType.FIT_START); panel.addView(icon, 130, 130);
        for (int i = 0; i < 2; i++) {
            fonts[i] = Typeface.createFromAsset(getAssets(), "qa-" + i + ".ttf");
            try (InputStream input = getAssets().open("qa-" + i + ".png")) {
                icons[i] = BitmapFactory.decodeStream(input);
                if (icons[i] == null) throw new IOException("Empty icon");
            } catch (IOException e) { throw new IllegalStateException(e); }
        }
        Button toggle = new Button(this); toggle.setText("Switch authored font/icon A/B");
        toggle.setOnClickListener(v -> { variant ^= 1; display(); }); panel.addView(toggle);
        setContentView(panel);
        display();
    }

    private void display() {
        glyph.setTypeface(fonts[variant]); glyph.setText("\uE031 \uE031 \uE031");
        if (!glyph.getPaint().hasGlyph("\uE031")) throw new IllegalStateException("QA glyph missing");
        icon.setImageBitmap(icons[variant]);
    }
}
