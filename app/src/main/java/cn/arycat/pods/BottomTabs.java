// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.view.animation.LinearInterpolator;
import android.widget.*;

/** Draw a single moving selection behind three stable, independently accessible buttons. */
final class BottomTabs extends LinearLayout {
  private final Home h;
  private final Paint pill = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final int radius, slop;
  private final ColorStateList[] tones = new ColorStateList[33];
  private ValueAnimator settle;
  private int selected;
  private float position, dragStart, dragX;
  private float lift;
  private final float maxStretch;
  private float downX, downY;
  private boolean armed, scrubbing;

  BottomTabs(Home home) {
    super(home);
    h = home;
    setWillNotDraw(false);
    setMotionEventSplittingEnabled(false);
    slop = ViewConfiguration.get(home).getScaledTouchSlop();
    maxStretch = h.dp(3);
    radius = h.dp(h.appearance.simple ? 17 : 23);
    pill.setColor(
        h.appearance.simple
            ? h.canvasColor
            : h.appearance.dark
                ? Palette.mix(h.surface, h.accent, .21f)
                : Palette.mix(h.accent, Color.WHITE, .81f));
    for (int i = 0; i < tones.length; i++)
      tones[i] = ColorStateList.valueOf(Palette.mix(h.DIM, h.actionColor, i / 32f));
  }

