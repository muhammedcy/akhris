package com.muhammedcy.akhris;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Library: list of books. Tap to read, long-press to delete, "+" to add. */
public class MainActivity extends Activity {

    private static final int REQ_ADD = 11;

    private Lib lib;
    private ListView list;
    private TextView empty, status, playerText, playerPause;
    private LinearLayout player;
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            updatePlayer();
            ui.postDelayed(this, 1000);
        }
    };

    private void updatePlayer() {
        Lib.Book bk = TtsService.running ? lib.byId(TtsService.bookId) : null;
        player.setVisibility(bk != null ? View.VISIBLE : View.GONE);
        if (bk != null) {
            playerText.setText((TtsService.paused ? "Paused: " : "🔊 ") + bk.title);
            playerPause.setText(TtsService.paused ? "▶" : "⏸");
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(poll);
    }
    private final List<Lib.Book> shown = new ArrayList<>();
    private Adapter adapter;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> covers = new LruCache<>(40);
    private float density;

    private int dp(int v) {
        return Math.round(v * density);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        density = getResources().getDisplayMetrics().density;
        lib = Lib.get(this);
        buildUi();
        refresh();
        if (b == null) handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        ui.removeCallbacks(poll);
        ui.post(poll);
    }

    private void handleIntent(Intent in) {
        if (in != null && Intent.ACTION_VIEW.equals(in.getAction()) && in.getData() != null) {
            Uri u = in.getData();
            in.setAction(Intent.ACTION_MAIN);
            importUris(Collections.singletonList(u), true);
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(20), 0, dp(8), 0);
        TextView title = new TextView(this);
        title.setText("My books");
        title.setTextColor(getColor(R.color.text));
        title.setTextSize(26);
        title.setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD));
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView add = new TextView(this);
        add.setText("+  Add");
        add.setTextColor(Color.WHITE);
        add.setTextSize(16);
        add.setGravity(Gravity.CENTER);
        add.setPadding(dp(18), dp(8), dp(18), dp(8));
        GradientDrawable ab = new GradientDrawable();
        ab.setColor(getColor(R.color.accent));
        ab.setCornerRadius(dp(22));
        add.setBackground(ab);
        add.setOnClickListener(v -> addBooks());
        TextView qb = new TextView(this);
        qb.setText("❝ Quotes");
        qb.setTextColor(getColor(R.color.accent));
        qb.setTextSize(16);
        qb.setPadding(dp(12), dp(8), dp(12), dp(8));
        qb.setOnClickListener(v -> Quotes.show(this, new ArrayList<>(shown), true, (bk, c, f) -> {
            bk.ch = c;
            bk.frac = f;
            lib.save();
            openBook(bk);
        }));
        bar.addView(qb);
        bar.addView(add);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(72)));

        player = new LinearLayout(this);
        player.setGravity(Gravity.CENTER_VERTICAL);
        player.setPadding(dp(18), dp(4), dp(8), dp(4));
        GradientDrawable pb = new GradientDrawable();
        pb.setColor(0xFF262626);
        pb.setCornerRadius(dp(14));
        player.setBackground(pb);
        playerText = new TextView(this);
        playerText.setTextColor(Color.WHITE);
        playerText.setTextSize(15);
        playerText.setSingleLine(true);
        playerText.setEllipsize(TextUtils.TruncateAt.END);
        player.addView(playerText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        playerPause = new TextView(this);
        playerPause.setTextColor(Color.WHITE);
        playerPause.setTextSize(20);
        playerPause.setGravity(Gravity.CENTER);
        playerPause.setOnClickListener(v -> {
            startService(new Intent(this, TtsService.class).setAction(TtsService.ACTION_TOGGLE));
            TtsService.paused = !TtsService.paused;
            updatePlayer();
        });
        player.addView(playerPause, new LinearLayout.LayoutParams(dp(52), dp(48)));
        TextView ps = new TextView(this);
        ps.setText("■");
        ps.setTextColor(Color.WHITE);
        ps.setTextSize(20);
        ps.setGravity(Gravity.CENTER);
        ps.setOnClickListener(v -> {
            startService(new Intent(this, TtsService.class).setAction(TtsService.ACTION_STOP));
            TtsService.running = false;
            updatePlayer();
        });
        player.addView(ps, new LinearLayout.LayoutParams(dp(52), dp(48)));
        player.setOnClickListener(v -> {
            Lib.Book bk = lib.byId(TtsService.bookId);
            if (bk != null) openBook(bk);
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.setMargins(dp(14), 0, dp(14), dp(8));
        player.setVisibility(View.GONE);
        root.addView(player, plp);

        status = new TextView(this);
        status.setTextColor(getColor(R.color.muted));
        status.setPadding(dp(20), 0, dp(20), dp(6));
        status.setVisibility(View.GONE);
        root.addView(status);

        FrameLayout body = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(new ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(dp(10));
        list.setPadding(dp(14), dp(4), dp(14), dp(14));
        list.setClipToPadding(false);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> openBook(shown.get(pos)));
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            confirmDelete(shown.get(pos));
            return true;
        });
        body.addView(list, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        empty = new TextView(this);
        empty.setText("No books yet.\nTap \"+ Add\" to add EPUB books.");
        empty.setTextColor(getColor(R.color.muted));
        empty.setTextSize(17);
        empty.setGravity(Gravity.CENTER);
        body.addView(empty, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
    }

    private void refresh() {
        shown.clear();
        for (Lib.Book b : lib.books) if (!b.trash) shown.add(b);
        Collections.sort(shown, (a, b) -> Long.compare(Math.max(b.last, b.added), Math.max(a.last, a.added)));
        adapter.notifyDataSetChanged();
        empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private Bitmap cover(Lib.Book b) {
        Bitmap bmp = covers.get(b.id);
        if (bmp != null) return bmp;
        File f = lib.coverFile(b);
        if (!f.exists()) return null;
        bmp = BitmapFactory.decodeFile(f.getPath());
        if (bmp != null) covers.put(b.id, bmp);
        return bmp;
    }

    private static class Holder {
        ImageView cover;
        TextView title, author, pct;
        ProgressBar bar;
    }

    private class Adapter extends BaseAdapter {
        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public Object getItem(int i) {
            return shown.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int pos, View v, ViewGroup parent) {
            Holder hd;
            if (v == null) {
                hd = new Holder();
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(12), dp(14), dp(12));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(getColor(R.color.card));
                bg.setCornerRadius(dp(14));
                row.setBackground(bg);
                row.setElevation(dp(1));

                hd.cover = new ImageView(MainActivity.this);
                hd.cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
                hd.cover.setBackgroundColor(0xFFE8E1D6);
                row.addView(hd.cover, new LinearLayout.LayoutParams(dp(62), dp(90)));

                LinearLayout col = new LinearLayout(MainActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(dp(14), 0, 0, 0);
                hd.title = new TextView(MainActivity.this);
                hd.title.setTextColor(getColor(R.color.text));
                hd.title.setTextSize(17);
                hd.title.setMaxLines(2);
                hd.title.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(hd.title);
                hd.author = new TextView(MainActivity.this);
                hd.author.setTextColor(getColor(R.color.muted));
                hd.author.setTextSize(14);
                hd.author.setSingleLine(true);
                hd.author.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(hd.author);

                LinearLayout pr = new LinearLayout(MainActivity.this);
                pr.setGravity(Gravity.CENTER_VERTICAL);
                pr.setPadding(0, dp(10), 0, 0);
                hd.bar = new ProgressBar(MainActivity.this, null, android.R.attr.progressBarStyleHorizontal);
                hd.bar.setMax(1000);
                hd.bar.setProgressTintList(ColorStateList.valueOf(getColor(R.color.accent)));
                hd.bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xFFE8E1D6));
                pr.addView(hd.bar, new LinearLayout.LayoutParams(0, dp(6), 1f));
                hd.pct = new TextView(MainActivity.this);
                hd.pct.setTextColor(getColor(R.color.muted));
                hd.pct.setTextSize(13);
                hd.pct.setPadding(dp(10), 0, 0, 0);
                pr.addView(hd.pct);
                col.addView(pr);

                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.setTag(hd);
                v = row;
            } else {
                hd = (Holder) v.getTag();
            }
            Lib.Book b = shown.get(pos);
            Bitmap bmp = cover(b);
            if (bmp != null) hd.cover.setImageBitmap(bmp);
            else hd.cover.setImageDrawable(null);
            hd.title.setText(b.title);
            hd.author.setText(b.author);
            int p = Math.round(b.progress() * 100);
            hd.bar.setProgress(Math.round(b.progress() * 1000));
            hd.pct.setText(b.read ? "Done" : p + "%");
            return v;
        }
    }

    private void confirmDelete(final Lib.Book b) {
        new AlertDialog.Builder(this)
                .setTitle("Delete \"" + b.title + "\"?")
                .setPositiveButton("Delete", (d, w) -> {
                    lib.deleteForever(b);
                    covers.remove(b.id);
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openBook(Lib.Book b) {
        startActivity(new Intent(this, ReaderActivity.class).putExtra(ReaderActivity.EXTRA_ID, b.id));
    }

    private void addBooks() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/epub+zip", "application/octet-stream"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, REQ_ADD);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_ADD || res != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        importUris(uris, false);
    }

    private String nameOf(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {
        }
        String p = u.getLastPathSegment();
        return p == null ? "Book" : p;
    }

    private void importUris(final List<Uri> uris, final boolean openFirst) {
        if (uris.isEmpty()) return;
        status.setVisibility(View.VISIBLE);
        status.setText("Adding…");
        new Thread(() -> {
            int ok = 0, fail = 0;
            Lib.Book first = null;
            for (int i = 0; i < uris.size(); i++) {
                final int n = i + 1;
                ui.post(() -> status.setText(String.format(Locale.US, "Adding… %d / %d", n, uris.size())));
                try {
                    Lib.Book b = lib.importUri(uris.get(i), nameOf(uris.get(i)));
                    if (first == null) first = b;
                    ok++;
                } catch (Exception e) {
                    fail++;
                }
            }
            final int fok = ok, ffail = fail;
            final Lib.Book ff = first;
            ui.post(() -> {
                status.setVisibility(View.GONE);
                refresh();
                Toast.makeText(this, fok + " added" + (ffail > 0 ? ", " + ffail + " not EPUB" : ""), Toast.LENGTH_SHORT).show();
                if (openFirst && ff != null) openBook(ff);
            });
        }).start();
    }
}
