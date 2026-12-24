// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import static org.junit.Assert.*;

import android.graphics.*;
import android.view.*;
import android.widget.Switch;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37, qualifiers = "zh-rCN-w360dp-h800dp-notnight-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HeaderTest {
  private static Bitmap render(Home h, Bitmap frame) {
    View shell = (View) h.header.getParent();
    int width = h.dp(360), height = h.dp(800);
    shell.dispatchApplyWindowInsets(
        new WindowInsets.Builder()
            .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, h.dp(42), 0, 0))
            .build());
    h.bottomTabs.snap();
    shell.measure(
        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
    shell.layout(0, 0, width, height);
    shell.jumpDrawablesToCurrentState();
    if (frame == null) frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(frame);
    c.clipRect(0, 0, width, h.header.getBottom() + 2);
    shell.draw(c);
    return frame;
  }

  private static void checkHeader(Home h, boolean wallpaper) {
    Bitmap frame = render(h, null);
    Bitmap backdrop =
        Bitmap.createBitmap(frame.getWidth(), frame.getHeight(), Bitmap.Config.ARGB_8888);
    ((View) h.header.getParent()).getBackground().draw(new Canvas(backdrop));
    int x = h.dp(244);
    assertEquals(h.dp(42), h.header.getTop());
    for (int y = h.header.getTop(); y < h.header.getBottom(); y++) {
      int pixel = frame.getPixel(x, y);
      if (wallpaper) {
        assertTrue(Color.alpha(pixel) < 255);
        assertEquals(backdrop.getPixel(x, y), pixel);
      } else assertEquals(h.canvasColor, pixel);
    }
    assertEquals(1f, h.title.getAlpha(), 0);
    assertEquals(1f, h.themeButton.getAlpha(), 0);
    assertEquals(1f, h.nav.getAlpha(), 0);
  }

  @Test
  public void onOffRebuildAndResume() {
    try (var ctl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctl.get();
      h.showPage(Home.SETTINGS);
      h.showPage(Home.APPEARANCE);
      checkHeader(h, false);
      InteractionTest.find(h.root, Switch.class, h.s(R.string.wallpaper_blur)).performClick();
      checkHeader(h, true);
      h.buildScreen();
      checkHeader(h, true);
      ctl.pause().stop().restart().start().resume();
      checkHeader(h, true);
      InteractionTest.find(h.root, Switch.class, h.s(R.string.wallpaper_blur)).performClick();
      checkHeader(h, false);
    }
  }

  @Test
  public void persistedWallpaperAndNoOldTitleOnPartialRedraw() {
    Store.of(RuntimeEnvironment.getApplication())
        .edit()
        .putBoolean("wallpaperGlass", true)
        .putInt("appOpacity", 29)
        .commit();
    try (var ctl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctl.get();
      checkHeader(h, true);
      Bitmap previous = render(h, null);
      for (int dest : new int[] {Home.SETTINGS, Home.APPEARANCE, Home.DUAL, Home.HOME}) {
        h.showPage(dest);
        Bitmap fresh = render(h, null);
        render(h, previous);
        assertTrue(fresh.sameAs(previous));
      }
      h.prefs.edit().putString("appStyle", "SIMPLE").commit();
      h.buildScreen();
      checkHeader(h, false);
    }
  }
}
