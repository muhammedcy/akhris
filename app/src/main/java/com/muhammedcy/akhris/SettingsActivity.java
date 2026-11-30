package com.muhammedcy.akhris;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

public class SettingsActivity extends Activity {

    private static final int REQ_BACKUP = 21, REQ_RESTORE = 22;
    private float density;

    private int dp(int v) {
        return (int) (v * density);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        density = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));

        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(getColor(R.color.bar));
        bar.setGravity(Gravity.CENTER_VERTICAL);
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(dp(52), dp(56)));
        TextView t = new TextView(this);
        t.setText("Settings");
        t.setTextColor(Color.WHITE);
        t.setTextSize(22);
        bar.addView(t);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        header(col, "General");
        item(col, "File scan", "Pick a folder and add all EPUB files in it", v -> {
            startActivity(new Intent(this, MainActivity.class).putExtra("action", "scan")
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
        });
        item(col, "Backup", "Save reading progress, bookmarks and quotes to a file", v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "akhris-backup.json");
            startActivityForResult(i, REQ_BACKUP);
        });
        item(col, "Restore", "Load a backup file (books must already be in the library)", v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_RESTORE);
        });
        toggle(col, "Read book when start", "Continue reading the last book on app startup", "readstart", false);

        header(col, "Reading");
        item(col, "Page flipping", "Animation when turning pages", v -> new AlertDialog.Builder(this)
                .setTitle("Page flipping")
                .setSingleChoiceItems(Prefs.FLIPS, Prefs.geti(this, "flip", 0), (d, w) -> {
                    Prefs.puti(this, "flip", w);
                    d.dismiss();
                }).show());
        toggle(col, "Volume keys", "Turn pages with the volume buttons", "volkeys", false);
        item(col, "Text to speech (TTS)", "Reading speed and system voice settings", v -> ttsDialog());
        item(col, "Translator language", "Target language code: " + Prefs.gets(this, "trlang", "en"), v -> {
            final EditText et = new EditText(this);
            et.setText(Prefs.gets(this, "trlang", "en"));
            et.setInputType(InputType.TYPE_CLASS_TEXT);
            new AlertDialog.Builder(this).setTitle("Translate to (e.g. en, tr, so, ar)").setView(et)
                    .setPositiveButton("Save", (d, w) -> {
                        String s = et.getText().toString().trim();
                        if (!s.isEmpty()) Prefs.puts(this, "trlang", s);
                        recreate();
                    }).setNegativeButton("Cancel", null).show();
        });
        item(col, "Dictionary", "Where to look up selected words", v -> new AlertDialog.Builder(this)
                .setTitle("Dictionary")
                .setSingleChoiceItems(new String[]{"Google (define)", "Wiktionary"}, Prefs.geti(this, "dict", 0), (d, w) -> {
                    Prefs.puti(this, "dict", w);
                    d.dismiss();
                }).show());
        toggle(col, "Full-screen mode", "Hide status bar and navigation bar", "fullscreen", true);
        toggle(col, "Brightness by swipe", "Adjust brightness by swiping up and down on the left side of the screen", "brswipe", false);
        toggle(col, "Day-Night by touch", "Switch color modes by touching the upper left corner", "daynight", true);
        toggle(col, "Bookmark by touch", "Add or remove a bookmark by touching the upper right corner", "bmtouch", true);
        toggle(col, "Keep screen on", "Do not let the screen turn off while reading", "keepon", true);

        setContentView(root);
    }

    private void header(LinearLayout col, String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(0xFFF5B800);
        t.setTextSize(18);
        t.setPadding(dp(16), dp(22), dp(16), dp(6));
        col.addView(t);
    }

    private LinearLayout row(LinearLayout col, String title, String sub) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(dp(16), dp(14), dp(16), dp(14));
        TextView a = new TextView(this);
        a.setText(title);
        a.setTextColor(Color.WHITE);
        a.setTextSize(18);
        r.addView(a);
        if (sub != null && !sub.isEmpty()) {
            TextView s = new TextView(this);
            s.setText(sub);
            s.setTextColor(0xFF9FB0B6);
            s.setTextSize(14);
            r.addView(s);
        }
        col.addView(r, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return r;
    }

    private void item(LinearLayout col, String title, String sub, View.OnClickListener l) {
        row(col, title, sub).setOnClickListener(l);
    }

    private void toggle(LinearLayout col, String title, String sub, final String key, boolean def) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView a = new TextView(this);
        a.setText(title);
        a.setTextColor(Color.WHITE);
        a.setTextSize(18);
        txt.addView(a);
        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextColor(0xFF9FB0B6);
        s.setTextSize(14);
        txt.addView(s);
        r.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Switch sw = new Switch(this);
        sw.setChecked(Prefs.getb(this, key, def));
        sw.setOnCheckedChangeListener((v, on) -> Prefs.putb(this, key, on));
        r.addView(sw);
        r.setOnClickListener(v -> sw.toggle());
        col.addView(r, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void ttsDialog() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(16), dp(20), dp(8));
        final TextView val = new TextView(this);
        val.setTextSize(16);
        val.setText("Speech rate: " + Prefs.geti(this, "ttsrate", 100) + "%");
        l.addView(val);
        SeekBar sb = new SeekBar(this);
        sb.setMax(150);
        sb.setProgress(Prefs.geti(this, "ttsrate", 100) - 50);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                val.setText("Speech rate: " + (p + 50) + "%");
                Prefs.puti(SettingsActivity.this, "ttsrate", p + 50);
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        l.addView(sb);
        new AlertDialog.Builder(this).setTitle("Text to speech").setView(l)
                .setPositiveButton("OK", null)
                .setNeutralButton("System TTS settings", (d, w) -> {
                    try {
                        startActivity(new Intent("com.android.settings.TTS_SETTINGS"));
                    } catch (Exception e) {
                        Toast.makeText(this, "Not available on this phone", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        try {
            if (req == REQ_BACKUP) {
                try (OutputStream out = getContentResolver().openOutputStream(u)) {
                    out.write(Lib.get(this).exportState().getBytes("UTF-8"));
                }
                Toast.makeText(this, "Backup saved", Toast.LENGTH_LONG).show();
            } else if (req == REQ_RESTORE) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                try (InputStream in = getContentResolver().openInputStream(u)) {
                    byte[] buf = new byte[8192];
                    int r;
                    while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
                }
                int n = Lib.get(this).importState(bo.toString("UTF-8"));
                Toast.makeText(this, "Restored " + n + " books", Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
