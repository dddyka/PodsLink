// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.animation.*;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** One finite transition per interaction. State and input never wait for an animation. */
final class Motion {
  private static final DecelerateInterpolator OUT = new DecelerateInterpolator(1.45f);

  static void press(View v) {
    StateListAnimator states = new StateListAnimator();
    states.addState(
        new int[] {android.R.attr.state_enabled, android.R.attr.state_pressed}, scale(.965f, 75));
    states.addState(new int[] {}, scale(1f, 145));
    v.setStateListAnimator(states);
  }

  private static ObjectAnimator scale(float f, int duration) {
    ObjectAnimator a =
        ObjectAnimator.ofPropertyValuesHolder(
            (Object) null,
            PropertyValuesHolder.ofFloat(View.SCALE_X, f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, f));
    a.setInterpolator(OUT);
    a.setDuration(duration);
    return a;
  }

  static void reset(View v) {
    v.animate().cancel();
    v.setTranslationY(0);
    v.setAlpha(1);
  }

  static void arrive(View v, float dy) {
    reset(v);
    if (!v.isLaidOut() || !v.isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) return;
    v.setTranslationY(dy);
    v.setAlpha(.79f);
    v.animate().alpha(1).translationY(0).setInterpolator(OUT).setDuration(175).start();
  }
}
