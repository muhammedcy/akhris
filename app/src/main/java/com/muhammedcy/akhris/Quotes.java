package com.muhammedcy.akhris;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/** Saved quotes: a list you can read, open, copy or delete. */
public class Quotes {

    public interface Go {
        void go(Lib.Book b, int ch, float frac);
    }

    public static void add(Context c, Lib.Book b, String text, int ch, float frac) {
        try {
            JSONObject o = new JSONObject();
            o.put("text", text);
            o.put("ch", ch);
            o.put("frac", frac);
            o.put("ts", System.currentTimeMillis());
            b.q.put(o);
            Lib.get(c).save();
            Toast.makeText(c, "Quote saved", Toast.LENGTH_SHORT).show();
        } catch (Exception ignored) {
        }
    }

    private static class Item {
        Lib.Book book;
        JSONObject o;
    }

    public static void show(final Activity a, final List<Lib.Book> books, final boolean showTitles, final Go go) {
        final List<Item> items = new ArrayList<>();
        for (Lib.Book b : books) {
            for (int i = 0; i < b.q.length(); i++) {
                JSONObject o = b.q.optJSONObject(i);
                if (o == null) continue;
                Item it = new Item();
                it.book = b;
                it.o = o;
                items.add(it);
            }
        }
        Collections.sort(items, (x, y) -> Long.compare(y.o.optLong("ts"), x.o.optLong("ts")));
        if (items.isEmpty()) {
            new AlertDialog.Builder(a).setTitle("Quotes")
                    .setMessage("No quotes yet.\n\nWhile reading, press and hold on the text, select it, then tap \"Quote\".")
                    .setPositiveButton("OK", null).show();
            return;
        }
        final float d = a.getResources().getDisplayMetrics().density;
        final DateFormat df = DateFormat.getDateInstance(DateFormat.MEDIUM);
        ListView lv = new ListView(a);
        lv.setDivider(new ColorDrawable(0x22000000));
        lv.setDividerHeight(1);
        lv.setAdapter(new BaseAdapter() {
            @Override
            public int getCount() {
                return items.size();
            }

            @Override
            public Object getItem(int i) {
                return items.get(i);
            }

            @Override
            public long getItemId(int i) {
                return i;
            }

            @Override
            public View getView(int i, View v, ViewGroup p) {
                Item it = items.get(i);
                LinearLayout l = new LinearLayout(a);
                l.setOrientation(LinearLayout.VERTICAL);
                l.setPadding((int) (20 * d), (int) (14 * d), (int) (20 * d), (int) (14 * d));
                TextView t = new TextView(a);
                t.setText("“" + it.o.optString("text") + "”");
                t.setTextSize(17);
                t.setTextColor(0xFF222222);
                t.setTypeface(Typeface.SERIF);
                t.setLineSpacing(0, 1.25f);
                l.addView(t);
                TextView s = new TextView(a);
                s.setText((showTitles ? it.book.title + "  ·  " : "") + df.format(new Date(it.o.optLong("ts"))));
                s.setTextSize(13);
                s.setTextColor(0xFF8B5E3C);
                s.setPadding(0, (int) (6 * d), 0, 0);
                l.addView(s);
                return l;
            }
        });
        final AlertDialog dlg = new AlertDialog.Builder(a)
                .setTitle("Quotes (" + items.size() + ")")
                .setView(lv)
                .setPositiveButton("Close", null)
                .create();
        lv.setOnItemClickListener((p, v, pos, id) -> {
            Item it = items.get(pos);
            dlg.dismiss();
            go.go(it.book, it.o.optInt("ch"), (float) it.o.optDouble("frac", 0));
        });
        lv.setOnItemLongClickListener((p, v, pos, id) -> {
            final Item it = items.get(pos);
            new AlertDialog.Builder(a).setItems(new String[]{"Copy", "Delete"}, (dd, which) -> {
                if (which == 0) {
                    ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("quote", it.o.optString("text")));
                    Toast.makeText(a, "Copied", Toast.LENGTH_SHORT).show();
                } else {
                    JSONArray out = new JSONArray();
                    for (int k = 0; k < it.book.q.length(); k++) {
                        JSONObject x = it.book.q.optJSONObject(k);
                        if (x != null && x != it.o) out.put(x);
                    }
                    it.book.q = out;
                    Lib.get(a).save();
                    dlg.dismiss();
                    show(a, books, showTitles, go);
                }
            }).show();
            return true;
        });
        dlg.show();
    }
}
