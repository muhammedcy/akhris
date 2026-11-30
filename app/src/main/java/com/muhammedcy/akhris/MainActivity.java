package com.muhammedcy.akhris;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {

    private static final int REQ_ADD = 11, REQ_SCAN = 12;
    private static final String[] SECTIONS = {"Reading Now", "Books & documents", "Favorites", "To Read", "Have Read", "Authors", "Trash"};
    private static final int[] SECTION_ICONS = {R.drawable.ic_sync, R.drawable.ic_book, R.drawable.ic_star_border,
            R.drawable.ic_clock, R.drawable.ic_done_all, R.drawable.ic_person, R.drawable.ic_delete};

    private Lib lib;
    private ListView list;
    private TextView titleView, emptyText, status;
    private EditText searchField;
    private Button emptyBtn;
    private ImageView btnMenu, btnSearch;
    private View scrim, panel;
    private int section = 0, sort = 0;
    private String authorFilter = null;
    private boolean searching = false, drawerOpen = false;
    private final List<Lib.Book> shown = new ArrayList<>();
    private BookAdapter adapter;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> covers = new LruCache<>(40);
    private float density;

    private int dp(int v) {
        return (int) (v * density);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        density = getResources().getDisplayMetrics().density;
        lib = Lib.get(this);
        buildUi();
        refresh();
        if (b == null) {
            Intent in = getIntent();
            if (!handleIntent(in) && Prefs.getb(this, "readstart", false) && Intent.ACTION_MAIN.equals(in.getAction())) {
                Lib.Book last = null;
                for (Lib.Book x : lib.books) {
                    if (!x.trash && !x.read && x.last > 0 && (last == null || x.last > last.last)) last = x;
                }
                if (last != null) openBook(last);
            }
        }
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
    }

    private boolean handleIntent(Intent in) {
        if (in == null) return false;
        if ("scan".equals(in.getStringExtra("action"))) {
            in.removeExtra("action");
            scanFolder();
            return true;
        }
        if (Intent.ACTION_VIEW.equals(in.getAction()) && in.getData() != null) {
            final Uri u = in.getData();
            in.setAction(Intent.ACTION_MAIN);
            importUris(java.util.Collections.singletonList(u), true);
            return true;
        }
        return false;
    }

    // ---------------- UI ----------------

    private ImageView iconButton(int res) {
        ImageView v = new ImageView(this);
        v.setImageResource(res);
        v.setPadding(dp(12), dp(12), dp(12), dp(12));
        return v;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.bg));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(getColor(R.color.bar));
        bar.setGravity(Gravity.CENTER_VERTICAL);
        btnMenu = iconButton(R.drawable.ic_menu);
        btnMenu.setOnClickListener(v -> {
            if (searching) closeSearch();
            else openDrawer();
        });
        bar.addView(btnMenu, new LinearLayout.LayoutParams(dp(52), dp(56)));

        FrameLayout mid = new FrameLayout(this);
        titleView = new TextView(this);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(22);
        titleView.setSingleLine(true);
        titleView.setGravity(Gravity.CENTER_VERTICAL);
        mid.addView(titleView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        searchField = new EditText(this);
        searchField.setTextColor(Color.WHITE);
        searchField.setHint("Search books");
        searchField.setHintTextColor(0x99FFFFFF);
        searchField.setSingleLine(true);
        searchField.setVisibility(View.GONE);
        searchField.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(Editable e) {
                refresh();
            }
        });
        mid.addView(searchField, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        bar.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        btnSearch = iconButton(R.drawable.ic_search);
        btnSearch.setOnClickListener(v -> openSearch());
        bar.addView(btnSearch, new LinearLayout.LayoutParams(dp(48), dp(56)));
        ImageView more = iconButton(R.drawable.ic_more);
        more.setOnClickListener(this::overflow);
        bar.addView(more, new LinearLayout.LayoutParams(dp(48), dp(56)));
        content.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setBackgroundColor(0xFF1B5E70);
        status.setPadding(dp(14), dp(6), dp(14), dp(6));
        status.setVisibility(View.GONE);
        content.addView(status);

        FrameLayout body = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(new ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(0);
        list.setPadding(0, dp(4), 0, dp(8));
        list.setClipToPadding(false);
        adapter = new BookAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> openBook(shown.get(pos)));
        body.addView(list, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        emptyText = new TextView(this);
        emptyText.setTextColor(getColor(R.color.muted));
        emptyText.setTextSize(17);
        emptyText.setGravity(Gravity.CENTER);
        emptyText.setPadding(dp(30), 0, dp(30), dp(16));
        empty.addView(emptyText);
        emptyBtn = new Button(this);
        emptyBtn.setText("Add books");
        emptyBtn.setOnClickListener(v -> addBooks());
        empty.addView(emptyBtn);
        empty.setVisibility(View.GONE);
        empty.setTag("empty");
        body.addView(empty, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // drawer
        scrim = new View(this);
        scrim.setBackgroundColor(0x99000000);
        scrim.setVisibility(View.GONE);
        scrim.setOnClickListener(v -> closeDrawer());
        root.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackgroundColor(0xFF0A1A20);
        TextView head = new TextView(this);
        head.setText("Akhris");
        head.setTextColor(Color.WHITE);
        head.setTextSize(22);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(20), dp(36), dp(20), dp(18));
        p.addView(head);
        for (int i = 0; i < SECTIONS.length; i++) {
            final int k = i;
            p.addView(drawerItem(SECTION_ICONS[i], SECTIONS[i], v -> {
                closeDrawer();
                chooseSection(k);
            }));
        }
        View line = new View(this);
        line.setBackgroundColor(0xFF22343B);
        p.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2));
        p.addView(drawerItem(R.drawable.ic_settings, "Settings", v -> {
            closeDrawer();
            startActivity(new Intent(this, SettingsActivity.class));
        }));
        panel = p;
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(dp(290), ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(p, plp);
        p.setTranslationX(-dp(300));
        p.setVisibility(View.GONE);

        setContentView(root);
    }

    private View drawerItem(int icon, String text, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        iv.setImageTintList(ColorStateList.valueOf(0xFFB0BEC5));
        row.addView(iv, new LinearLayout.LayoutParams(dp(26), dp(26)));
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(18);
        t.setPadding(dp(22), 0, 0, 0);
        row.addView(t);
        row.setOnClickListener(l);
        row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
        return row;
    }

    private void openDrawer() {
        drawerOpen = true;
        scrim.setVisibility(View.VISIBLE);
        panel.setVisibility(View.VISIBLE);
        panel.animate().translationX(0).setDuration(180).start();
    }

    private void closeDrawer() {
        drawerOpen = false;
        scrim.setVisibility(View.GONE);
        panel.animate().translationX(-dp(300)).setDuration(160).withEndAction(() -> panel.setVisibility(View.GONE)).start();
    }

    @Override
    public void onBackPressed() {
        if (drawerOpen) closeDrawer();
        else if (searching) closeSearch();
        else if (section != 0 || authorFilter != null) {
            authorFilter = null;
            section = 0;
            refresh();
        } else super.onBackPressed();
    }

    private void openSearch() {
        searching = true;
        titleView.setVisibility(View.GONE);
        searchField.setVisibility(View.VISIBLE);
        searchField.requestFocus();
        btnMenu.setImageResource(R.drawable.ic_back);
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.showSoftInput(searchField, 0);
    }

    private void closeSearch() {
        searching = false;
        searchField.setText("");
        searchField.setVisibility(View.GONE);
        titleView.setVisibility(View.VISIBLE);
        btnMenu.setImageResource(R.drawable.ic_menu);
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(searchField.getWindowToken(), 0);
        refresh();
    }

    private void chooseSection(int k) {
        authorFilter = null;
        if (k == 5) {
            authorsDialog();
            return;
        }
        section = k;
        refresh();
    }

    private void authorsDialog() {
        Map<String, Integer> m = new LinkedHashMap<>();
        List<Lib.Book> all = new ArrayList<>(lib.books);
        Collections.sort(all, (a, b) -> a.author.compareToIgnoreCase(b.author));
        for (Lib.Book b : all) {
            if (b.trash) continue;
            String a = b.author.isEmpty() ? "Unknown" : b.author;
            Integer c = m.get(a);
            m.put(a, c == null ? 1 : c + 1);
        }
        if (m.isEmpty()) {
            Toast.makeText(this, "No books yet", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<String> names = new ArrayList<>(m.keySet());
        String[] items = new String[names.size()];
        for (int i = 0; i < items.length; i++) items[i] = names.get(i) + "  (" + m.get(names.get(i)) + ")";
        new AlertDialog.Builder(this).setTitle("Authors").setItems(items, (d, which) -> {
            authorFilter = names.get(which);
            section = 1;
            refresh();
        }).setNegativeButton("Close", null).show();
    }

    private void overflow(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, "Add books");
        m.getMenu().add(0, 2, 1, "Scan a folder");
        String[] s = {"Sort: last opened", "Sort: title", "Sort: author", "Sort: date added"};
        m.getMenu().add(0, 3, 2, s[sort]);
        m.getMenu().add(0, 4, 3, "Settings");
        m.setOnMenuItemClickListener(it -> {
            switch (it.getItemId()) {
                case 1:
                    addBooks();
                    break;
                case 2:
                    scanFolder();
                    break;
                case 3:
                    sort = (sort + 1) % 4;
                    refresh();
                    Toast.makeText(this, s[sort], Toast.LENGTH_SHORT).show();
                    break;
                case 4:
                    startActivity(new Intent(this, SettingsActivity.class));
                    break;
                default:
                    break;
            }
            return true;
        });
        m.show();
    }

    // ---------------- list ----------------

    private void refresh() {
        shown.clear();
        String q = searching ? searchField.getText().toString().trim().toLowerCase(Locale.ROOT) : "";
        for (Lib.Book b : lib.books) {
            boolean ok;
            switch (section) {
                case 0:
                    ok = !b.trash && !b.read && b.last > 0;
                    break;
                case 2:
                    ok = !b.trash && b.fav;
                    break;
                case 3:
                    ok = !b.trash && b.toRead;
                    break;
                case 4:
                    ok = !b.trash && b.read;
                    break;
                case 6:
                    ok = b.trash;
                    break;
                default:
                    ok = !b.trash;
                    break;
            }
            if (ok && authorFilter != null) {
                String a = b.author.isEmpty() ? "Unknown" : b.author;
                ok = a.equals(authorFilter);
            }
            if (ok && !q.isEmpty()) {
                ok = b.title.toLowerCase(Locale.ROOT).contains(q) || b.author.toLowerCase(Locale.ROOT).contains(q);
            }
            if (ok) shown.add(b);
        }
        Comparator<Lib.Book> cmp;
        int srt = section == 0 ? 0 : sort;
        if (srt == 1) cmp = (a, b) -> a.title.compareToIgnoreCase(b.title);
        else if (srt == 2) cmp = (a, b) -> a.author.compareToIgnoreCase(b.author);
        else if (srt == 3) cmp = (a, b) -> Long.compare(b.added, a.added);
        else cmp = (a, b) -> Long.compare(Math.max(b.last, b.added), Math.max(a.last, a.added));
        Collections.sort(shown, cmp);
        titleView.setText(authorFilter != null ? authorFilter : SECTIONS[section]);
        adapter.notifyDataSetChanged();

        View empty = ((ViewGroup) list.getParent()).findViewWithTag("empty");
        boolean none = shown.isEmpty();
        empty.setVisibility(none ? View.VISIBLE : View.GONE);
        list.setVisibility(none ? View.GONE : View.VISIBLE);
        if (none) {
            boolean noBooks = lib.books.isEmpty();
            emptyText.setText(noBooks ? "Your library is empty.\nAdd EPUB books from your phone."
                    : section == 0 ? "Nothing here yet.\nOpen a book from \"Books & documents\"." : "No books here.");
            emptyBtn.setVisibility(noBooks ? View.VISIBLE : View.GONE);
        }
    }

    private static String sizeText(long s) {
        if (s >= 1024 * 1024) return String.format(Locale.US, "%.1f MB", s / 1048576.0);
        return (s / 1024) + " kB";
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

    private class BookAdapter extends BaseAdapter {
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
            if (v == null) v = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_book, parent, false);
            final Lib.Book b = shown.get(pos);
            ImageView cv = v.findViewById(R.id.cover);
            Bitmap bmp = cover(b);
            if (bmp != null) cv.setImageBitmap(bmp);
            else cv.setImageDrawable(null);
            ((TextView) v.findViewById(R.id.title)).setText(b.title);
            ((TextView) v.findViewById(R.id.author)).setText(b.author);
            ((TextView) v.findViewById(R.id.info)).setText("EPUB, " + sizeText(b.size)
                    + (b.progress() > 0 ? "  ·  " + Math.round(b.progress() * 100) + "%" : ""));
            ((ProgressBar) v.findViewById(R.id.progress)).setProgress(Math.round(b.progress() * 1000));

            ImageView fav = v.findViewById(R.id.btnFav);
            fav.setImageResource(b.fav ? R.drawable.ic_star : R.drawable.ic_star_border);
            fav.setImageTintList(ColorStateList.valueOf(b.fav ? 0xFFF5B800 : 0xFF9FB0B6));
            fav.setOnClickListener(x -> {
                b.fav = !b.fav;
                lib.save();
                refresh();
            });
            ImageView tr = v.findViewById(R.id.btnToRead);
            tr.setImageTintList(ColorStateList.valueOf(b.toRead ? 0xFF39AEE0 : 0xFF9FB0B6));
            tr.setOnClickListener(x -> {
                b.toRead = !b.toRead;
                lib.save();
                refresh();
            });
            ImageView rd = v.findViewById(R.id.btnRead);
            rd.setImageTintList(ColorStateList.valueOf(b.read ? 0xFF66BB6A : 0xFF9FB0B6));
            rd.setOnClickListener(x -> {
                b.read = !b.read;
                lib.save();
                refresh();
            });
            ImageView mr = v.findViewById(R.id.btnMore);
            mr.setImageTintList(ColorStateList.valueOf(0xFF9FB0B6));
            mr.setOnClickListener(x -> bookMenu(x, b));
            return v;
        }
    }

    private void bookMenu(View anchor, final Lib.Book b) {
        PopupMenu m = new PopupMenu(this, anchor);
        if (b.trash) {
            m.getMenu().add(0, 1, 0, "Restore");
            m.getMenu().add(0, 2, 1, "Delete forever");
        } else {
            m.getMenu().add(0, 3, 0, "Open");
            m.getMenu().add(0, 4, 1, "Move to trash");
            m.getMenu().add(0, 5, 2, "Reset progress");
        }
        m.setOnMenuItemClickListener(it -> {
            switch (it.getItemId()) {
                case 1:
                    b.trash = false;
                    lib.save();
                    refresh();
                    break;
                case 2:
                    new AlertDialog.Builder(this).setTitle("Delete \"" + b.title + "\" forever?")
                            .setPositiveButton("Delete", (d, w) -> {
                                lib.deleteForever(b);
                                refresh();
                            }).setNegativeButton("Cancel", null).show();
                    break;
                case 3:
                    openBook(b);
                    break;
                case 4:
                    b.trash = true;
                    lib.save();
                    refresh();
                    break;
                case 5:
                    b.ch = 0;
                    b.frac = 0;
                    b.read = false;
                    lib.save();
                    refresh();
                    break;
                default:
                    break;
            }
            return true;
        });
        m.show();
    }

    private void openBook(Lib.Book b) {
        startActivity(new Intent(this, ReaderActivity.class).putExtra(ReaderActivity.EXTRA_ID, b.id));
    }

    // ---------------- importing ----------------

    private void addBooks() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/epub+zip", "application/octet-stream"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, REQ_ADD);
    }

    private void scanFolder() {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_SCAN);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == REQ_ADD) {
            List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            importUris(uris, false);
        } else if (req == REQ_SCAN && data.getData() != null) {
            final Uri tree = data.getData();
            status.setVisibility(View.VISIBLE);
            status.setText("Scanning folder…");
            new Thread(() -> {
                final List<Uri> found = new ArrayList<>();
                try {
                    String rootId = DocumentsContract.getTreeDocumentId(tree);
                    walk(tree, rootId, found, 0);
                } catch (Exception ignored) {
                }
                ui.post(() -> {
                    if (found.isEmpty()) {
                        status.setVisibility(View.GONE);
                        Toast.makeText(this, "No EPUB files found", Toast.LENGTH_LONG).show();
                    } else {
                        importUris(found, false);
                    }
                });
            }).start();
        }
    }

    private void walk(Uri tree, String docId, List<Uri> out, int depth) {
        if (depth > 8) return;
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        ContentResolver cr = getContentResolver();
        List<String> dirs = new ArrayList<>();
        try (Cursor c = cr.query(children, new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                String id = c.getString(0), name = c.getString(1), mime = c.getString(2);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) dirs.add(id);
                else if (name != null && name.toLowerCase(Locale.ROOT).endsWith(".epub")) {
                    out.add(DocumentsContract.buildDocumentUriUsingTree(tree, id));
                }
            }
        }
        for (String d : dirs) walk(tree, d, out, depth + 1);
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
        status.setText("Adding books…");
        new Thread(() -> {
            int ok = 0, fail = 0;
            Lib.Book first = null;
            for (int i = 0; i < uris.size(); i++) {
                final int idx = i;
                ui.post(() -> status.setText("Adding books… " + (idx + 1) + " / " + uris.size()));
                try {
                    Lib.Book b = lib.importUri(uris.get(i), nameOf(uris.get(i)));
                    if (first == null) first = b;
                    ok++;
                } catch (Exception e) {
                    fail++;
                }
                ui.post(this::refresh);
            }
            final int fok = ok, ffail = fail;
            final Lib.Book ff = first;
            ui.post(() -> {
                status.setVisibility(View.GONE);
                refresh();
                Toast.makeText(this, fok + " added" + (ffail > 0 ? ", " + ffail + " failed" : ""), Toast.LENGTH_LONG).show();
                if (openFirst && ff != null) openBook(ff);
            });
        }).start();
    }
}
