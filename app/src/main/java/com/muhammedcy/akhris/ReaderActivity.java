package com.muhammedcy.akhris;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.AdapterView;
import android.widget.CompoundButton;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ReaderActivity extends Activity implements ReaderWebView.Host {

    public static final String EXTRA_ID = "id";
    private static final String HOST = "epub.local";

    private Lib lib;
    private Lib.Book book;
    private EpubBook epub;

    private ReaderWebView web;
    private View root, topbar, bottombar, brightBar, bmRibbon;
    private TextView tvTitle, tvAuthor, tvSection, tvPage;
    private SeekBar seekPage, seekBright;
    private ImageView btnTts;

    private int ch, curPage = 0, pages = 1;
    private boolean ready = false, barsVisible = false, dragging = false, htmlMode = false;
    private int loadToken = 0, initedToken = -1;
    private String pendingStart = "{}";
    private float density;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable saveRun = () -> lib.save();

    private TextToSpeech tts;
    private boolean ttsOn = false, ttsReady = false;
    private String[] textCache;

    // ---------------- lifecycle ----------------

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
        textCache = new String[epub.spine.size()];
        setContentView(R.layout.activity_reader);
        root = findViewById(R.id.root);
        topbar = findViewById(R.id.topbar);
        bottombar = findViewById(R.id.bottombar);
        brightBar = findViewById(R.id.brightBar);
        bmRibbon = findViewById(R.id.bmRibbon);
        tvTitle = findViewById(R.id.tvTitle);
        tvAuthor = findViewById(R.id.tvAuthor);
        tvSection = findViewById(R.id.tvSection);
        tvPage = findViewById(R.id.tvPage);
        seekPage = findViewById(R.id.seekPage);
        seekBright = findViewById(R.id.seekBright);
        btnTts = findViewById(R.id.btnTts);

        tvTitle.setText(book.title);
        tvAuthor.setText(book.author);

        web = new ReaderWebView(this);
        ((FrameLayout) findViewById(R.id.webHolder)).addView(web,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setTextZoom(100);
        ws.setMinimumFontSize(1);
        ws.setMinimumLogicalFontSize(1);
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(false);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setHost(this);
        web.setWebViewClient(new Client());

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        btnTts.setOnClickListener(v -> toggleTts());
        findViewById(R.id.btnSearch).setOnClickListener(v -> searchDialog());
        findViewById(R.id.btnToc).setOnClickListener(v -> contentsDialog(0));
        findViewById(R.id.btnSettings).setOnClickListener(v -> settingsPanel());
        findViewById(R.id.btnMore).setOnClickListener(this::moreMenu);
        findViewById(R.id.btnHideBright).setOnClickListener(v -> brightBar.setVisibility(View.GONE));
        bmRibbon.setOnClickListener(v -> toggleBookmark());

        seekPage.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser) tvPage.setText((p + 1) + " of " + totalPages());
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                seekGlobal(s.getProgress() + 1);
            }
        });
        seekBright.setProgress(Math.round(currentBrightness() * 100));
        seekBright.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser) setBrightness(Math.max(0.02f, p / 100f), false);
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });

        applyWindowSettings();
        applyColors();

        ch = Math.max(0, Math.min(book.ch, epub.spine.size() - 1));
        openChapter(ch, "{\"frac\":" + book.frac + "}");
        book.last = System.currentTimeMillis();
        lib.save();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (book != null) applyWindowSettings();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (book != null) {
            stopTts();
            h.removeCallbacks(saveRun);
            lib.save();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (tts != null) {
            tts.shutdown();
            tts = null;
        }
        if (web != null) {
            web.destroy();
        }
        if (epub != null) epub.close();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && book != null) applyWindowSettings();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent e) {
        if (Prefs.getb(this, "volkeys", false)) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                next();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                prev();
                return true;
            }
        }
        return super.onKeyDown(keyCode, e);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent e) {
        if (Prefs.getb(this, "volkeys", false)
                && (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)) {
            return true;
        }
        return super.onKeyUp(keyCode, e);
    }

    // ---------------- window / colors ----------------

    @SuppressWarnings("deprecation")
    private void applyWindowSettings() {
        View dv = getWindow().getDecorView();
        if (Prefs.getb(this, "fullscreen", true)) {
            dv.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        } else {
            dv.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        }
        if (Prefs.getb(this, "keepon", true)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        int o = Prefs.geti(this, "orient", 0);
        setRequestedOrientation(o == 1 ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                : o == 2 ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        float br = Prefs.getf(this, "brightness", -1f);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = br < 0 ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE : br;
        getWindow().setAttributes(lp);
    }

    private void applyColors() {
        int mode = Prefs.mode(this);
        int bg = Color.parseColor(Prefs.COLORS[mode][0]);
        root.setBackgroundColor(bg);
        web.setBackgroundColor(bg);
        bmRibbon.setBackgroundColor(Color.TRANSPARENT);
        ((ImageView) bmRibbon).setImageTintList(ColorStateList.valueOf(Color.parseColor("#D9534F")));
    }

    private float currentBrightness() {
        float br = Prefs.getf(this, "brightness", -1f);
        if (br >= 0) return br;
        try {
            return Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS) / 255f;
        } catch (Exception e) {
            return 0.5f;
        }
    }

    private void setBrightness(float v, boolean updateSeek) {
        v = Math.max(0.02f, Math.min(1f, v));
        Prefs.putf(this, "brightness", v);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = v;
        getWindow().setAttributes(lp);
        if (updateSeek) seekBright.setProgress(Math.round(v * 100));
    }

    private void applyCfg() {
        applyColors();
        if (ready) web.evaluateJavascript("AK.apply(" + JSONObject.quote(Prefs.cfgJson(this, density, book.lang)) + ")", null);
    }

    // ---------------- web view client / bridge ----------------

    private class Bridge {
        @JavascriptInterface
        public void onLayout(final int p, final int c) {
            h.post(() -> layoutDone(p, c));
        }

        @JavascriptInterface
        public void onPage(final int c, final int p) {
            h.post(() -> pageChanged(c, p));
        }
    }

    private class Client extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (!HOST.equals(u.getHost())) return reply(404, "text/plain", new byte[0]);
            String path = Uri.decode(u.getPath());
            if (path.startsWith("/")) path = path.substring(1);
            try {
                if (path.equals("__ak.js")) {
                    InputStream in = getAssets().open("ak.js");
                    return new WebResourceResponse("application/javascript", "UTF-8", in);
                }
                String lower = path.toLowerCase(Locale.ROOT);
                if (isPage(lower)) {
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
                String path = Uri.decode(u.getPath());
                if (path.startsWith("/")) path = path.substring(1);
                int idx = epub.chapterOf(path);
                String frag = u.getFragment();
                if (idx >= 0) {
                    if (idx == ch && ready) {
                        if (frag != null && !frag.isEmpty()) web.evaluateJavascript("AK.gotoId(" + JSONObject.quote(frag) + ")", null);
                    } else {
                        openChapter(idx, frag != null && !frag.isEmpty() ? "{\"id\":" + JSONObject.quote(frag) + "}" : "{\"p\":0}");
                    }
                }
                return true;
            }
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, u);
                startActivity(i);
            } catch (Exception ignored) {
            }
            return true;
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (url == null || !url.startsWith("https://" + HOST + "/")) return;
            if (initedToken == loadToken) return;
            initedToken = loadToken;
            final int token = loadToken;
            String js = "(function(){if(typeof AK==='undefined')return 'no';AK.init("
                    + JSONObject.quote(Prefs.cfgJson(ReaderActivity.this, density, book.lang)) + ","
                    + JSONObject.quote(pendingStart) + ");return 'ok';})()";
            web.evaluateJavascript(js, v -> {
                if (v != null && v.contains("no") && !htmlMode && token == loadToken) {
                    htmlMode = true;
                    openChapter(ch, pendingStart);
                }
            });
        }
    }

    private static WebResourceResponse reply(int code, String mime, byte[] data) {
        WebResourceResponse r = new WebResourceResponse(mime, "UTF-8", new ByteArrayInputStream(data));
        r.setStatusCodeAndReasonPhrase(code, code == 200 ? "OK" : "Not found");
        return r;
    }

    private static boolean isPage(String p) {
        return p.endsWith(".xhtml") || p.endsWith(".html") || p.endsWith(".htm") || p.endsWith(".xml");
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
        if (p.endsWith(".js")) return "application/javascript";
        return "application/octet-stream";
    }

    private String inject(String t) {
        if (t.startsWith("\uFEFF")) t = t.substring(1);
        t = t.replaceFirst("(?s)^(\\s*<\\?xml[^>]*?)encoding\\s*=\\s*[\"'][^\"']*[\"']", "$1encoding=\"UTF-8\"");
        String add = "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,maximum-scale=1\"/>"
                + "<script src=\"https://" + HOST + "/__ak.js\"></script>";
        Matcher m = Pattern.compile("(?i)</head>").matcher(t);
        if (m.find()) return t.substring(0, m.start()) + add + t.substring(m.start());
        m = Pattern.compile("(?i)<head[^>]*>").matcher(t);
        if (m.find()) return t.substring(0, m.end()) + add + t.substring(m.end());
        m = Pattern.compile("(?i)<html[^>]*>").matcher(t);
        if (m.find()) return t.substring(0, m.end()) + "<head>" + add + "</head>" + t.substring(m.end());
        return add + t;
    }

    private String urlFor(String path) {
        return "https://" + HOST + "/" + Uri.encode(path, "/");
    }

    private void openChapter(int idx, String start) {
        idx = Math.max(0, Math.min(idx, epub.spine.size() - 1));
        ch = idx;
        ready = false;
        pendingStart = start;
        loadToken++;
        web.setVisibility(View.INVISIBLE);
        web.loadUrl(urlFor(epub.spine.get(idx)));
    }

    // ---------------- paging ----------------

    private void layoutDone(int p, int c) {
        pages = Math.max(1, p);
        curPage = c;
        if (!ready) {
            ready = true;
            web.setVisibility(View.VISIBLE);
        }
        if (ch < book.chars.length && book.chars[ch] >= 800) {
            float v = pages / (float) book.chars[ch];
            book.ppc = book.ppc <= 0 ? v : book.ppc * 0.8f + v * 0.2f;
        }
        updateUi();
        persist();
    }

    private void pageChanged(int c, int p) {
        if (!ready) return;
        curPage = c;
        pages = Math.max(1, p);
        updateUi();
        persist();
    }

    private void persist() {
        book.ch = ch;
        book.frac = pages > 0 ? curPage / (float) pages : 0f;
        book.last = System.currentTimeMillis();
        if (ch >= epub.spine.size() - 1 && curPage >= pages - 1) book.read = true;
        h.removeCallbacks(saveRun);
        h.postDelayed(saveRun, 800);
    }

    private void next() {
        if (!ready) return;
        if (curPage < pages - 1) {
            curPage++;
            web.evaluateJavascript("AK.go(" + curPage + ")", null);
            updateUi();
        } else if (ch < epub.spine.size() - 1) {
            openChapter(ch + 1, "{\"p\":0}");
        } else {
            Toast.makeText(this, "End of the book", Toast.LENGTH_SHORT).show();
        }
    }

    private void prev() {
        if (!ready) return;
        if (curPage > 0) {
            curPage--;
            web.evaluateJavascript("AK.go(" + curPage + ")", null);
            updateUi();
        } else if (ch > 0) {
            openChapter(ch - 1, "{\"last\":1}");
        }
    }

    private int chapterPages(int i) {
        if (i == ch && ready) return pages;
        int c = i < book.chars.length ? book.chars[i] : 0;
        float ppc = book.ppc > 0 ? book.ppc : 1f / 1500f;
        return Math.max(1, Math.round(c * ppc));
    }

    private int totalPages() {
        int t = 0;
        for (int i = 0; i < epub.spine.size(); i++) t += chapterPages(i);
        return t;
    }

    private int globalPage() {
        int g = 0;
        for (int i = 0; i < ch; i++) g += chapterPages(i);
        return g + curPage + 1;
    }

    private void seekGlobal(int g) {
        int acc = 0;
        int n = epub.spine.size();
        for (int i = 0; i < n; i++) {
            int cp = chapterPages(i);
            if (g <= acc + cp || i == n - 1) {
                int p = Math.max(0, Math.min(cp - 1, g - acc - 1));
                if (i == ch && ready) {
                    curPage = Math.min(p, pages - 1);
                    web.evaluateJavascript("AK.go(" + curPage + ")", null);
                    updateUi();
                } else {
                    openChapter(i, "{\"frac\":" + ((p + 0.01f) / cp) + "}");
                }
                return;
            }
            acc += cp;
        }
    }

    private void goTo(int chapter, float frac) {
        if (chapter == ch && ready) {
            web.evaluateJavascript("AK.goFrac(" + frac + ")", null);
        } else {
            openChapter(chapter, "{\"frac\":" + frac + "}");
        }
    }

    private void updateUi() {
        int total = totalPages();
        if (!dragging) {
            tvPage.setText(globalPage() + " of " + total);
            seekPage.setMax(Math.max(1, total - 1));
            seekPage.setProgress(Math.max(0, globalPage() - 1));
        }
        tvSection.setText("Section: " + epub.sectionFor(ch) + " - page " + (curPage + 1) + " /" + pages);
        bmRibbon.setVisibility(isBookmarked() ? View.VISIBLE : View.GONE);
    }

    // ---------------- bars / taps ----------------

    private void showBars() {
        barsVisible = true;
        topbar.setVisibility(View.VISIBLE);
        bottombar.setVisibility(View.VISIBLE);
        updateUi();
    }

    private void hideBars() {
        barsVisible = false;
        topbar.setVisibility(View.GONE);
        bottombar.setVisibility(View.GONE);
    }

    @Override
    public void onTap(float x, float y) {
        int w = web.getWidth();
        if (y < 70 * density && x < 80 * density && Prefs.getb(this, "daynight", true) && !barsVisible) {
            toggleDayNight();
            return;
        }
        if (y < 70 * density && x > w - 80 * density && Prefs.getb(this, "bmtouch", true) && !barsVisible) {
            toggleBookmark();
            return;
        }
        if (barsVisible) {
            hideBars();
            return;
        }
        if (x < w * 0.3f) prev();
        else if (x > w * 0.7f) next();
        else showBars();
    }

    @Override
    public void onFlip(int dir) {
        if (barsVisible) hideBars();
        if (dir > 0) next();
        else prev();
    }

    @Override
    public void onBrightness(float delta) {
        setBrightness(currentBrightness() + delta, true);
    }

    @Override
    public boolean brightnessSwipe() {
        return Prefs.getb(this, "brswipe", false);
    }

    private void toggleDayNight() {
        int m = Prefs.mode(this);
        if (Prefs.isNight(m)) {
            Prefs.puti(this, "lastNight", m);
            Prefs.puti(this, "mode", Prefs.geti(this, "lastDay", 3));
        } else {
            Prefs.puti(this, "lastDay", m);
            Prefs.puti(this, "mode", Prefs.geti(this, "lastNight", 1));
        }
        applyCfg();
    }

    // ---------------- selection actions ----------------

    private static String unq(String v) {
        if (v == null || v.equals("null")) return "";
        try {
            return new JSONArray("[" + v + "]").getString(0);
        } catch (Exception e) {
            return v;
        }
    }

    @Override
    public void onSelectionAction(final int id) {
        web.evaluateJavascript("AK.selection()", v -> {
            final String text = unq(v).trim();
            web.evaluateJavascript("AK.clearSel()", null);
            if (text.isEmpty()) return;
            switch (id) {
                case ReaderWebView.A_COPY: {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("text", text));
                    Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
                    break;
                }
                case ReaderWebView.A_QUOTE:
                    addQuote(text);
                    break;
                case ReaderWebView.A_TRANSLATE:
                    openUrl("https://translate.google.com/?sl=auto&tl=" + Prefs.gets(this, "trlang", "en")
                            + "&text=" + Uri.encode(text) + "&op=translate");
                    break;
                case ReaderWebView.A_DICT: {
                    if (Prefs.geti(this, "dict", 0) == 1) {
                        String word = text.split("\\s+")[0];
                        openUrl("https://en.wiktionary.org/wiki/" + Uri.encode(word));
                    } else {
                        openUrl("https://www.google.com/search?q=" + Uri.encode("define " + text));
                    }
                    break;
                }
                case ReaderWebView.A_SHARE: {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_TEXT, text);
                    startActivity(Intent.createChooser(i, "Share"));
                    break;
                }
                default:
                    break;
            }
        });
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, "No app to open this", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------- bookmarks & quotes ----------------

    private boolean inCurrentPage(JSONObject o) {
        if (o.optInt("ch", -1) != ch) return false;
        double f = o.optDouble("frac", 0);
        return f >= curPage / (double) pages - 1e-4 && f < (curPage + 1) / (double) pages - 1e-4;
    }

    private boolean isBookmarked() {
        if (!ready) return false;
        for (int i = 0; i < book.bm.length(); i++) {
            JSONObject o = book.bm.optJSONObject(i);
            if (o != null && inCurrentPage(o)) return true;
        }
        return false;
    }

    private void toggleBookmark() {
        if (!ready) return;
        JSONArray out = new JSONArray();
        boolean removed = false;
        for (int i = 0; i < book.bm.length(); i++) {
            JSONObject o = book.bm.optJSONObject(i);
            if (o == null) continue;
            if (inCurrentPage(o)) removed = true;
            else out.put(o);
        }
        if (!removed) {
            try {
                JSONObject o = new JSONObject();
                o.put("ch", ch);
                o.put("frac", curPage / (double) pages);
                o.put("label", epub.sectionFor(ch));
                o.put("page", globalPage());
                o.put("ts", System.currentTimeMillis());
                out.put(o);
            } catch (Exception ignored) {
            }
        }
        book.bm = out;
        lib.save();
        updateUi();
        Toast.makeText(this, removed ? "Bookmark removed" : "Bookmark added", Toast.LENGTH_SHORT).show();
    }

    private void addQuote(String text) {
        try {
            JSONObject o = new JSONObject();
            o.put("ch", ch);
            o.put("frac", curPage / (double) pages);
            o.put("text", text);
            o.put("label", epub.sectionFor(ch));
            o.put("page", globalPage());
            o.put("ts", System.currentTimeMillis());
            book.q.put(o);
            lib.save();
            Toast.makeText(this, "Quote saved", Toast.LENGTH_SHORT).show();
        } catch (Exception ignored) {
        }
    }

    // ---------------- menus ----------------

    private void moreMenu(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, isBookmarked() ? "Remove bookmark" : "Add bookmark");
        m.getMenu().add(0, 2, 1, Prefs.isNight(Prefs.mode(this)) ? "Day mode" : "Night mode");
        String[] on = {"Auto", "Portrait", "Landscape"};
        m.getMenu().add(0, 3, 2, "Screen rotation: " + on[Prefs.geti(this, "orient", 0)]);
        m.getMenu().add(0, 4, 3, book.read ? "Mark as not read" : "Mark as have read");
        m.getMenu().add(0, 5, 4, "Book info");
        m.setOnMenuItemClickListener(it -> {
            switch (it.getItemId()) {
                case 1:
                    toggleBookmark();
                    break;
                case 2:
                    toggleDayNight();
                    break;
                case 3:
                    Prefs.puti(this, "orient", (Prefs.geti(this, "orient", 0) + 1) % 3);
                    applyWindowSettings();
                    break;
                case 4:
                    book.read = !book.read;
                    lib.save();
                    break;
                case 5:
                    bookInfo();
                    break;
                default:
                    break;
            }
            return true;
        });
        m.show();
    }

    private void bookInfo() {
        String msg = book.title + "\n" + book.author + "\n\nSize: " + (book.size / 1024) + " kB\nPages (estimate): " + totalPages()
                + "\nProgress: " + Math.round(book.progress() * 100) + "%\nBookmarks: " + book.bm.length() + "   Quotes: " + book.q.length();
        new AlertDialog.Builder(this).setTitle("Book info").setMessage(msg).setPositiveButton("OK", null).show();
    }

    private int dp(int v) {
        return (int) (v * density);
    }

    // ---------------- reading settings panel ----------------

    private TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setAllCaps(true);
        t.setTextSize(13);
        t.setTextColor(0xFF9FB0B6);
        return t;
    }

    private LinearLayout box() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundResource(R.drawable.item_bg);
        l.setPadding(dp(14), dp(8), dp(14), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, 0);
        l.setLayoutParams(lp);
        return l;
    }

    private void addSpinner(LinearLayout parent, String name, String[] items, int sel, final java.util.function.IntConsumer on) {
        LinearLayout b = box();
        b.addView(label(name));
        Spinner sp = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        sp.setSelection(sel);
        final int[] cur = {sel};
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos != cur[0]) {
                    cur[0] = pos;
                    on.accept(pos);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });
        b.addView(sp);
        parent.addView(b);
    }

    private void addStepper(LinearLayout parent, String name, final String key, final int def, final int min, final int max,
                            final int step, final String suffix) {
        LinearLayout b = box();
        b.addView(label(name));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final TextView val = new TextView(this);
        val.setTextColor(Color.WHITE);
        val.setTextSize(20);
        val.setGravity(Gravity.CENTER);
        val.setText(Prefs.geti(this, key, def) + suffix);
        Button minus = new Button(this);
        minus.setText("−");
        Button plus = new Button(this);
        plus.setText("+");
        View.OnClickListener l = v -> {
            int c = Prefs.geti(this, key, def) + (v == plus ? step : -step);
            c = Math.max(min, Math.min(max, c));
            Prefs.puti(this, key, c);
            val.setText(c + suffix);
            applyCfg();
        };
        minus.setOnClickListener(l);
        plus.setOnClickListener(l);
        row.addView(minus, new LinearLayout.LayoutParams(dp(64), dp(44)));
        row.addView(val, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(plus, new LinearLayout.LayoutParams(dp(64), dp(44)));
        b.addView(row);
        parent.addView(b);
    }

    private void addSwitch(LinearLayout parent, String name, final String key, boolean def, final Runnable after) {
        LinearLayout b = box();
        Switch sw = new Switch(this);
        sw.setText(name);
        sw.setTextColor(Color.WHITE);
        sw.setTextSize(16);
        sw.setChecked(Prefs.getb(this, key, def));
        sw.setOnCheckedChangeListener((CompoundButton v, boolean on) -> {
            Prefs.putb(this, key, on);
            if (after != null) after.run();
        });
        b.addView(sw);
        parent.addView(b);
    }

    private void settingsPanel() {
        final Dialog d = new Dialog(this, R.style.PopupDialog);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundResource(R.drawable.panel_bg);
        col.setPadding(dp(10), dp(10), dp(10), dp(10));

        TextView head = new TextView(this);
        head.setText("READING SETTINGS");
        head.setGravity(Gravity.CENTER);
        head.setTextColor(0xFF39AEE0);
        head.setTextSize(16);
        head.setPadding(0, dp(4), 0, dp(6));
        col.addView(head);

        addSpinner(col, "Page flipping", Prefs.FLIPS, Prefs.geti(this, "flip", 0), p -> {
            Prefs.puti(this, "flip", p);
            applyCfg();
        });
        addSpinner(col, "Color mode", Prefs.MODES, Prefs.mode(this), p -> {
            Prefs.puti(this, "mode", p);
            applyCfg();
        });
        addSpinner(col, "Font face", Prefs.FONTS, Prefs.geti(this, "font", 0), p -> {
            Prefs.puti(this, "font", p);
            applyCfg();
        });
        addStepper(col, "Font size", "size", 20, 10, 64, 1, "");

        LinearLayout wb = box();
        wb.addView(label("Font thickness"));
        SeekBar sk = new SeekBar(this);
        sk.setMax(100);
        sk.setProgress(Prefs.geti(this, "weight", 25));
        sk.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                Prefs.puti(ReaderActivity.this, "weight", s.getProgress());
                applyCfg();
            }
        });
        wb.addView(sk);
        col.addView(wb);

        addStepper(col, "Line spacing", "lh", 120, 90, 220, 5, "%");
        addSpinner(col, "Text align", Prefs.ALIGNS, Prefs.geti(this, "align", 3), p -> {
            Prefs.puti(this, "align", p);
            applyCfg();
        });
        addSwitch(col, "Two pages in landscape orientation", "two", false, this::applyCfg);
        addSwitch(col, "Page margins", "margins", true, this::applyCfg);

        Button gen = new Button(this);
        gen.setText("GENERAL SETTINGS");
        gen.setOnClickListener(v -> {
            d.dismiss();
            startActivity(new Intent(this, SettingsActivity.class));
        });
        col.addView(gen);

        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        d.setContentView(sv);
        if (d.getWindow() != null) {
            d.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.92f), ViewGroup.LayoutParams.WRAP_CONTENT);
            d.getWindow().setGravity(Gravity.TOP | Gravity.END);
            WindowManager.LayoutParams lp = d.getWindow().getAttributes();
            lp.y = dp(70);
            lp.dimAmount = 0f;
            d.getWindow().setAttributes(lp);
            d.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        d.show();
    }

    // ---------------- contents / bookmarks / quotes ----------------

    private static class Row {
        String main = "", sub = "", right = "";
        int level;
        boolean current;
        Runnable go, longGo;
    }

    private int tocPageOf(int chapter) {
        int g = 0;
        for (int i = 0; i < chapter; i++) g += chapterPages(i);
        return g + 1;
    }

    private List<Row> contentRows(final Dialog d) {
        List<Row> rows = new ArrayList<>();
        int curIdx = -1;
        for (int i = 0; i < epub.toc.size(); i++) if (epub.toc.get(i).chapter <= ch) curIdx = i;
        for (int i = 0; i < epub.toc.size(); i++) {
            final EpubBook.Toc t = epub.toc.get(i);
            Row r = new Row();
            r.main = t.title;
            r.level = t.level;
            r.right = String.valueOf(tocPageOf(t.chapter));
            r.current = i == curIdx;
            r.go = () -> {
                d.dismiss();
                if (t.chapter == ch && ready) {
                    if (!t.frag.isEmpty()) web.evaluateJavascript("AK.gotoId(" + JSONObject.quote(t.frag) + ")", null);
                    else web.evaluateJavascript("AK.go(0)", null);
                } else {
                    openChapter(t.chapter, t.frag.isEmpty() ? "{\"p\":0}" : "{\"id\":" + JSONObject.quote(t.frag) + "}");
                }
                hideBars();
            };
            rows.add(r);
        }
        return rows;
    }

    private List<Row> savedRows(final Dialog d, final JSONArray arr, final boolean quotes, final Runnable refresh) {
        List<Row> rows = new ArrayList<>();
        DateFormat df = DateFormat.getDateInstance(DateFormat.MEDIUM);
        for (int i = arr.length() - 1; i >= 0; i--) {
            final JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Row r = new Row();
            r.main = quotes ? o.optString("text") : o.optString("label");
            r.sub = (quotes ? o.optString("label") + " · " : "") + "page " + o.optInt("page") + " · " + df.format(new Date(o.optLong("ts")));
            final int chapter = o.optInt("ch");
            final float frac = (float) o.optDouble("frac", 0);
            r.go = () -> {
                d.dismiss();
                goTo(chapter, frac);
                hideBars();
            };
            r.longGo = () -> {
                String[] opts = quotes ? new String[]{"Copy", "Delete"} : new String[]{"Delete"};
                new AlertDialog.Builder(this).setItems(opts, (dd, which) -> {
                    if (quotes && which == 0) {
                        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(ClipData.newPlainText("quote", o.optString("text")));
                        return;
                    }
                    JSONArray out = new JSONArray();
                    for (int k = 0; k < arr.length(); k++) {
                        JSONObject x = arr.optJSONObject(k);
                        if (x != null && x != o) out.put(x);
                    }
                    if (quotes) book.q = out;
                    else book.bm = out;
                    lib.save();
                    updateUi();
                    refresh.run();
                }).show();
            };
            rows.add(r);
        }
        return rows;
    }

    private class RowAdapter extends BaseAdapter {
        List<Row> rows = new ArrayList<>();

        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int i) {
            return rows.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int i, View v, ViewGroup parent) {
            Row r = rows.get(i);
            LinearLayout item = new LinearLayout(ReaderActivity.this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setBackgroundResource(R.drawable.item_bg);
            if (r.current) item.setBackground(new ColorDrawable(0xFF666666));
            item.setPadding(dp(14 + r.level * 14), dp(12), dp(14), dp(12));
            AbsListViewLP.apply(item, dp(3));
            LinearLayout left = new LinearLayout(ReaderActivity.this);
            left.setOrientation(LinearLayout.VERTICAL);
            TextView m = new TextView(ReaderActivity.this);
            m.setText(r.main);
            m.setTextColor(Color.WHITE);
            m.setTextSize(18);
            m.setMaxLines(r.sub.isEmpty() ? 3 : 5);
            m.setEllipsize(android.text.TextUtils.TruncateAt.END);
            left.addView(m);
            if (!r.sub.isEmpty()) {
                TextView s = new TextView(ReaderActivity.this);
                s.setText(r.sub);
                s.setTextColor(0xFF9FB0B6);
                s.setTextSize(13);
                left.addView(s);
            }
            item.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (!r.right.isEmpty()) {
                TextView rt = new TextView(ReaderActivity.this);
                rt.setText(r.right);
                rt.setTextColor(Color.WHITE);
                rt.setTextSize(17);
                rt.setPadding(dp(10), 0, 0, 0);
                item.addView(rt);
            }
            return item;
        }
    }

    /** Helper: list-item margins. */
    private static class AbsListViewLP {
        static void apply(View v, int margin) {
            v.setLayoutParams(new android.widget.AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private void contentsDialog(final int startTab) {
        final Dialog d = new Dialog(this, R.style.FullDialog);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF121212);

        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(0xFF005B73);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setOnClickListener(v -> d.dismiss());
        bar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(52)));
        TextView ttl = new TextView(this);
        ttl.setText(book.title);
        ttl.setTextColor(Color.WHITE);
        ttl.setTextSize(18);
        ttl.setSingleLine(true);
        ttl.setPadding(dp(10), 0, 0, 0);
        bar.addView(ttl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        final LinearLayout tabs = new LinearLayout(this);
        tabs.setBackgroundColor(0xFF005B73);
        final String[] names = {"CONTENTS", "BOOKMARKS", "QUOTES"};
        final TextView[] tv = new TextView[3];
        for (int i = 0; i < 3; i++) {
            tv[i] = new TextView(this);
            tv[i].setText(names[i]);
            tv[i].setGravity(Gravity.CENTER);
            tv[i].setTextSize(15);
            tv[i].setPadding(0, dp(12), 0, dp(12));
            tabs.addView(tv[i], new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(tabs);

        final ListView lv = new ListView(this);
        lv.setDivider(new ColorDrawable(Color.TRANSPARENT));
        lv.setDividerHeight(dp(4));
        lv.setPadding(dp(8), dp(8), dp(8), dp(8));
        lv.setClipToPadding(false);
        final RowAdapter ad = new RowAdapter();
        lv.setAdapter(ad);
        root.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        lv.setOnItemClickListener((p, v, pos, id) -> {
            Row r = ad.rows.get(pos);
            if (r.go != null) r.go.run();
        });
        lv.setOnItemLongClickListener((p, v, pos, id) -> {
            Row r = ad.rows.get(pos);
            if (r.longGo != null) {
                r.longGo.run();
                return true;
            }
            return false;
        });

        final int[] tab = {startTab};
        final Runnable[] select = new Runnable[1];
        select[0] = () -> {
            for (int i = 0; i < 3; i++) {
                tv[i].setTextColor(i == tab[0] ? Color.WHITE : 0xFF8FC4D6);
                tv[i].setBackgroundColor(i == tab[0] ? 0xFF00708C : 0xFF005B73);
            }
            if (tab[0] == 0) ad.rows = contentRows(d);
            else if (tab[0] == 1) ad.rows = savedRows(d, book.bm, false, select[0]);
            else ad.rows = savedRows(d, book.q, true, select[0]);
            ad.notifyDataSetChanged();
            if (tab[0] == 0) {
                for (int i = 0; i < ad.rows.size(); i++) {
                    if (ad.rows.get(i).current) {
                        lv.setSelection(Math.max(0, i - 2));
                        break;
                    }
                }
            }
        };
        for (int i = 0; i < 3; i++) {
            final int k = i;
            tv[i].setOnClickListener(v -> {
                tab[0] = k;
                select[0].run();
            });
        }
        select[0].run();
        d.setContentView(root);
        d.show();
    }

    // ---------------- search ----------------

    private String chapterText(int i) {
        if (textCache[i] == null) {
            String t = epub.text(epub.spine.get(i));
            textCache[i] = t == null ? "" : EpubBook.plain(t);
        }
        return textCache[i];
    }

    private void searchDialog() {
        final Dialog d = new Dialog(this, R.style.FullDialog);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF121212);

        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(0xFF005B73);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setOnClickListener(v -> d.dismiss());
        bar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(52)));
        final EditText et = new EditText(this);
        et.setHint("Search in the book");
        et.setHintTextColor(0x99FFFFFF);
        et.setTextColor(Color.WHITE);
        et.setSingleLine(true);
        et.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        bar.addView(et, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        final TextView status = new TextView(this);
        status.setTextColor(0xFF9FB0B6);
        status.setPadding(dp(16), dp(8), dp(16), dp(8));
        root.addView(status);

        final ListView lv = new ListView(this);
        lv.setDivider(new ColorDrawable(Color.TRANSPARENT));
        lv.setDividerHeight(dp(4));
        lv.setPadding(dp(8), 0, dp(8), dp(8));
        final RowAdapter ad = new RowAdapter();
        lv.setAdapter(ad);
        root.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        lv.setOnItemClickListener((p, v, pos, id) -> {
            Row r = ad.rows.get(pos);
            if (r.go != null) r.go.run();
        });

        final int[] gen = {0};
        et.setOnEditorActionListener((v, actionId, ev) -> {
            final String term = et.getText().toString().trim();
            if (term.length() < 2) return true;
            final int my = ++gen[0];
            status.setText("Searching…");
            ad.rows = new ArrayList<>();
            ad.notifyDataSetChanged();
            new Thread(() -> {
                final List<Row> res = new ArrayList<>();
                String low = term.toLowerCase(Locale.ROOT);
                for (int i = 0; i < epub.spine.size() && res.size() < 300 && gen[0] == my; i++) {
                    String t = chapterText(i);
                    String tl = t.toLowerCase(Locale.ROOT);
                    int k = tl.indexOf(low), n = 0;
                    while (k >= 0 && res.size() < 300) {
                        Row r = new Row();
                        int a = Math.max(0, k - 40), b = Math.min(t.length(), k + low.length() + 60);
                        r.main = (a > 0 ? "…" : "") + t.substring(a, b) + (b < t.length() ? "…" : "");
                        r.sub = epub.sectionFor(i);
                        final int chapter = i, nth = n;
                        r.go = () -> {
                            d.dismiss();
                            openChapter(chapter, "{\"find\":" + JSONObject.quote(term) + ",\"n\":" + nth + "}");
                            hideBars();
                        };
                        res.add(r);
                        n++;
                        k = tl.indexOf(low, k + low.length());
                    }
                }
                runOnUiThread(() -> {
                    if (gen[0] != my) return;
                    ad.rows = res;
                    ad.notifyDataSetChanged();
                    status.setText(res.isEmpty() ? "Nothing found" : res.size() + (res.size() >= 300 ? "+" : "") + " results");
                });
            }).start();
            return true;
        });
        d.setContentView(root);
        d.show();
        et.requestFocus();
        if (d.getWindow() != null) d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    // ---------------- text to speech ----------------

    private void toggleTts() {
        if (ttsOn) {
            stopTts();
            return;
        }
        if (tts == null) {
            tts = new TextToSpeech(this, status -> {
                ttsReady = status == TextToSpeech.SUCCESS;
                if (!ttsReady) {
                    Toast.makeText(this, "Text-to-speech is not available", Toast.LENGTH_LONG).show();
                    return;
                }
                try {
                    Locale loc = book.lang.isEmpty() ? Locale.getDefault() : Locale.forLanguageTag(book.lang);
                    int r = tts.setLanguage(loc);
                    if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(Locale.getDefault());
                } catch (Exception ignored) {
                }
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String id) {
                    }

                    @Override
                    public void onDone(String id) {
                        if ("last".equals(id)) runOnUiThread(ReaderActivity.this::ttsPageDone);
                    }

                    @Override
                    public void onError(String id) {
                        runOnUiThread(ReaderActivity.this::stopTts);
                    }
                });
                startTts();
            });
        } else if (ttsReady) {
            startTts();
        }
    }

    private void startTts() {
        ttsOn = true;
        btnTts.setImageTintList(ColorStateList.valueOf(0xFFF5B800));
        tts.setSpeechRate(Prefs.geti(this, "ttsrate", 100) / 100f);
        hideBars();
        speakPage();
    }

    private void stopTts() {
        ttsOn = false;
        if (btnTts != null) btnTts.setImageTintList(null);
        if (tts != null && ttsReady) tts.stop();
    }

    private void speakPage() {
        if (!ttsOn) return;
        if (!ready) {
            h.postDelayed(this::speakPage, 300);
            return;
        }
        web.evaluateJavascript("AK.pageText()", v -> {
            if (!ttsOn) return;
            String t = unq(v).trim();
            if (t.isEmpty()) {
                ttsPageDone();
                return;
            }
            List<String> parts = new ArrayList<>();
            while (t.length() > 3500) {
                int cut = t.lastIndexOf(". ", 3500);
                if (cut < 500) cut = t.lastIndexOf(' ', 3500);
                if (cut < 1) cut = 3500;
                parts.add(t.substring(0, cut + 1));
                t = t.substring(cut + 1);
            }
            parts.add(t);
            for (int i = 0; i < parts.size(); i++) {
                String id = i == parts.size() - 1 ? "last" : "part" + i;
                tts.speak(parts.get(i), i == 0 ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, null, id);
            }
        });
    }

    private void ttsPageDone() {
        if (!ttsOn) return;
        if (ch >= epub.spine.size() - 1 && curPage >= pages - 1) {
            stopTts();
            return;
        }
        next();
        h.postDelayed(this::speakPage, 700);
    }
}
