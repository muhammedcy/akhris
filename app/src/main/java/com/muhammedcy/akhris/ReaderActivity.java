package com.muhammedcy.akhris;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.view.ActionMode;
import android.view.Menu;
import android.view.MenuItem;
import org.json.JSONArray;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Simple reader: scroll or tap the sides to turn pages, tap the middle for font size and color. */
public class ReaderActivity extends Activity {

    public static final String EXTRA_ID = "id";
    private static final String HOST = "epub.local";

    private Lib lib;
    private Lib.Book book;
    private EpubBook epub;

    private FrameLayout root;
    private WebView web;
    private LinearLayout topBar, bottomBar;
    private TextView tvInfo, tvSize, btnListen, btnPause, miniText, miniPause;
    private LinearLayout mini;
    private TextView footer;
    private boolean selecting = false;
    private final View[] swatches = new View[Prefs.COLORS.length];

    private int ch, token = 0, inited = -1;
    private boolean ready = false, htmlMode = false, barsShown = false;
    private float startFrac = 0f, density;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable saveRun = () -> lib.save();

    private int dp(int v) {
        return Math.round(v * density);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        lib = Lib.get(this);
        book = lib.byId(getIntent().getStringExtra(EXTRA_ID));
        if (book == null) {
            finish();
            return;
        }
        try {
            epub = EpubBook.open(lib.bookFile(book));
        } catch (Exception e) {
            Toast.makeText(this, "Cannot open this book", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        density = getResources().getDisplayMetrics().density;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        root = new FrameLayout(this);
        web = new SelWebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setTextZoom(100);
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);
        ws.setLoadWithOverviewMode(false);
        ws.setUseWideViewPort(false);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new Client());

        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || selecting) return false;
                float dx = e2.getX() - e1.getX(), dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > dp(40) && Math.abs(dx) > Math.abs(dy) * 1.3f) {
                    if (barsShown) hideBars();
                    page(dx < 0 ? 1 : -1);
                    return true;
                }
                return false;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                WebView.HitTestResult r = web.getHitTestResult();
                if (r != null && (r.getType() == WebView.HitTestResult.SRC_ANCHOR_TYPE
                        || r.getType() == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)) {
                    return false;
                }
                onTap(e.getX());
                return false;
            }
        });
        web.setOnTouchListener((v, e) -> {
            gd.onTouchEvent(e);
            return false;
        });
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        buildBars();
        setContentView(root);

        applyColors();
        ch = Math.max(0, Math.min(book.ch, epub.spine.size() - 1));
        openChapter(ch, book.frac);
        book.last = System.currentTimeMillis();
        lib.save();
    }

    private boolean listening() {
        return TtsService.running && book != null && book.id.equals(TtsService.bookId);
    }

    private final Runnable follow = new Runnable() {
        @Override
        public void run() {
            if (book == null) return;
            if (listening()) {
                if (book.ch != ch) openChapter(book.ch, book.frac);
                else if (ready && TtsService.curText != null)
                    web.evaluateJavascript("AK.followText(" + JSONObject.quote(TtsService.curText) + "," + book.frac + ")", null);
            }
            if (barsShown) updateInfo();
            updateListenUi();
            h.postDelayed(this, 700);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        if (book == null) return;
        h.removeCallbacks(follow);
        h.postDelayed(follow, 500);
    }

    private void toggleListen() {
        if (listening()) {
            stopListen();
            return;
        }
        if (!ready) {
            startListen(null);
            return;
        }
        web.evaluateJavascript("AK.pageStart()", v -> {
            String t = "";
            try {
                t = new JSONArray("[" + v + "]").getString(0).trim();
            } catch (Exception ignored) {
            }
            startListen(t.isEmpty() ? null : t);
        });
    }

    private void startListen(String find) {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 5);
        }
        Intent i = new Intent(this, TtsService.class).setAction(TtsService.ACTION_START)
                .putExtra("id", book.id).putExtra("ch", ch).putExtra("frac", book.frac);
        if (find != null) i.putExtra("find", find);
        startForegroundService(i);
        hideBars();
        TtsService.running = true;
        TtsService.paused = false;
        TtsService.bookId = book.id;
        updateListenUi();
    }

    private void togglePause() {
        startService(new Intent(this, TtsService.class).setAction(TtsService.ACTION_TOGGLE));
        TtsService.paused = !TtsService.paused;
        updateListenUi();
    }

    private void stopListen() {
        startService(new Intent(this, TtsService.class).setAction(TtsService.ACTION_STOP));
        TtsService.running = false;
        updateListenUi();
    }

    private void updateListenUi() {
        boolean on = listening();
        if (btnListen != null) {
            btnListen.setText(on ? "■ Stop" : "▶ Listen");
            btnPause.setVisibility(on ? View.VISIBLE : View.GONE);
            btnPause.setText(TtsService.paused ? "▶ Resume" : "⏸ Pause");
        }
        if (mini != null) {
            mini.setVisibility(on && !barsShown ? View.VISIBLE : View.GONE);
            miniText.setText(TtsService.paused ? "Paused" : "🔊 Reading aloud");
            miniPause.setText(TtsService.paused ? "▶" : "⏸");
        }
    }

    // ---------------- voice settings ----------------

    private android.speech.tts.TextToSpeech probe;

    private void voiceDialog() {
        hideBars();
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(22), dp(12), dp(22), 0);
        final int[] rate = {Prefs.ttsRate(this)}, pitch = {Prefs.ttsPitch(this)};
        final TextView tr = new TextView(this);
        tr.setText("Speed: " + rate[0] + "%");
        tr.setTextSize(15);
        l.addView(tr);
        android.widget.SeekBar sr = new android.widget.SeekBar(this);
        sr.setMax(200);
        sr.setProgress(rate[0] - 50);
        l.addView(sr);
        final TextView tp = new TextView(this);
        tp.setText("Pitch: " + pitch[0] + "%");
        tp.setTextSize(15);
        tp.setPadding(0, dp(12), 0, 0);
        l.addView(tp);
        android.widget.SeekBar spb = new android.widget.SeekBar(this);
        spb.setMax(150);
        spb.setProgress(pitch[0] - 50);
        l.addView(spb);
        sr.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(android.widget.SeekBar b, int p, boolean u) {
                rate[0] = p + 50;
                tr.setText("Speed: " + rate[0] + "%");
            }

            public void onStartTrackingTouch(android.widget.SeekBar b) {
            }

            public void onStopTrackingTouch(android.widget.SeekBar b) {
            }
        });
        spb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(android.widget.SeekBar b, int p, boolean u) {
                pitch[0] = p + 50;
                tp.setText("Pitch: " + pitch[0] + "%");
            }

            public void onStartTrackingTouch(android.widget.SeekBar b) {
            }

            public void onStopTrackingTouch(android.widget.SeekBar b) {
            }
        });
        TextView tv = new TextView(this);
        tv.setText("Voice");
        tv.setTextSize(15);
        tv.setPadding(0, dp(12), 0, 0);
        l.addView(tv);
        final android.widget.Spinner sp = new android.widget.Spinner(this);
        l.addView(sp);
        final java.util.List<String> names = new java.util.ArrayList<>();
        final java.util.List<String> labels = new java.util.ArrayList<>();
        names.add("");
        labels.add("Default (book language)");
        final android.widget.ArrayAdapter<String> ad = new android.widget.ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, labels);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);

        if (probe != null) probe.shutdown();
        probe = new android.speech.tts.TextToSpeech(this, st -> h.post(() -> {
            if (st != android.speech.tts.TextToSpeech.SUCCESS || probe == null) return;
            try {
                String lang = book.lang == null || book.lang.isEmpty() ? Locale.getDefault().getLanguage()
                        : Locale.forLanguageTag(book.lang).getLanguage();
                java.util.List<android.speech.tts.Voice> vs = new java.util.ArrayList<>();
                java.util.List<android.speech.tts.Voice> other = new java.util.ArrayList<>();
                for (android.speech.tts.Voice v : probe.getVoices()) {
                    if (v.getLocale() != null && v.getLocale().getLanguage().equals(lang)) vs.add(v);
                    else other.add(v);
                }
                java.util.Comparator<android.speech.tts.Voice> cmp = (a, b2) -> a.getName().compareTo(b2.getName());
                java.util.Collections.sort(vs, cmp);
                java.util.Collections.sort(other, cmp);
                vs.addAll(other);
                int n = 1;
                for (android.speech.tts.Voice v : vs) {
                    names.add(v.getName());
                    labels.add(n++ + ". " + v.getLocale().getDisplayName() + (v.isNetworkConnectionRequired() ? " (online)" : "")
                            + "  –  " + v.getName());
                }
                ad.notifyDataSetChanged();
                int sel = names.indexOf(Prefs.ttsVoice(this));
                sp.setSelection(Math.max(0, sel));
            } catch (Exception ignored) {
            }
        }));

        final android.app.AlertDialog d = new android.app.AlertDialog.Builder(this)
                .setTitle("Voice settings")
                .setView(l)
                .setPositiveButton("Save", (x, w) -> {
                    int pos = sp.getSelectedItemPosition();
                    Prefs.setTts(this, rate[0], pitch[0], pos >= 0 && pos < names.size() ? names.get(pos) : "");
                    Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("Test", null)
                .setNegativeButton("Phone voices", (x, w) -> {
                    try {
                        startActivity(new Intent("com.android.settings.TTS_SETTINGS"));
                    } catch (Exception e) {
                        Toast.makeText(this, "Not available", Toast.LENGTH_SHORT).show();
                    }
                })
                .create();
        d.setOnDismissListener(x -> {
            if (probe != null) {
                probe.shutdown();
                probe = null;
            }
        });
        d.setOnShowListener(x -> d.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            if (probe == null) return;
            try {
                int pos = sp.getSelectedItemPosition();
                String name = pos > 0 && pos < names.size() ? names.get(pos) : "";
                if (name.isEmpty()) {
                    if (book.lang != null && !book.lang.isEmpty()) probe.setLanguage(Locale.forLanguageTag(book.lang));
                } else {
                    for (android.speech.tts.Voice vv : probe.getVoices()) if (vv.getName().equals(name)) probe.setVoice(vv);
                }
                probe.setSpeechRate(rate[0] / 100f);
                probe.setPitch(pitch[0] / 100f);
                String raw = epub.text(epub.spine.get(ch));
                String t = raw == null ? "" : EpubBook.plain(raw);
                int a = Math.min(Math.max(0, Math.round(book.frac * t.length())), Math.max(0, t.length() - 1));
                String sample = t.substring(a, Math.min(t.length(), a + 180));
                if (sample.trim().isEmpty()) sample = book.title;
                probe.speak(sample, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "test");
            } catch (Exception ignored) {
            }
        }));
        d.show();
    }

    private void showQuotes() {
        hideBars();
        Quotes.show(this, java.util.Collections.singletonList(book), false, (b, c, f) -> openChapter(c, f));
    }

    // ---------------- text selection: Copy / Quote ----------------

    private class SelWebView extends WebView {
        SelWebView(Context c) {
            super(c);
        }

        @Override
        public ActionMode startActionMode(ActionMode.Callback cb, int type) {
            selecting = true;
            return super.startActionMode(new SelCallback(cb), type);
        }

        @Override
        public ActionMode startActionMode(ActionMode.Callback cb) {
            selecting = true;
            return super.startActionMode(new SelCallback(cb));
        }
    }

    private class SelCallback extends ActionMode.Callback2 {
        private final ActionMode.Callback orig;

        SelCallback(ActionMode.Callback o) {
            orig = o;
        }

        private void fill(Menu m) {
            m.clear();
            m.add(0, 1, 0, "Copy").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
            m.add(0, 2, 1, "Quote").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
            m.add(0, 3, 2, "Read").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        }

        @Override
        public boolean onCreateActionMode(ActionMode mode, Menu menu) {
            orig.onCreateActionMode(mode, menu);
            fill(menu);
            return true;
        }

        @Override
        public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
            fill(menu);
            return true;
        }

        @Override
        public boolean onActionItemClicked(final ActionMode mode, MenuItem item) {
            final int id = item.getItemId();
            web.evaluateJavascript("(function(){var s=window.getSelection();return s?s.toString():'';})()", v -> {
                String t = "";
                try {
                    t = new JSONArray("[" + v + "]").getString(0).trim();
                } catch (Exception ignored) {
                }
                mode.finish();
                web.evaluateJavascript("window.getSelection().removeAllRanges()", null);
                if (t.isEmpty()) return;
                if (id == 1) {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("text", t));
                    Toast.makeText(ReaderActivity.this, "Copied", Toast.LENGTH_SHORT).show();
                } else if (id == 2) {
                    Quotes.add(ReaderActivity.this, book, t, ch, book.frac);
                } else {
                    startListen(t);
                }
            });
            return true;
        }

        @Override
        public void onDestroyActionMode(ActionMode mode) {
            h.postDelayed(() -> selecting = false, 300);
            orig.onDestroyActionMode(mode);
        }

        @Override
        public void onGetContentRect(ActionMode mode, View view, android.graphics.Rect outRect) {
            if (orig instanceof ActionMode.Callback2) ((ActionMode.Callback2) orig).onGetContentRect(mode, view, outRect);
            else super.onGetContentRect(mode, view, outRect);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(follow);
        if (book != null) {
            h.removeCallbacks(saveRun);
            lib.save();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (web != null) web.destroy();
        if (epub != null) epub.close();
    }

    @Override
    public void onBackPressed() {
        if (barsShown) hideBars();
        else super.onBackPressed();
    }

    // ---------------- bars ----------------

    private TextView button(String text, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(18);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(8), dp(10), dp(8), dp(10));
        t.setOnClickListener(l);
        return t;
    }

    private void buildBars() {
        int barBg = 0xF0262626;

        topBar = new LinearLayout(this);
        topBar.setBackgroundColor(barBg);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setOnClickListener(v -> finish());
        topBar.addView(back, new LinearLayout.LayoutParams(dp(50), dp(52)));
        TextView title = new TextView(this);
        title.setText(book.title);
        title.setTextColor(Color.WHITE);
        title.setTextSize(17);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        topBar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topBar.setVisibility(View.GONE);
        root.addView(topBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.VERTICAL);
        bottomBar.setBackgroundColor(barBg);
        bottomBar.setPadding(dp(8), dp(8), dp(8), dp(14));

        tvInfo = new TextView(this);
        tvInfo.setTextColor(0xFFCCCCCC);
        tvInfo.setTextSize(14);
        tvInfo.setGravity(Gravity.CENTER);
        tvInfo.setPadding(0, 0, 0, dp(4));
        bottomBar.addView(tvInfo);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams w1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(button("‹ Prev", v -> prevChapter(false)), w1);
        row.addView(button("A−", v -> changeSize(-1)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvSize = new TextView(this);
        tvSize.setTextColor(Color.WHITE);
        tvSize.setTextSize(18);
        tvSize.setGravity(Gravity.CENTER);
        row.addView(tvSize, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f));
        row.addView(button("A+", v -> changeSize(1)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(button("Next ›", v -> nextChapter()), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bottomBar.addView(row);

        LinearLayout colors = new LinearLayout(this);
        colors.setGravity(Gravity.CENTER);
        colors.setPadding(0, dp(8), 0, 0);
        for (int i = 0; i < Prefs.COLORS.length; i++) {
            final int k = i;
            View s = new View(this);
            s.setOnClickListener(v -> {
                Prefs.setMode(this, k);
                applyCfg();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(44), dp(44));
            lp.setMargins(dp(12), 0, dp(12), 0);
            colors.addView(s, lp);
            swatches[i] = s;
        }
        bottomBar.addView(colors);

        LinearLayout row3 = new LinearLayout(this);
        row3.setGravity(Gravity.CENTER);
        row3.setPadding(0, dp(8), 0, 0);
        btnListen = button("▶ Listen", v -> toggleListen());
        btnPause = button("⏸ Pause", v -> togglePause());
        TextView bv = button("🔊 Voice", v -> voiceDialog());
        TextView bq = button("❝ Quotes", v -> showQuotes());
        for (TextView t : new TextView[]{btnListen, btnPause, bv, bq}) {
            t.setTextSize(15);
            row3.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        bottomBar.addView(row3);

        footer = new TextView(this);
        footer.setTextSize(12);
        footer.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        flp.bottomMargin = dp(10);
        root.addView(footer, flp);

        mini = new LinearLayout(this);
        mini.setGravity(Gravity.CENTER_VERTICAL);
        mini.setPadding(dp(18), dp(4), dp(6), dp(4));
        GradientDrawable mb = new GradientDrawable();
        mb.setColor(0xF0262626);
        mb.setCornerRadius(dp(26));
        mini.setBackground(mb);
        miniText = new TextView(this);
        miniText.setTextColor(Color.WHITE);
        miniText.setTextSize(15);
        mini.addView(miniText, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        miniPause = button("⏸", v -> togglePause());
        miniPause.setTextSize(20);
        mini.addView(miniPause, new LinearLayout.LayoutParams(dp(52), dp(48)));
        TextView ms = button("■", v -> stopListen());
        ms.setTextSize(20);
        mini.addView(ms, new LinearLayout.LayoutParams(dp(52), dp(48)));
        mini.setVisibility(View.GONE);
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        mlp.bottomMargin = dp(18);
        root.addView(mini, mlp);

        bottomBar.setVisibility(View.GONE);
        root.addView(bottomBar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
    }

    private void showBars() {
        barsShown = true;
        updateInfo();
        topBar.setVisibility(View.VISIBLE);
        bottomBar.setVisibility(View.VISIBLE);
        updateListenUi();
    }

    private void hideBars() {
        barsShown = false;
        topBar.setVisibility(View.GONE);
        bottomBar.setVisibility(View.GONE);
        updateListenUi();
    }

    private void updateInfo() {
        tvInfo.setText("Chapter " + (ch + 1) + " / " + epub.spine.size() + "    ·    " + Math.round(book.progress() * 100) + "%");
        tvSize.setText(String.valueOf(Prefs.size(this)));
        updateListenUi();
        int mode = Prefs.mode(this);
        for (int i = 0; i < swatches.length; i++) {
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(Color.parseColor(Prefs.COLORS[i][0]));
            g.setStroke(dp(i == mode ? 4 : 1), i == mode ? 0xFFE0A050 : 0xFF888888);
            swatches[i].setBackground(g);
        }
    }

    // ---------------- colors / size ----------------

    @SuppressWarnings("deprecation")
    private void applyColors() {
        int mode = Prefs.mode(this);
        int bg = Color.parseColor(Prefs.COLORS[mode][0]);
        root.setBackgroundColor(bg);
        if (footer != null) footer.setTextColor((Color.parseColor(Prefs.COLORS[mode][1]) & 0x00FFFFFF) | 0x88000000);
        web.setBackgroundColor(bg);
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        getWindow().getDecorView().setSystemUiVisibility(Prefs.isLight(mode)
                ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0);
    }

    private void applyCfg() {
        applyColors();
        updateInfo();
        if (ready) web.evaluateJavascript("AK.apply(" + JSONObject.quote(Prefs.cfg(this)) + ")", null);
    }

    private void changeSize(int d) {
        Prefs.setSize(this, Prefs.size(this) + d);
        applyCfg();
    }

    // ---------------- navigation ----------------

    private void onTap(float x) {
        if (selecting) return;
        if (barsShown) {
            hideBars();
            return;
        }
        int w = web.getWidth();
        if (x < w * 0.3f) page(-1);
        else if (x > w * 0.7f) page(1);
        else showBars();
    }

    private void page(final int dir) {
        if (!ready) return;
        web.evaluateJavascript("AK.page(" + dir + ")", v -> {
            if (v == null) return;
            if (v.contains("end")) nextChapter();
            else if (v.contains("start")) prevChapter(true);
        });
    }

    private void nextChapter() {
        if (ch < epub.spine.size() - 1) openChapter(ch + 1, 0f);
        else Toast.makeText(this, "End of the book", Toast.LENGTH_SHORT).show();
    }

    private void prevChapter(boolean toEnd) {
        if (ch > 0) openChapter(ch - 1, toEnd ? 1f : 0f);
        else Toast.makeText(this, "Start of the book", Toast.LENGTH_SHORT).show();
    }

    private void openChapter(int i, float frac) {
        ch = Math.max(0, Math.min(i, epub.spine.size() - 1));
        ready = false;
        startFrac = frac;
        token++;
        book.ch = ch;
        book.frac = frac;
        web.setVisibility(View.INVISIBLE);
        web.loadUrl("https://" + HOST + "/" + Uri.encode(epub.spine.get(ch), "/"));
        if (barsShown) updateInfo();
    }

    // ---------------- bridge ----------------

    private class Bridge {
        @JavascriptInterface
        public void onReady() {
            h.post(() -> {
                ready = true;
                web.setVisibility(View.VISIBLE);
                if (barsShown) updateInfo();
            });
        }

        @JavascriptInterface
        public void onPage(final int c, final int p) {
            h.post(() -> footer.setText((c + 1) + " / " + p));
        }

        @JavascriptInterface
        public void onScroll(final float f) {
            h.post(() -> {
                if (!ready || listening()) return;
                book.ch = ch;
                book.frac = Math.max(0f, Math.min(1f, f));
                book.last = System.currentTimeMillis();
                if (ch == epub.spine.size() - 1 && f > 0.98f) book.read = true;
                if (barsShown) updateInfo();
                h.removeCallbacks(saveRun);
                h.postDelayed(saveRun, 1000);
            });
        }
    }

    // ---------------- serving the book ----------------

    private class Client extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (!HOST.equals(u.getHost())) return reply(404, "text/plain", new byte[0]);
            String path = u.getPath() == null ? "" : u.getPath();
            if (path.startsWith("/")) path = path.substring(1);
            try {
                if (path.equals("__ak.js")) {
                    InputStream in = getAssets().open("ak.js");
                    return new WebResourceResponse("application/javascript", "UTF-8", in);
                }
                String lower = path.toLowerCase(Locale.ROOT);
                if (lower.endsWith(".xhtml") || lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".xml")) {
                    String t = epub.text(path);
                    if (t == null) return reply(404, "text/plain", new byte[0]);
                    boolean xml = !htmlMode && !(lower.endsWith(".html") || lower.endsWith(".htm"));
                    return reply(200, xml ? "application/xhtml+xml" : "text/html", inject(t).getBytes("UTF-8"));
                }
                byte[] data = epub.read(path);
                if (data == null) return reply(404, "text/plain", new byte[0]);
                return reply(200, mimeOf(lower), data);
            } catch (Exception e) {
                return reply(500, "text/plain", new byte[0]);
            }
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (HOST.equals(u.getHost())) {
                String path = u.getPath() == null ? "" : u.getPath();
                if (path.startsWith("/")) path = path.substring(1);
                int idx = epub.chapterOf(path);
                if (idx >= 0 && idx != ch) openChapter(idx, 0f);
            }
            return true;
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (url == null || !url.startsWith("https://" + HOST + "/")) return;
            if (inited == token) return;
            inited = token;
            final int my = token;
            String js = "(function(){if(typeof AK==='undefined')return 'no';AK.init("
                    + JSONObject.quote(Prefs.cfg(ReaderActivity.this)) + "," + startFrac + ");return 'ok';})()";
            web.evaluateJavascript(js, v -> {
                if (my != token) return;
                if (v != null && v.contains("no")) {
                    if (!htmlMode) {
                        htmlMode = true;
                        openChapter(ch, startFrac);
                    } else {
                        ready = true;
                        web.setVisibility(View.VISIBLE);
                    }
                }
            });
        }
    }

    private static WebResourceResponse reply(int code, String mime, byte[] data) {
        WebResourceResponse r = new WebResourceResponse(mime, "UTF-8", new ByteArrayInputStream(data));
        r.setStatusCodeAndReasonPhrase(code, code == 200 ? "OK" : "Error");
        return r;
    }

    private static String mimeOf(String p) {
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".jpg") || p.endsWith(".jpeg")) return "image/jpeg";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".gif")) return "image/gif";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".webp")) return "image/webp";
        if (p.endsWith(".ttf")) return "font/ttf";
        if (p.endsWith(".otf")) return "font/otf";
        if (p.endsWith(".woff")) return "font/woff";
        if (p.endsWith(".woff2")) return "font/woff2";
        return "application/octet-stream";
    }

    private static String inject(String t) {
        if (t.startsWith("\uFEFF")) t = t.substring(1);
        t = t.replaceFirst("(?s)^(\\s*<\\?xml[^>]*?)encoding\\s*=\\s*[\"'][^\"']*[\"']", "$1encoding=\"UTF-8\"");
        String add = "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no\"/>"
                + "<script src=\"https://" + HOST + "/__ak.js\"></script>";
        Matcher m = Pattern.compile("(?i)</head>").matcher(t);
        if (m.find()) return t.substring(0, m.start()) + add + t.substring(m.start());
        m = Pattern.compile("(?i)<head[^>]*>").matcher(t);
        if (m.find()) return t.substring(0, m.end()) + add + t.substring(m.end());
        m = Pattern.compile("(?i)<html[^>]*>").matcher(t);
        if (m.find()) return t.substring(0, m.end()) + "<head>" + add + "</head>" + t.substring(m.end());
        return add + t;
    }
}