  void prepare(Button b) {
    b.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(Appearance.alpha(h.actionColor, 34)),
            null,
            h.rounded(Color.WHITE, h.appearance.simple ? 17 : 23)));
  }

  float position() {
    return position;
  }

  private void place(float value) {
    position = Math.max(-.05f, Math.min(h.tabs.length - 1 + .05f, value));
    for (int i = 0; i < h.tabs.length; i++) {
      Button tab = h.tabs[i];
      float weight = Math.max(0, 1 - Math.abs(position - i));
      tab.setTranslationY(-lift * weight);
      ColorStateList tone = tones[Math.round(weight * 32)];
      if (tab.getCompoundDrawableTintList() != tone) {
        tab.setCompoundDrawableTintList(tone);
        tab.setTextColor(tone);
      }
    }
    invalidate();
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    int i = Math.max(0, Math.min(getChildCount() - 2, (int) position));
    View a = getChildAt(i), b = getChildAt(Math.min(i + 1, getChildCount() - 1));
    if (a == null || b == null) return;
    float t = position - i;
    // Use layout bounds, including any rounding on narrow screens and reversed RTL order.
    float left = a.getLeft() + (b.getLeft() - a.getLeft()) * t;
    float right = a.getRight() + (b.getRight() - a.getRight()) * t;
    float stretch = maxStretch * Math.max(0, 4 * t * (1 - t));
    float edge = Math.min(maxStretch, Math.min(getPaddingLeft(), getPaddingRight()));
    left = Math.max(getPaddingLeft() - edge, left);
    right = Math.min(getWidth() - getPaddingRight() + edge, right);
    canvas.drawRoundRect(
        left - stretch,
        getPaddingTop() - lift * .55f,
        right + stretch,
        getHeight() - getPaddingBottom() - lift * .55f,
        radius,
        radius,
        pill);
  }

  private void stop() {
    if (settle != null) {
      settle.cancel();
      settle = null;
    }
  }

  void snap() {
    stop();
    animate().cancel();
    setTranslationY(0);
    setAlpha(1);
    lift = 0;
    armed = scrubbing = false;
    place(selected);
    Motion.resetPage(h.scroll);
  }

  void select(int page, boolean moving, boolean horizontal) {
    int index = Home.tabIndex(page);
    for (int i = 0; i < h.tabs.length; i++) {
      Button b = h.tabs[i];
      b.setSelected(i == index);
      b.setTypeface(Typeface.DEFAULT, i == index ? Typeface.BOLD : Typeface.NORMAL);
    }
    int direction = Integer.compare(index, selected);
    selected = index;
    armed = scrubbing = false;
    boolean main = h.isMain(h.page);
    boolean restoring = main && getVisibility() == GONE;
    setVisibility(main ? VISIBLE : GONE);
    if (!main || restoring || !moving || !h.resumed || !Motion.enabled(this)) {
      snap();
      if (moving && h.resumed && !horizontal) {
        Motion.enter(h.scroll, h.dp(main ? 5 : 9));
        if (restoring) Motion.arrive(this, h.dp(12));
      }
      return;
    }
    Motion.resetPage(h.scroll);
    float distance = Math.min(1, Math.abs(index - position));
    float dx = logical(direction) * h.dp(36) * (.35f + .65f * distance);
    animateToSelection(dx, .91f, 310);
  }

  private float logical(float x) {
    return getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -x : x;
  }

  void beginDrag() {
    stop();
    lift = 0;
    dragStart = position;
    dragX = h.scroll.getTranslationX();
    Motion.resetPage(h.scroll);
  }

  void preview(float delta, float offset) {
    // Re-grabbing a running transition starts from the last frame, not from its endpoint.
    float remaining = Math.max(0, 1 - Math.abs(delta) * 2);
    place(selected + delta + (dragStart - selected) * remaining);
    if (ValueAnimator.areAnimatorsEnabled()) h.scroll.setTranslationX(offset + dragX * remaining);
  }

  void rebound() {
    animateToSelection(h.scroll.getTranslationX(), 1, 260);
  }

  private void animateToSelection(float dx, float alpha, int duration) {
    stop();
    float start = position;
    int end = selected;
    float initialLift = lift;
    if (!Motion.enabled(this) || (start == end && dx == 0)) {
      snap();
      return;
    }
    h.scroll.setTranslationX(dx);
    h.scroll.setAlpha(alpha);
    // Damped spring with zero initial speed. Limit travel past the destination to
    // a few dp, even when tapping straight from the first tab to the last.
    float distance = end - start;
    float bounce = Math.min(1, Math.abs(distance) * 1.8f + Math.abs(dx) / h.dp(42));
    settle = ValueAnimator.ofFloat(0, 1);
    settle.setDuration(duration);
    settle.setInterpolator(new LinearInterpolator());
    settle.addUpdateListener(
        a -> {
          float t = a.getAnimatedFraction();
          float p =
              t >= 1
                  ? 1
                  : (float) (1 - Math.exp(-7.2 * t) * (Math.cos(8 * t) + .9 * Math.sin(8 * t)));
          float travel = distance * p;
          if (p > 1)
            travel =
                distance + Math.copySign(Math.min(.042f, Math.abs(travel - distance)), distance);
          float hop = Math.max(0, Math.min(1, (t - .105f) / .64f));
          lift =
              initialLift * (1 - t)
                  + maxStretch * bounce * (float) Math.pow(Math.sin(Math.PI * hop), 2);
          if (t >= 1) lift = 0;
          place(t >= 1 ? end : start + travel);
          // Content settles smoothly without bouncing the text along with the pill.
          float slide = Math.min(1, t * 1.43f);
          float remaining = (1 - slide) * (1 - slide) * (1 - slide);
          h.scroll.setTranslationX(dx * remaining);
          h.scroll.setAlpha(1 - (1 - alpha) * remaining);
        });
    settle.start();
  }

  // Drag the selected pill directly. An ordinary tap remains a native Button click.
  @Override
  public boolean onInterceptTouchEvent(MotionEvent e) {
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_DOWN) {
      downX = e.getX();
      downY = e.getY();
      Button b = h.tabs[selected];
      scrubbing = false;
      armed =
          h.isMain(h.page)
              && downX >= b.getLeft()
              && downX < b.getRight()
              && downX > h.dp(24)
              && downX < getWidth() - h.dp(24);
    } else if (action != MotionEvent.ACTION_MOVE || e.getPointerCount() != 1) armed = false;
    else if (armed) {
      float dx = Math.abs(e.getX() - downX), dy = Math.abs(e.getY() - downY);
      if (Math.max(dx, dy) > slop) {
        armed = false;
        if (dx > 1.5f * dy) {
          scrubbing = true;
          beginDrag();
          scrub(e.getX());
          return true;
        }
      }
    }
    return false;
  }

  private float scrub(float x) {
    float delta = logical(x - downX) / Math.max(1, h.tabs[selected].getWidth());
    float bounded = Math.max(-selected, Math.min(h.tabs.length - 1 - selected, delta));
    float edge = .045f * (float) Math.tanh((delta - bounded) * 6);
    float damped = bounded - .09f * (float) Math.tanh(bounded) + edge;
    preview(damped, -logical((float) Math.tanh(delta)) * h.dp(33));
    return bounded;
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (!scrubbing) return super.onTouchEvent(e);
    int action = e.getActionMasked();
    if (action == MotionEvent.ACTION_CANCEL || e.getPointerCount() != 1) {
      scrubbing = false;
      rebound();
    } else if (action == MotionEvent.ACTION_UP) {
      scrubbing = false;
      int next = Math.round(selected + scrub(e.getX()));
      if (next == selected) rebound();
      else h.showPage(Home.TAB_ORDER[next]);
    } else if (action == MotionEvent.ACTION_MOVE) scrub(e.getX());
    return true;
  }

  @Override
  protected void onDetachedFromWindow() {
    stop();
    super.onDetachedFromWindow();
  }
}
