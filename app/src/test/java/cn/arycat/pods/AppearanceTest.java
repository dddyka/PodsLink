// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import static cn.arycat.pods.Appearance.Style.*;
import static org.junit.Assert.*;

import android.appwidget.AppWidgetManager;
import android.graphics.Color;
import android.os.Bundle;
import android.util.SizeF;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37, qualifiers = "zh-rCN-w320dp-h720dp-xhdpi")
public class AppearanceTest {
  @Test
  public void freshInstallAndExistingCustomColors() {
    var p = Store.of(RuntimeEnvironment.getApplication());
    assertEquals(GLASS, Appearance.load(p, false).style);
    assertTrue(Appearance.follows(p));
    p.edit().putInt("appColor", 0xff8d1678).putInt("widgetColor", 0xffeaf876).commit();
    assertFalse(Appearance.follows(p));
    assertEquals(SIMPLE, Appearance.load(p, false).style);
    assertEquals(SIMPLE, Appearance.load(p, true).style);
    assertEquals(0xff8d1678, Appearance.load(p, false).seed);
    assertEquals(0xffeaf876, Appearance.load(p, true).widgetBg);
    p.edit().putString("appStyle", "OBSOLETE").commit();
    assertEquals(SIMPLE, Appearance.load(p, false).style);
  }

  @Test
  public void switchStylesDoesNotResetBluetoothAndNavigation() {
    var p = Store.of(RuntimeEnvironment.getApplication());
    p.edit().putBoolean("switch", true).putString("peerName", "Other").putInt("box", 47).commit();
    try (var c = Robolectric.buildActivity(Home.class).setup()) {
      Home a = c.get();
      a.showPage(Home.SETTINGS);
      a.showPage(Home.APPEARANCE);
      for (var s : new Appearance.Style[] {NIGHT, PEACH, SIMPLE, GLASS}) {
        a.appChoices[s.ordinal()].performClick();
        assertEquals(Home.APPEARANCE, a.page);
        assertEquals(s, a.appearance.style);
        assertEquals(s, Appearance.load(p, true).style);
        assertTrue(a.appChoices[s.ordinal()].isSelected());
        assertTrue(a.homeAuto.isChecked());
        assertEquals("Other", p.getString("peerName", null));
        assertEquals("47%", a.levels[2].getText().toString());
      }
      a.showPage(Home.WIDGETS);
      a.widgetPicker.selectSize(2);
      a.widgetChoices[NIGHT.ordinal()].performClick();
      assertEquals(NIGHT, Appearance.load(p, true).style);
      assertEquals(GLASS, a.appearance.style);
      assertFalse(a.widgetPicker.match.isChecked());
      assertEquals(2, a.previewIndex);
      c.recreate();
      a = c.get();
      assertEquals(2, a.previewIndex);
      assertEquals(Home.WIDGETS, a.page);
      assertTrue(a.widgetChoices[NIGHT.ordinal()].isSelected());
      a.widgetPicker.match.performClick();
      assertEquals(GLASS, Appearance.load(p, true).style);
      a.widgetPicker.match.performClick();
      assertEquals(NIGHT, Appearance.load(p, true).style);
      a.goBack();
      assertEquals(Home.APPEARANCE, a.page);
      a.goBack();
      assertEquals(Home.SETTINGS, a.page);
      assertNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
    }
  }

  @Test
  public void previewOnlyUsesExamplesAndNeverCommitsThem() {
    try (var c = Robolectric.buildActivity(Home.class).setup()) {
      Home h = c.get();
      h.showPage(Home.SETTINGS);
      h.showPage(Home.WIDGETS);
      for (int i = 0; i < 16; i++) {
        h.widgetPicker.selectSize(i);
        TextView value = h.findViewById(R.id.left);
        assertEquals("82%", value.getText().toString());
        assertEquals(i, h.previewIndex);
        assertFalse(h.prefs.contains("left"));
      }
      var v = BatteryWidget.view(h, R.layout.widget_wide).apply(h, new FrameLayout(h));
      assertEquals("—", ((TextView) v.findViewById(R.id.left)).getText().toString());
    }
  }

