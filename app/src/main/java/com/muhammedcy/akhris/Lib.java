package com.muhammedcy.akhris;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The library: books, reading progress, bookmarks, quotes. Saved as JSON in app storage. */
public class Lib {

    public static class Book {
        public String id = "", file = "", title = "", author = "", lang = "";
        public long added, last, size;
        public int ch;
        public float frac, ppc;
        public boolean fav, toRead, read, trash;
        public int[] chars = new int[0];
        public JSONArray bm = new JSONArray();
        public JSONArray q = new JSONArray();

        public float progress() {
            long tot = 0;
            for (int c : chars) tot += c;
            if (tot <= 0) return 0f;
            long before = 0;
            for (int i = 0; i < ch && i < chars.length; i++) before += chars[i];
            float within = ch < chars.length ? frac * chars[ch] : 0f;
            return Math.min(1f, (before + within) / tot);
        }

        public boolean started() {
            return last > 0 && (ch > 0 || frac > 0f);
        }
    }

    private static Lib inst;

    public static synchronized Lib get(Context c) {
        if (inst == null) inst = new Lib(c.getApplicationContext());
        return inst;
    }

    private final Context ctx;
    public final List<Book> books = new ArrayList<>();
    private final File booksDir, coversDir, json;

    private Lib(Context c) {
        ctx = c;
        booksDir = new File(c.getFilesDir(), "books");
        coversDir = new File(c.getFilesDir(), "covers");
        booksDir.mkdirs();
        coversDir.mkdirs();
        json = new File(c.getFilesDir(), "library.json");
        load();
    }

    public File bookFile(Book b) {
        return new File(booksDir, b.file);
    }

    public File coverFile(Book b) {
        return new File(coversDir, b.id + ".jpg");
    }

    public Book byId(String id) {
        for (Book b : books) if (b.id.equals(id)) return b;
        return null;
    }

    private void load() {
        books.clear();
        try {
            if (!json.exists()) return;
            byte[] data = new byte[(int) json.length()];
            try (InputStream in = new java.io.FileInputStream(json)) {
                int off = 0;
                while (off < data.length) {
                    int r = in.read(data, off, data.length - off);
                    if (r < 0) break;
                    off += r;
                }
            }
            JSONArray arr = new JSONArray(new String(data, "UTF-8"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Book b = new Book();
                b.id = o.optString("id");
                b.file = o.optString("file");
                b.title = o.optString("title");
                b.author = o.optString("author");
                b.lang = o.optString("lang");
                b.added = o.optLong("added");
                b.last = o.optLong("last");
                b.size = o.optLong("size");
                b.ch = o.optInt("ch");
                b.frac = (float) o.optDouble("frac", 0);
                b.ppc = (float) o.optDouble("ppc", 0);
                b.fav = o.optBoolean("fav");
                b.toRead = o.optBoolean("toRead");
                b.read = o.optBoolean("read");
                b.trash = o.optBoolean("trash");
                JSONArray ca = o.optJSONArray("chars");
                if (ca != null) {
                    b.chars = new int[ca.length()];
                    for (int k = 0; k < ca.length(); k++) b.chars[k] = ca.optInt(k);
                }
                JSONArray bm = o.optJSONArray("bm");
                if (bm != null) b.bm = bm;
                JSONArray q = o.optJSONArray("q");
                if (q != null) b.q = q;
                if (new File(booksDir, b.file).exists()) books.add(b);
            }
        } catch (Exception ignored) {
        }
    }

    public synchronized void save() {
        try {
            JSONArray arr = new JSONArray();
            for (Book b : books) {
                JSONObject o = new JSONObject();
                o.put("id", b.id);
                o.put("file", b.file);
                o.put("title", b.title);
                o.put("author", b.author);
                o.put("lang", b.lang);
                o.put("added", b.added);
                o.put("last", b.last);
                o.put("size", b.size);
                o.put("ch", b.ch);
                o.put("frac", b.frac);
                o.put("ppc", b.ppc);
                o.put("fav", b.fav);
                o.put("toRead", b.toRead);
                o.put("read", b.read);
                o.put("trash", b.trash);
                JSONArray ca = new JSONArray();
                for (int c : b.chars) ca.put(c);
                o.put("chars", ca);
                o.put("bm", b.bm);
                o.put("q", b.q);
                arr.put(o);
            }
            File tmp = new File(json.getPath() + ".tmp");
            try (OutputStream out = new FileOutputStream(tmp)) {
                out.write(arr.toString().getBytes("UTF-8"));
            }
            if (!tmp.renameTo(json)) {
                json.delete();
                tmp.renameTo(json);
            }
        } catch (Exception ignored) {
        }
    }

    // ---------------- import ----------------

    public synchronized Book importUri(Uri uri, String fallbackName) throws Exception {
        File tmp = new File(booksDir, "tmp_" + System.nanoTime());
        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(tmp)) {
            if (in == null) throw new Exception("Cannot open file");
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        }
        return importFile(tmp, fallbackName);
    }

