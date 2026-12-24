// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import static org.junit.Assert.*;

import android.animation.ValueAnimator;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37, qualifiers = "zh-rCN-w396dp-h868dp-notnight-xhdpi")
public final class InteractionTest {
  @Before
  public void frameClock() {
    org.robolectric.shadows.ShadowChoreographer.setPaused(true);
    org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
  }

  private static void advance(int ms) {
    var clock = Shadows.shadowOf(Looper.getMainLooper());
    for (int i = 0; i < ms; i += 8) clock.idleFor(Duration.ofMillis(Math.min(8, ms - i)));
  }

  private long start;

  private void touch(View v, int action, float x, float y) {
    long t = SystemClock.uptimeMillis();
    if (action == MotionEvent.ACTION_DOWN) start = t;
    MotionEvent e = MotionEvent.obtain(start, t, action, v.getWidth() * x, v.getHeight() * y, 0);
    try {
      v.dispatchTouchEvent(e);
    } finally {
      e.recycle();
    }
  }

  static <T extends View> T find(View v, Class<T> type, String name) {
    if (v.getVisibility() != View.VISIBLE) return null;
    if (type.isInstance(v)
        && (name == null || (v instanceof TextView t && name.contentEquals(t.getText()))))
      return type.cast(v);
    if (v instanceof ViewGroup group)
      for (int i = 0; i < group.getChildCount(); i++) {
        T match = find(group.getChildAt(i), type, name);
        if (match != null) return match;
      }
    return null;
  }

  private static int opacity(View view) {
    return Color.alpha(((GradientDrawable) view.getBackground()).getColors()[1]);
  }

  @Test
  public void glassIsLiveAndStoresOldUnits() {
    try (var c = Robolectric.buildActivity(Home.class).setup()) {
      Home h = c.get();
      h.showPage(Home.SETTINGS);
      h.showPage(Home.APPEARANCE);
      advance(350);
      SeekBar slider = find(h.root, SeekBar.class, null);
      assertEquals(58, slider.getProgress());
      assertEquals(0, slider.getMin());
      assertEquals(85, slider.getMax());
      int before = opacity(h.bottomTabs);
      View panel = h.appChoices[0];
      while (!h.sections.containsKey(panel)) panel = (View) panel.getParent();
      int card = opacity(panel);
      touch(slider, 0, .6f, .5f);
      touch(slider, 2, .94f, .5f);
      advance(35);
      assertTrue(slider.getProgress() > 70);
      assertTrue(opacity(h.bottomTabs) < before);
      assertTrue(opacity(panel) < card);
      assertFalse(h.prefs.contains("appOpacity"));
      touch(slider, 1, .94f, .5f);
      assertEquals(100 - slider.getProgress(), h.prefs.getInt("appOpacity", -1));
      assertEquals(opacity(panel), opacity((View) h.deviceName.getParent().getParent()));
      assertFalse(h.prefs.contains("widgetOpacity"));
      assertEquals(Home.APPEARANCE, h.page);
      int saved = slider.getProgress();
      h.buildScreen();
      advance(320);
      assertEquals(saved, find(h.root, SeekBar.class, null).getProgress());
      find(h.root, Button.class, h.s(R.string.reset_glass)).performClick();
      assertFalse(h.prefs.contains("appOpacity"));
      assertEquals(58, find(h.root, SeekBar.class, null).getProgress());
      assertEquals(before, opacity(h.bottomTabs));
      assertEquals(42, h.appearance.opacity);
    }
  }

