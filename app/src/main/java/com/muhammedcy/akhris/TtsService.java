package com.muhammedcy.akhris;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Reads the book aloud and keeps going with the screen off. */
public class TtsService extends Service {

    public static final String ACTION_START = "start", ACTION_STOP = "stop", ACTION_TOGGLE = "toggle";
    private static final String CHANNEL = "akhris_read";

    public static volatile boolean running = false, paused = false;
    public static volatile String bookId = null;
    public static volatile String curText = null;

    private final Handler h = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private boolean ttsOk = false;
    private Lib lib;
    private Lib.Book book;
    private EpubBook epub;
    private String text = "";
    private final List<int[]> sents = new ArrayList<>();
    private int ch, idx, spoken = 0;
    private float startFrac;
    private String find;
    private int startOffset = -1, session = 0;
    private String voiceSet = null;
    private PowerManager.WakeLock wake;

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public int onStartCommand(Intent in, int flags, int startId) {
        String a = in == null ? ACTION_START : in.getAction();
        if (ACTION_STOP.equals(a)) {
            stopAll();
            return START_NOT_STICKY;
        }
        if (ACTION_TOGGLE.equals(a)) {
            if (!running) {
                stopAll();
                return START_NOT_STICKY;
            }
            if (paused) {
                paused = false;
                speakNext();
            } else {
                paused = true;
                if (tts != null) tts.stop();
                savePos();
            }
            notifyNow();
            return START_NOT_STICKY;
        }
        lib = Lib.get(this);
        book = in == null ? null : lib.byId(in.getStringExtra("id"));
        if (book == null) {
            stopAll();
            return START_NOT_STICKY;
        }
        if (epub != null) epub.close();
        try {
            epub = EpubBook.open(lib.bookFile(book));
        } catch (Exception e) {
            stopAll();
            return START_NOT_STICKY;
        }
        bookId = book.id;
        running = true;
        paused = false;
        ch = in.getIntExtra("ch", 0);
        startFrac = in.getFloatExtra("frac", 0f);
        find = in.getStringExtra("find");
        session++;
        goForeground();
        if (wake == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "akhris:tts");
            wake.setReferenceCounted(false);
        }
        wake.acquire(6 * 60 * 60 * 1000L);
        loadChapter(ch, startFrac);
        if (find != null) placeAt(find);
        if (tts == null) {
            tts = new TextToSpeech(this, status -> h.post(() -> {
                ttsOk = status == TextToSpeech.SUCCESS;
                if (!ttsOk) {
                    Toast.makeText(this, "Text-to-speech is not available on this phone", Toast.LENGTH_LONG).show();
                    stopAll();
                    return;
                }
                setupTts();
                speakNext();
            }));
        } else if (ttsOk) {
            setupTts();
            tts.stop();
            speakNext();
        }
        return START_NOT_STICKY;
    }

    private String uid() {
        return "s" + session + "_" + ch + "_" + idx;
    }

    private void setupLang() {
        try {
            Locale loc = book.lang == null || book.lang.isEmpty() ? Locale.getDefault() : Locale.forLanguageTag(book.lang);
            int r = tts.setLanguage(loc);
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(Locale.getDefault());
        } catch (Exception ignored) {
        }
    }

    private void setupTts() {
        if (voiceSet == null) setupLang();
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String id) {
            }

            @Override
            public void onDone(final String id) {
                h.post(() -> {
                    if (!running || paused) return;
                    if (!uid().equals(id)) return;
                    idx++;
                    if (++spoken % 4 == 0) savePos();
                    speakNext();
                });
            }

            @Override
            public void onError(final String id) {
                h.post(() -> {
                    if (!running || paused || !uid().equals(id)) return;
                    idx++;
                    speakNext();
                });
            }
        });
    }

    private void loadChapter(int c, float frac) {
        ch = c;
        String raw = epub.text(epub.spine.get(ch));
        text = raw == null ? "" : EpubBook.plain(raw);
        sents.clear();
        int start = 0, n = text.length();
        for (int i = 0; i < n; i++) {
            char x = text.charAt(i);
            boolean end = (x == '.' || x == '!' || x == '?' || x == '…' || x == ';' || x == ':')
                    && (i + 1 >= n || text.charAt(i + 1) == ' ');
            boolean tooLong = i - start > 280 && x == ' ';
            if (end || tooLong || i == n - 1) {
                if (text.substring(start, i + 1).trim().length() > 0) sents.add(new int[]{start, i + 1});
                start = i + 1;
            }
        }
        idx = 0;
        int target = Math.round(frac * n);
        while (idx < sents.size() - 1 && sents.get(idx)[1] <= target) idx++;
        if (frac >= 0.999f) idx = Math.max(0, sents.size() - 1);
    }

    /** Start from the selected text: find it in the chapter, nearest to the current position. */
    private void placeAt(String sel) {
        String key = sel.replaceAll("\\s+", " ").trim();
        if (key.length() > 60) key = key.substring(0, 60);
        if (key.isEmpty() || text.isEmpty()) return;
        String lt = text.toLowerCase(Locale.ROOT), lk = key.toLowerCase(Locale.ROOT);
        int want = Math.round(startFrac * text.length()), best = -1;
        for (int i = lt.indexOf(lk); i >= 0; i = lt.indexOf(lk, i + 1)) {
            if (best < 0 || Math.abs(i - want) < Math.abs(best - want)) best = i;
        }
        if (best < 0) return;
        idx = 0;
        while (idx < sents.size() - 1 && sents.get(idx)[1] <= best) idx++;
        startOffset = best;
    }

    private void applyVoice() {
        tts.setSpeechRate(Prefs.ttsRate(this) / 100f);
        tts.setPitch(Prefs.ttsPitch(this) / 100f);
        String v = Prefs.ttsVoice(this);
        if (v.equals(voiceSet)) return;
        voiceSet = v;
        try {
            if (v.isEmpty()) {
                setupLang();
            } else if (tts.getVoices() != null) {
                for (android.speech.tts.Voice x : tts.getVoices()) {
                    if (x.getName().equals(v)) {
                        tts.setVoice(x);
                        break;
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void speakNext() {
        if (!running || paused || !ttsOk) return;
        while (idx >= sents.size()) {
            if (ch >= epub.spine.size() - 1) {
                book.read = true;
                savePos();
                stopAll();
                return;
            }
            loadChapter(ch + 1, 0f);
        }
        int[] s = sents.get(idx);
        int from = s[0];
        if (startOffset > s[0] && startOffset < s[1]) from = startOffset;
        startOffset = -1;
        applyVoice();
        String say = text.substring(from, s[1]);
        curText = say.length() > 60 ? say.substring(0, 60) : say;
        tts.speak(say, TextToSpeech.QUEUE_FLUSH, null, uid());
        book.ch = ch;
        book.frac = text.length() > 0 ? s[0] / (float) text.length() : 0f;
        book.last = System.currentTimeMillis();
    }

    private void savePos() {
        if (book == null) return;
        if (idx < sents.size() && text.length() > 0) {
            book.ch = ch;
            book.frac = sents.get(idx)[0] / (float) text.length();
        }
        book.last = System.currentTimeMillis();
        lib.save();
    }

    private Notification build() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel nc = new NotificationChannel(CHANNEL, "Reading aloud", NotificationManager.IMPORTANCE_DEFAULT);
            nc.setSound(null, null);
            nc.enableVibration(false);
            nm.createNotificationChannel(nc);
        }
        int fl = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, ReaderActivity.class).putExtra(ReaderActivity.EXTRA_ID, bookId), fl);
        PendingIntent toggle = PendingIntent.getService(this, 1, new Intent(this, TtsService.class).setAction(ACTION_TOGGLE), fl);
        PendingIntent stop = PendingIntent.getService(this, 2, new Intent(this, TtsService.class).setAction(ACTION_STOP), fl);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_volume)
                .setContentTitle(book == null ? "Akhris" : book.title)
                .setContentText(paused ? "Paused" : "Reading aloud")
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .addAction(new Notification.Action.Builder(null, paused ? "Play" : "Pause", toggle).build())
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .build();
    }

    private void goForeground() {
        Notification n = build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(1, n);
    }

    private void notifyNow() {
        if (running) getSystemService(NotificationManager.class).notify(1, build());
    }

    private void stopAll() {
        if (running) savePos();
        running = false;
        paused = false;
        if (tts != null) tts.stop();
        if (wake != null && wake.isHeld()) wake.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        running = false;
        if (tts != null) {
            tts.shutdown();
            tts = null;
        }
        if (wake != null && wake.isHeld()) wake.release();
        if (epub != null) epub.close();
    }
}
