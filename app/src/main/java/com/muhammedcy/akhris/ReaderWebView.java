package com.muhammedcy.akhris;

import android.content.Context;
import android.view.ActionMode;
import android.view.GestureDetector;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.WebView;

/** WebView that pages by taps/swipes and shows its own text-selection menu. */
public class ReaderWebView extends WebView {

    public interface Host {
        void onTap(float x, float y);
        void onFlip(int dir);
        void onBrightness(float delta);
        void onSelectionAction(int id);
        boolean brightnessSwipe();
    }

    public static final int A_COPY = 1, A_QUOTE = 2, A_TRANSLATE = 3, A_DICT = 4, A_SHARE = 5;

    private Host host;
    private boolean selecting;
    private final GestureDetector detector;
    private float downX, downY, lastY;
    private boolean brightDrag;

    public ReaderWebView(Context c) {
        super(c);
        detector = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                HitTestResult r = getHitTestResult();
                if (r != null && (r.getType() == HitTestResult.SRC_ANCHOR_TYPE
                        || r.getType() == HitTestResult.SRC_IMAGE_ANCHOR_TYPE)) {
                    return false;
                }
                if (host != null) host.onTap(e.getX(), e.getY());
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || host == null) return false;
                float dp = getResources().getDisplayMetrics().density;
                if (Math.abs(vx) > 700 && Math.abs(vx) > Math.abs(vy) * 1.5f && Math.abs(e2.getX() - e1.getX()) > 60 * dp) {
                    host.onFlip(vx < 0 ? 1 : -1);
                    return true;
                }
                return false;
            }
        });
        detector.setIsLongpressEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setVerticalScrollBarEnabled(false);
        setHorizontalScrollBarEnabled(false);
    }

    public void setHost(Host h) {
        host = h;
    }

    public boolean isSelecting() {
        return selecting;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!selecting) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    lastY = downY;
                    brightDrag = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (host != null && host.brightnessSwipe() && downX < getWidth() * 0.18f) {
                        float dy = e.getY() - downY, dx = e.getX() - downX;
                        if (brightDrag || (Math.abs(dy) > 24 && Math.abs(dy) > Math.abs(dx) * 1.5f)) {
                            brightDrag = true;
                            host.onBrightness((lastY - e.getY()) / getHeight());
                            lastY = e.getY();
                            return true;
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (brightDrag) {
                        brightDrag = false;
                        return true;
                    }
                    break;
                default:
                    break;
            }
            detector.onTouchEvent(e);
        }
        return super.onTouchEvent(e);
    }

    @Override
    public ActionMode startActionMode(ActionMode.Callback callback, int type) {
        selecting = true;
        return super.startActionMode(new Wrap(callback), type);
    }

    @Override
    public ActionMode startActionMode(ActionMode.Callback callback) {
        selecting = true;
        return super.startActionMode(new Wrap(callback));
    }

    private class Wrap extends ActionMode.Callback2 {
        private final ActionMode.Callback orig;

        Wrap(ActionMode.Callback o) {
            orig = o;
        }

        private void fill(Menu menu) {
            menu.clear();
            menu.add(0, A_COPY, 0, "Copy").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            menu.add(0, A_QUOTE, 1, "Quote").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            menu.add(0, A_TRANSLATE, 2, "Translate").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            menu.add(0, A_DICT, 3, "Dictionary").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            menu.add(0, A_SHARE, 4, "Share").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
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
        public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
            if (host != null) host.onSelectionAction(item.getItemId());
            mode.finish();
            return true;
        }

        @Override
        public void onDestroyActionMode(ActionMode mode) {
            selecting = false;
            orig.onDestroyActionMode(mode);
        }

        @Override
        public void onGetContentRect(ActionMode mode, View view, android.graphics.Rect outRect) {
            if (orig instanceof ActionMode.Callback2) {
                ((ActionMode.Callback2) orig).onGetContentRect(mode, view, outRect);
            } else {
                super.onGetContentRect(mode, view, outRect);
            }
        }
    }
}