  @Test
  public void glassAndWallpaperCanBeTurnedOffIndependently() {
    try (var c = Robolectric.buildActivity(Home.class).setup()) {
      Home h = c.get();
      h.showPage(Home.SETTINGS);
      h.showPage(Home.APPEARANCE);
      var wallpaper = find(h.root, Switch.class, h.getString(R.string.wallpaper_blur));
      assertNotNull(wallpaper);
      assertFalse(wallpaper.isChecked());
      wallpaper.performClick();
      assertTrue(h.prefs.getBoolean("wallpaperGlass", false));
      wallpaper.performClick();
      assertFalse(h.prefs.getBoolean("wallpaperGlass", true));
      assertEquals(
          0,
          h.getWindow().getAttributes().flags
              & (WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                  | WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER));
      assertTrue(h.appearance.glass);
      h.showPage(Home.WIDGETS);
      var slider = h.widgetPicker.opacityBar;
      assertNotNull(slider);
      assertEquals(72, slider.getProgress());
      slider.onKeyDown(
          KeyEvent.KEYCODE_DPAD_RIGHT,
          new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
      assertTrue(h.prefs.getInt("widgetOpacity", 0) > 72);
      assertEquals(42, Appearance.load(h.prefs, false).opacity);
      h.widgetChoices[PEACH.ordinal()].performClick();
      assertNull(h.widgetPicker.opacityBar);
    }
  }

  private static <T extends TextView> T find(View v, Class<T> kind, String text) {
    if (kind.isInstance(v) && text.contentEquals(((TextView) v).getText())) return kind.cast(v);
    if (v instanceof ViewGroup g)
      for (int i = 0; i < g.getChildCount(); i++) {
        T t = find(g.getChildAt(i), kind, text);
        if (t != null) return t;
      }
    return null;
  }

  @Test
  public void sizeChooserAllowsDirectPreview() {
    try (var c = Robolectric.buildActivity(Home.class).setup()) {
      Home h = c.get();
      h.showPage(Home.SETTINGS);
      h.showPage(Home.WIDGETS);
      var chooser = find(h.root, Button.class, "尺寸  4×2  ▾");
      assertNotNull(chooser);
      chooser.performClick();
      var dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
      assertTrue(dialog.isShowing());
      var grid = dialog.getWindow().getDecorView();
      for (var spec : BatteryWidget.PRESETS) assertNotNull(find(grid, Button.class, spec.label()));
      find(grid, Button.class, "4×1").performClick();
      assertEquals(6, h.previewIndex);
      assertFalse(dialog.isShowing());
      assertNotNull(h.findViewById(R.id.leftArt));
    }
  }

  @Test
  public void allPresetsAndStylesShowCachedValuesWithoutPrefixes() {
    var app = RuntimeEnvironment.getApplication();
    var prefs = Store.of(app);
    var e = prefs.edit();
    for (String part : Store.PARTS) Store.storePart(e, part, 100, true, 1234);
    e.commit();
    for (Appearance.Style style : Appearance.Style.values()) {
      prefs.edit().putString("widgetStyle", style.name()).putBoolean("followApp", false).commit();
      for (var spec : BatteryWidget.PRESETS) {
        int w = spec.width() * 60 - 16, h = spec.height() * 60 - 16;
        int layout = BatteryWidget.layoutFor(w, h);
        var v = BatteryWidget.view(app, layout).apply(app, new FrameLayout(app));
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w * 2, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h * 2, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
        String label = style + " " + spec.label();
        for (int id : new int[] {R.id.left, R.id.right, R.id.box}) {
          TextView cell = v.findViewById(id);
          assertTrue(label, cell.getText().toString().startsWith("100%"));
          assertTrue(label, cell.getContentDescription().toString().contains("上次"));
          assertTrue(label, cell.getWidth() > 0 && cell.getHeight() > 0);
          assertTrue(
              label, cell.getPaint().measureText(cell.getText().toString()) <= cell.getWidth() + 1);
        }
        TextView name = v.findViewById(R.id.leftName);
        assertFalse(label, name.getText().toString().contains("·"));
        for (int nameId : new int[] {R.id.leftName, R.id.rightName, R.id.boxName}) {
          TextView item = v.findViewById(nameId);
          assertFalse(label, item.getText().toString().startsWith("·"));
        }
        assertEquals(
            style == SIMPLE ? View.GONE : View.VISIBLE,
            v.findViewById(R.id.finish).getVisibility());
        if (layout != R.layout.widget_micro) {
          ImageView img = v.findViewById(R.id.boxArt);
          assertEquals(style == SIMPLE ? View.GONE : View.VISIBLE, img.getVisibility());
          if (style != SIMPLE) assertNotNull(img.getDrawable());
        }
      }
    }
  }

  @Test
  public void responsiveParcelIncludesAllSizesWithinBudget() {
    var c = RuntimeEnvironment.getApplication();
    var options = new Bundle();
    var sizes = new ArrayList<SizeF>();
    for (var preset : BatteryWidget.PRESETS)
      sizes.add(new SizeF(preset.width() * 60 - 16, preset.height() * 60 - 16));
    options.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, sizes);
    for (var s : Appearance.Style.values()) {
      Store.of(c).edit().putString("appStyle", s.name()).commit();
      var parcel = android.os.Parcel.obtain();
      try {
        BatteryWidget.responsive(c, options).writeToParcel(parcel, 0);
        assertTrue(s + " parcel " + parcel.dataSize(), parcel.dataSize() < 1024 * 1024);
        parcel.setDataPosition(0);
        var v = RemoteViews.CREATOR.createFromParcel(parcel).apply(c, new FrameLayout(c));
        assertNotNull(v.findViewById(R.id.left));
      } finally {
        parcel.recycle();
      }
    }
  }

  @Test
  public void extremeUserColorsMaintainReadableOnPrimary() {
    for (var s : Appearance.Style.values()) {
      for (int color :
          new int[] {
            Color.WHITE,
            Color.BLACK,
            Color.YELLOW,
            Color.MAGENTA,
            Color.CYAN,
            Color.BLUE,
            Color.GREEN,
            0xff747474
          }) {
        var a = new Appearance(s, color, 20);
        assertEquals(s == GLASS ? 163 : 255, Color.alpha(a.widgetBg));
        double lum = Color.luminance(a.primary) + .05, other = Color.luminance(a.onPrimary) + .05;
        assertTrue(Math.max(lum, other) / Math.min(lum, other) >= 4.5);
      }
    }
  }
}