    private synchronized Book importFile(File tmp, String fallbackName) throws Exception {
        EpubBook e;
        try {
            e = EpubBook.open(tmp);
        } catch (Exception ex) {
            tmp.delete();
            throw ex;
        }
        try {
            String title = e.title.isEmpty() ? stripExt(fallbackName) : e.title;
            String author = e.author;
            long size = tmp.length();
            for (Book b : books) {
                if (b.size == size && b.title.equals(title) && b.author.equals(author)) {
                    tmp.delete();
                    if (b.trash) {
                        b.trash = false;
                        save();
                    }
                    return b;
                }
            }
            Book b = new Book();
            b.id = Long.toHexString(System.currentTimeMillis()) + Integer.toHexString((int) (System.nanoTime() & 0xffff));
            b.file = b.id + ".epub";
            b.title = title;
            b.author = author;
            b.lang = e.lang;
            b.size = size;
            b.added = System.currentTimeMillis();
            b.chars = new int[e.spine.size()];
            for (int i = 0; i < e.spine.size(); i++) {
                String t = e.text(e.spine.get(i));
                b.chars[i] = t == null ? 0 : EpubBook.plain(t).length();
            }
            byte[] cb = e.coverBytes();
            if (cb != null) saveCover(b, cb);
            e.close();
            if (!tmp.renameTo(new File(booksDir, b.file))) throw new Exception("Cannot store book");
            books.add(b);
            save();
            return b;
        } finally {
            e.close();
        }
    }

    private void saveCover(Book b, byte[] data) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int s = 1;
            while (o.outWidth / (s * 2) >= 360) s *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = s;
            Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (bmp == null) return;
            try (OutputStream out = new FileOutputStream(coverFile(b))) {
                bmp.compress(Bitmap.CompressFormat.JPEG, 85, out);
            }
            bmp.recycle();
        } catch (Exception ignored) {
        }
    }

    private static String stripExt(String n) {
        if (n == null) return "Book";
        int i = n.toLowerCase(Locale.ROOT).lastIndexOf(".epub");
        return i > 0 ? n.substring(0, i) : n;
    }

    public synchronized String exportState() throws Exception {
        JSONArray arr = new JSONArray();
        for (Book b : books) {
            JSONObject o = new JSONObject();
            o.put("title", b.title);
            o.put("author", b.author);
            o.put("ch", b.ch);
            o.put("frac", b.frac);
            o.put("fav", b.fav);
            o.put("toRead", b.toRead);
            o.put("read", b.read);
            o.put("trash", b.trash);
            o.put("bm", b.bm);
            o.put("q", b.q);
            arr.put(o);
        }
        return arr.toString();
    }

    /** Applies a backup to books already in the library (matched by title + author). */
    public synchronized int importState(String data) throws Exception {
        JSONArray arr = new JSONArray(data);
        int n = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            for (Book b : books) {
                if (b.title.equals(o.optString("title")) && b.author.equals(o.optString("author"))) {
                    b.ch = o.optInt("ch");
                    b.frac = (float) o.optDouble("frac", 0);
                    b.fav = o.optBoolean("fav");
                    b.toRead = o.optBoolean("toRead");
                    b.read = o.optBoolean("read");
                    b.trash = o.optBoolean("trash");
                    JSONArray bm = o.optJSONArray("bm");
                    if (bm != null) b.bm = bm;
                    JSONArray q = o.optJSONArray("q");
                    if (q != null) b.q = q;
                    b.last = Math.max(b.last, 1);
                    n++;
                    break;
                }
            }
        }
        save();
        return n;
    }

    public synchronized void deleteForever(Book b) {
        bookFile(b).delete();
        coverFile(b).delete();
        books.remove(b);
        save();
    }
}
