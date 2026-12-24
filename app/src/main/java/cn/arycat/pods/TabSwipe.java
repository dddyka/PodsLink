// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.graphics.Rect;
import android.view.*;
import android.widget.*;

/** One shared ScrollView. Lock the axis before taking over a child's touch sequence. */
final class TabSwipe extends FrameLayout {
  private final Home host;
  private final int slop;
  private float x, y;
  private int start;
  private boolean pending, dragging, cancelled;

  TabSwipe(Home h) {
    super(h);
    host = h;
    slop = ViewConfiguration.get(h).getScaledTouchSlop();
  }

  private boolean control(View v, int x, int y, Rect r) {
    if (!v.isShown() || !v.getGlobalVisibleRect(r) || !r.contains(x, y)) return false;
    if (v instanceof Switch || v instanceof SeekBar || v instanceof HorizontalScrollView)
      return true;
    if (v instanceof ViewGroup group)
      for (int i = 0; i < group.getChildCount(); i++)
        if (control(group.getChildAt(i), x, y, r)) return true;
    return false;
  }

  private int destination(float dx) {
    int step = dx < 0 ? 1 : -1;
    if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) step = -step;
    int index = Home.tabIndex(start) + step;
    return index < 0 || index > 2 ? start : Home.TAB_ORDER[index];
  }

  @Override
  public boolean dispatchTouchEvent(MotionEvent e) {
    int action = e.getActionMasked();
    float dx = e.getX() - x, dy = e.getY() - y;
    if (action == MotionEvent.ACTION_DOWN) {
      start = host.page;
      x = e.getX();
      y = e.getY();
      dragging = cancelled = false;
      int edge = host.dp(24);
      WindowInsets wi = getRootWindowInsets();
      if (wi != null) {
        var gestures = wi.getInsets(WindowInsets.Type.systemGestures());
        edge = Math.max(edge, Math.max(gestures.left, gestures.right));
      }
      int[] pos = new int[2];
      getLocationInWindow(pos);
      pending =
          host.isMain(start)
              && x > edge
              && x < getWidth() - edge
              && !control(this, pos[0] + (int) x, pos[1] + (int) y, new Rect());
    } else if (pending || dragging) {
      if (start != host.page || e.getPointerCount() != 1 || action == MotionEvent.ACTION_CANCEL) {
        pending = false;
        cancelled = true;
      }
      if (pending
          && action == MotionEvent.ACTION_MOVE
          && Math.max(Math.abs(dx), Math.abs(dy)) > slop) {
        pending = false;
        if (Math.abs(dx) > 1.5f * Math.abs(dy)) {
          dragging = true;
          MotionEvent cancel = MotionEvent.obtain(e);
          cancel.setAction(MotionEvent.ACTION_CANCEL);
          super.dispatchTouchEvent(cancel);
          cancel.recycle();
          host.bottomTabs.beginDrag();
        }
      }
      if (dragging) {
        boolean ended = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
        if (cancelled) {
          if (start == host.page) host.bottomTabs.rebound();
          dragging = false;
          return true;
        }
        int next = destination(dx);
        float limit = Math.min(getWidth() * .19f, host.dp(80));
        if (ended) {
          dragging = false;
          long elapsed = e.getEventTime() - e.getDownTime();
          boolean flick =
              Math.abs(dx) >= host.dp(32) && Math.abs(dx) * 1000 > host.dp(550) * elapsed;
          if (next != start && Math.abs(dx) > Math.abs(dy) && (Math.abs(dx) >= limit || flick)) {
            host.showPage(next);
          } else host.bottomTabs.rebound();
        } else {
          // Ease into the stops instead of hitting a hard translation cap.
          float distance = dx / Math.max(1, 2 * limit);
          float progress = (float) Math.tanh(Math.abs(distance));
          float offset = host.dp(next == start ? 9 : 38) * (float) Math.tanh(distance * 1.22f);
          float step = Home.tabIndex(next) - Home.tabIndex(start);
          if (next == start)
            step = Math.copySign(.045f, getLayoutDirection() == LAYOUT_DIRECTION_RTL ? dx : -dx);
          host.bottomTabs.preview(step * progress, offset);
        }
        return true;
      }
    }
    return super.dispatchTouchEvent(e);
  }
}
