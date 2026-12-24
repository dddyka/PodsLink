// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import static org.junit.Assert.*;

import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.widget.Switch;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37, qualifiers = "zh-rCN-w360dp-h720dp-notnight-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DisplayTest {
  private static void tick(int frames) {
    for (int i = 0; i < frames; i++)
      Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
  }

  @Before
  public void clock() {
    org.robolectric.shadows.ShadowChoreographer.setPaused(true);
    org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
  }

  @Test
  public void wallpaperAndBlurAreIndependent() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      h.showPage(Home.SETTINGS);
      h.showPage(Home.APPEARANCE);
      Switch toggle = InteractionTest.find(h.root, Switch.class, h.s(R.string.wallpaper_blur));
      toggle.performClick();
      WallpaperGlass glass = ReflectionHelpers.getField(h, "wallpaper");
      for (boolean blur : new boolean[] {false, true, false}) {
        ReflectionHelpers.callInstanceMethod(
            glass, "update", ReflectionHelpers.ClassParameter.from(boolean.class, blur));
        var params = h.getWindow().getAttributes();
        assertNotEquals(0, params.flags & WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
        assertFalse(params.areWallpaperTouchEventsEnabled());
        assertEquals(PixelFormat.TRANSLUCENT, params.format);
        assertEquals(blur, (params.flags & WindowManager.LayoutParams.FLAG_BLUR_BEHIND) != 0);
        assertEquals(blur ? h.dp(6) : 0, params.getBlurBehindRadius());
      }
      toggle.performClick();
      assertEquals(
          0, h.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
    }
  }

  @Test
  public void wallpaperRemovesCloudsAndRespondsToSlider() {
    var a = new Appearance(Appearance.Style.GLASS, 0xff2463d7, 42);
    Backdrop sky = new Backdrop(a);
    sky.setBounds(0, 0, 200, 400);
    var bitmap = Bitmap.createBitmap(200, 400, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(bitmap);
    sky.draw(canvas);
    assertEquals(255, Color.alpha(bitmap.getPixel(90, 200)));
    for (boolean blurred : new boolean[] {true, false}) {
      sky.wallpaper(true, blurred);
      sky.opacity(42);
      sky.draw(canvas);
      int mid = Color.alpha(bitmap.getPixel(90, 200));
      assertTrue(mid >= 30 && mid <= 65);
      assertEquals(mid, Color.alpha(bitmap.getPixel(100, 340)));
      sky.opacity(15);
      sky.draw(canvas);
      assertTrue(Color.alpha(bitmap.getPixel(90, 200)) < mid);
    }
    sky.wallpaper(false);
    sky.draw(canvas);
    assertEquals(255, Color.alpha(bitmap.getPixel(90, 200)));
    bitmap.recycle();
  }

  @Test
  public void bottomBarAndScrollAreRestoredAfterNestedMenus() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      h.showPage(Home.SETTINGS);
      tick(23);
      h.scroll.scrollTo(0, h.dp(36));
      int offset = h.scroll.getScrollY();
      assertTrue(offset > 0);
      h.showPage(Home.APPEARANCE);
      tick(20);
      assertEquals(View.GONE, h.bottomTabs.getVisibility());
      assertTrue(h.nav.isShown());
      h.showPage(Home.WIDGETS);
      assertEquals(View.GONE, h.bottomTabs.getVisibility());
      h.goBack();
      assertEquals(Home.APPEARANCE, h.page);
      assertEquals(View.GONE, h.bottomTabs.getVisibility());
      h.goBack();
      tick(23);
      assertEquals(Home.SETTINGS, h.page);
      assertEquals(offset, h.scroll.getScrollY());
      assertTrue(h.bottomTabs.isShown());
      assertEquals(2, h.bottomTabs.position(), 0);
      for (int n = 0; n <= Home.APPEARANCE; n++) {
        h.showPage(n);
        assertEquals(h.isMain(n), h.bottomTabs.isShown());
      }
    }
  }

  @Test
  public void springHasOneSmallOvershootAndEndsExactly() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      tick(22);
      h.tabs[1].performClick();
      float peak = 0, up = 0;
      for (int i = 0; i < 26; i++) {
        tick(1);
        peak = Math.max(peak, h.bottomTabs.position());
        up = Math.max(up, -h.tabs[1].getTranslationY());
      }
      assertTrue(peak > 1 && peak <= 1.043f);
      assertTrue(up > 0 && up <= h.dp(3));
      assertEquals(1, h.bottomTabs.position(), 0);
      assertEquals(0, h.tabs[1].getTranslationY(), 0);
      assertEquals(0, h.scroll.getTranslationX(), 0);
    }
  }
}
