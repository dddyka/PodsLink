// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.animation.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.view.animation.*;

/** Short, interruptible transitions. Actions never depend on an animation finishing. */
final class Motion {
  static final DecelerateInterpolator OUT = new DecelerateInterpolator(1.45f);
  private static final OvershootInterpolator RETURN = new OvershootInterpolator(1.18f);

  static boolean enabled(View v) {
    return v.isLaidOut() && v.isAttachedToWindow() && ValueAnimator.areAnimatorsEnabled();
  }

  static void press(View v) {
    StateListAnimator states = new StateListAnimator();
    states.addState(
        new int[] {android.R.attr.state_enabled, android.R.attr.state_pressed}, scale(.958f, 72));
    states.addState(new int[] {}, scale(1f, 205));
    v.setStateListAnimator(states);
  }

  private static ObjectAnimator scale(float f, int duration) {
    ObjectAnimator a =
        ObjectAnimator.ofPropertyValuesHolder(
            (Object) null,
            PropertyValuesHolder.ofFloat(View.SCALE_X, f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, f));
    a.setInterpolator(f == 1 ? RETURN : OUT);
    a.setDuration(duration);
    return a;
  }

  // ScrollView can defer state_pressed until a quick tap is already over. Observe DOWN without
  // consuming it, so the platform still owns clicks, long presses, focus, and switch dragging.
  static void touch(Home host, View v) {
    v.setStateListAnimator(null);
    GradientDrawable tint = host.rounded(host.actionColor, 15);
    tint.setAlpha(0);
    v.setForeground(tint);
    int slop = ViewConfiguration.get(host).getScaledTouchSlop();
    v.setOnTouchListener(
        new View.OnTouchListener() {
          private boolean active;
          private float x, y;

          @Override
          public boolean onTouch(View view, MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
              x = e.getX();
              y = e.getY();
              active = true;
              view.animate().cancel();
              tint.setAlpha(host.appearance.dark ? 38 : 24);
              if (enabled(view)) {
                view.animate()
                    .scaleX(.966f)
                    .scaleY(.945f)
                    .setDuration(78)
                    .setInterpolator(OUT)
                    .start();
              }
            } else if (active
                && (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL
                    || e.getPointerCount() != 1
                    || Math.abs(e.getX() - x) > slop
                    || Math.abs(e.getY() - y) > slop)) {
              active = false;
              view.animate().cancel();
              tint.setAlpha(0);
              if (action == MotionEvent.ACTION_UP && enabled(view)) {
                // Even a tap shorter than one animation frame has a visible release.
                view.setScaleX(Math.min(view.getScaleX(), .977f));
                view.setScaleY(Math.min(view.getScaleY(), .964f));
                view.animate().scaleX(1).scaleY(1).setDuration(225).setInterpolator(RETURN).start();
              } else {
                view.setScaleX(1);
                view.setScaleY(1);
              }
            }
            return false;
          }
        });
  }

  static void reset(View v) {
    v.animate().cancel();
    v.setTranslationY(0);
    v.setTranslationX(0);
    v.setAlpha(1);
  }

  static void resetPage(View v) {
    reset(v);
    v.setScaleX(1);
    v.setScaleY(1);
  }

  static void enter(View v, float dy) {
    resetPage(v);
    if (!v.isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) return;
    v.setScaleX(.982f);
    v.setScaleY(.982f);
    v.setTranslationY(dy);
    v.animate()
        .scaleX(1)
        .scaleY(1)
        .translationY(0)
        .setDuration(225)
        .setInterpolator(RETURN)
        .start();
  }

  static void arrive(View v, float dy) {
    reset(v);
    if (!enabled(v)) return;
    v.setTranslationY(dy);
    v.setAlpha(.79f);
    v.animate().alpha(1).translationY(0).setInterpolator(OUT).setDuration(175).start();
  }

  static void notice(View v, float dy) {
    boolean fresh = v.getVisibility() != View.VISIBLE;
    v.animate().cancel();
    v.setVisibility(View.VISIBLE);
    if (!v.isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) {
      reset(v);
      return;
    }
    if (fresh) {
      v.setTranslationY(dy);
      v.setAlpha(.4f);
    }
    v.animate().alpha(1).translationY(0).setInterpolator(OUT).setDuration(155).start();
  }

  static void hide(View v, boolean animate) {
    if (v == null) return;
    v.animate().cancel();
    if (animate && enabled(v) && v.getVisibility() == View.VISIBLE) {
      v.animate()
          .alpha(0)
          .setDuration(125)
          .setInterpolator(OUT)
          .withEndAction(() -> v.setVisibility(View.GONE))
          .start();
    } else {
      v.setVisibility(View.GONE);
      v.setAlpha(1);
    }
  }
}