  @Test
  public void existingOpacityAndWidgetSettingsRemainIndependent() {
    Store.of(RuntimeEnvironment.getApplication())
        .edit()
        .putInt("appOpacity", 39)
        .putInt("widgetOpacity", 83)
        .commit();
    try (var c = Robolectric.buildActivity(Home.class).setup()) {
      Home h = c.get();
      h.showPage(Home.SETTINGS);
      h.showPage(Home.APPEARANCE);
      SeekBar slider = find(h.root, SeekBar.class, null);
      assertEquals(61, slider.getProgress());
      slider.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, new KeyEvent(0, KeyEvent.KEYCODE_DPAD_RIGHT));
      assertEquals(38, h.prefs.getInt("appOpacity", 0));
      assertEquals(83, h.prefs.getInt("widgetOpacity", 0));
      assertEquals("62%", slider.getStateDescription());
      h.showPage(Home.WIDGETS);
      assertEquals(83, h.widgetPicker.opacityBar.getProgress());
    }
  }

  @Test
  public void continuousDragReversesCancelsAndCommits() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      advance(330);
      View area = (View) h.scroll.getParent();
      BottomTabs bar = h.bottomTabs;
      touch(area, 0, .8f, .06f);
      touch(area, 2, .65f, .06f);
      float middle = bar.position();
      assertTrue(middle > 0 && middle < 1);
      assertTrue(h.scroll.getTranslationX() < 0);
      assertTrue(h.tabs[0].isSelected());
      assertNotEquals(h.actionColor, h.tabs[0].getCurrentTextColor());
      assertNotEquals(h.DIM, h.tabs[1].getCurrentTextColor());
      touch(area, 2, .75f, .06f);
      assertTrue(bar.position() < middle);
      touch(area, 3, .75f, .06f);
      advance(350);
      assertEquals(0, bar.position(), .001f);
      assertEquals(0, h.scroll.getTranslationX(), .001f);
      touch(area, 0, .8f, .06f);
      touch(area, 2, .57f, .06f);
      float released = bar.position();
      touch(area, 1, .57f, .06f);
      assertEquals(Home.DUAL, h.page);
      advance(64);
      assertTrue(bar.position() > released);
      assertTrue("settled " + bar.position(), bar.position() < 1);
      advance(300);
      assertEquals(1, bar.position(), 0);
      assertEquals(0, h.scroll.getTranslationX(), .001f);
      assertEquals(h.actionColor, h.tabs[1].getCurrentTextColor());
    }
  }

  @Test
  public void draggingTheBottomPillDoesNotAlsoClick() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      advance(350);
      BottomTabs bar = h.bottomTabs;
      touch(bar, 0, .17f, .5f);
      touch(bar, 2, .32f, .5f);
      assertTrue(bar.position() > .2f && bar.position() < .8f);
      touch(bar, 2, .51f, .5f);
      touch(bar, 1, .51f, .5f);
      advance(350);
      assertEquals(Home.DUAL, h.page);
      assertEquals(1, bar.position(), 0);
      touch(bar, 0, .5f, .5f);
      touch(bar, 2, .77f, .5f);
      touch(bar, 3, .77f, .5f);
      advance(350);
      assertEquals(1, bar.position(), 0);
      assertEquals(Home.DUAL, h.page);
      touch(bar, 0, .84f, .5f);
      touch(bar, 1, .84f, .5f);
      advance(350);
      assertEquals(Home.SETTINGS, h.page);
      assertEquals(2, bar.position(), 0);
    }
  }

  @Test
  public void rapidTabChangesAndPauseNeverLeaveOffsets() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      advance(300);
      h.tabs[2].performClick();
      advance(50);
      float at = h.bottomTabs.position();
      assertTrue("tab position " + at, at > 0 && at < 2);
      h.tabs[0].performClick();
      assertEquals(at, h.bottomTabs.position(), .001f);
      advance(40);
      h.tabs[1].performClick();
      ctrl.pause();
      advance(400);
      assertEquals(1, h.bottomTabs.position(), 0);
      assertEquals(0, h.scroll.getTranslationX(), 0);
      assertEquals(1, h.scroll.getAlpha(), 0);
      ctrl.resume();
      h.showPage(Home.RULES);
      advance(350);
      assertEquals(1, h.bottomTabs.position(), 0);
      assertEquals(1, h.scroll.getScaleX(), .001f);
    }
  }

  @Test
  public void pressCancelAndOpenSettingsRow() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      h.showPage(Home.SETTINGS);
      advance(350);
      Button row = find(h.root, Button.class, h.s(R.string.appearance));
      touch(row, 0, .5f, .5f);
      assertTrue(row.getForeground().getAlpha() > 0);
      advance(95);
      assertTrue(row.getScaleX() < .99f);
      touch(row, 3, .5f, .5f);
      assertEquals(0, row.getForeground().getAlpha());
      assertEquals(1, row.getScaleX(), 0);
      assertEquals(Home.SETTINGS, h.page);
      touch(row, 0, .5f, .5f);
      touch(row, 1, .5f, .5f);
      advance(40);
      assertEquals(Home.APPEARANCE, h.page);
      advance(320);
      assertEquals(1, h.scroll.getScaleY(), .001f);
      assertEquals(0, h.scroll.getTranslationY(), .001f);
      h.showPage(Home.SETTINGS);
      advance(350);
      assertEquals(1, row.getScaleX(), .001f);
      assertEquals(0, row.getForeground().getAlpha());
    }
  }

  @Test
  public void switchSpringsBackWithoutConsumingClick() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      h.showPage(Home.SETTINGS);
      advance(350);
      Switch status = h.statusToggle;
      boolean before = status.isChecked();
      touch(status, 0, .25f, .5f);
      advance(90);
      assertTrue(status.getScaleY() < 1);
      touch(status, 1, .25f, .5f);
      advance(400);
      assertNotEquals(before, status.isChecked());
      assertEquals(status.isChecked(), h.prefs.getBoolean("statusBattery", before));
      assertEquals(1, status.getScaleX(), .001f);
      assertEquals(0, status.getForeground().getAlpha());
    }
  }

  @Test
  public void messagesDoNotHideNewerFeedbackAndDialsStopOffscreen() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      advance(300);
      h.feedback("first");
      advance(2650);
      h.feedback("second");
      advance(230);
      assertEquals(View.VISIBLE, h.message.getVisibility());
      assertEquals("second", h.message.getText().toString());
      assertEquals(1, h.message.getAlpha(), .001f);
      ChargeDial d = h.dials[0];
      d.setLevel(91, false, false);
      advance(64);
      float amount = ReflectionHelpers.getField(d, "displayed");
      assertTrue("arc " + amount, amount > 0 && amount < 91);
      d.setLevel(46, false, true);
      d.setVisibility(View.GONE);
      assertEquals(46, (float) ReflectionHelpers.getField(d, "displayed"), 0);
      assertNull(ReflectionHelpers.getField(d, "progress"));
      h.showPage(Home.SETTINGS);
      assertEquals(0, (float) ReflectionHelpers.getField(d, "displayed"), 0);
      assertEquals(View.GONE, h.message.getVisibility());
    }
  }

  @Test
  public void reducedMotionAppliesSelectionAndDataInstantly() {
    float old = ValueAnimator.getDurationScale();
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      ReflectionHelpers.callStaticMethod(
          ValueAnimator.class,
          "setDurationScale",
          ReflectionHelpers.ClassParameter.from(float.class, 0f));
      assertFalse(ValueAnimator.areAnimatorsEnabled());
      h.tabs[1].performClick();
      assertEquals(1, h.bottomTabs.position(), 0);
      h.tabs[2].performClick();
      assertEquals(2, h.bottomTabs.position(), 0);
      h.showPage(Home.ABOUT);
      assertEquals(1, h.scroll.getScaleX(), 0);
      assertEquals(0, h.scroll.getTranslationX(), 0);
      h.feedback("OK");
      assertEquals(1, h.message.getAlpha(), 0);
    } finally {
      ReflectionHelpers.callStaticMethod(
          ValueAnimator.class,
          "setDurationScale",
          ReflectionHelpers.ClassParameter.from(float.class, old));
    }
  }
}
