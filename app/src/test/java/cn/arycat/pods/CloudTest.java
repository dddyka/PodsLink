// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import static org.junit.Assert.*;

import android.app.*;
import android.appwidget.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37, qualifiers = "zh-rCN-w360dp-h800dp-notnight-xhdpi")
public class CloudTest {
  @Before
  public void start() {
    BatteryWidget.forgetIds();
  }

  @After
  public void stop() {
    BatteryWidget.forgetIds();
  }

  static Configuration mode(Home h, int night) {
    Configuration c = new Configuration(h.getResources().getConfiguration());
    c.uiMode = (c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | night;
    return c;
  }

  @Test
  public void autoRestoresLightAndPreservesScreenAndPairing() {
    try (var ctl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctl.get();
      h.prefs
          .edit()
          .putString("peerName", "Flip6")
          .putBoolean("autoOpen", false)
          .putInt("appColor.GLASS", 0xff4b49a2)
          .commit();
      h.showPage(Home.SETTINGS);
      h.showPage(Home.DEVICES);
      assertTrue(h.autoTheme.isChecked());
      ctl.configurationChange(mode(h, Configuration.UI_MODE_NIGHT_YES));
      h = ctl.get();
      assertEquals(Home.DEVICES, h.page);
      assertTrue(h.appearance.dark);
      assertEquals("Flip6", h.prefs.getString("peerName", ""));
      assertTrue(Appearance.forDisplay(h, h.prefs, true).dark);
      assertEquals(View.VISIBLE, h.nav.getVisibility());
      ctl.configurationChange(mode(h, Configuration.UI_MODE_NIGHT_NO));
      h = ctl.get();
      assertTrue(h.appearance.glass);
      assertEquals(0xff4b49a2, h.appearance.seed);
      h.goBack();
      assertEquals(Home.SETTINGS, h.page);
      assertNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
    }
  }

  @Test
  public void quickButtonAndBothNightSwitchesAgree() {
    try (var ctl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctl.get();
      h.showPage(Home.SETTINGS);
      assertEquals(Appearance.Mode.AUTO, Appearance.mode(h.prefs));
      assertTrue(h.themeButton.performClick());
      var pop = ShadowAlertDialog.getLatestAlertDialog();
      assertTrue(pop.isShowing());
      ListView choices = pop.getListView();
      assertEquals(3, choices.getCount());
      assertTrue(choices.performItemClick(choices.getChildAt(2), 2, 2));
      assertFalse(pop.isShowing());
      assertTrue(h.appearance.dark);
      assertFalse(h.autoTheme.isChecked());
      assertEquals(Home.SETTINGS, h.page);
      h.autoTheme.performClick();
      assertTrue(h.autoTheme.isChecked());
      assertTrue(h.appearance.glass);
      h.showPage(Home.APPEARANCE);
      Switch auto = find(h.root, Switch.class, h.s(R.string.night_auto));
      assertNotNull(auto);
      assertTrue(auto.isChecked());
      auto.performClick();
      assertEquals(Appearance.Mode.LIGHT, Appearance.mode(h.prefs));
      assertFalse(h.autoTheme.isChecked());
      h.goBack();
      ctl.configurationChange(mode(h, Configuration.UI_MODE_NIGHT_YES));
      h = ctl.get();
      assertFalse(h.appearance.dark);
      h.autoTheme.performClick();
      assertTrue(h.appearance.dark);
      h.autoTheme.performClick();
      assertTrue(h.appearance.dark);
      assertEquals(Appearance.Mode.DARK, Appearance.mode(h.prefs));
    }
  }

  @Test
  public void oldAppStylesAndCustomColors() {
    var app = RuntimeEnvironment.getApplication();
    var p = Store.of(app);
    p.edit()
        .putString("appStyle", "GLASS")
        .putInt("appColor.GLASS", 0xff076960)
        .putBoolean("systemNight", false)
        .commit();
    assertEquals(Appearance.Mode.LIGHT, Appearance.mode(p));
    var glass = Appearance.forDisplay(app, p, false);
    assertTrue(Color.blue(glass.primary) > Color.green(glass.primary));
    p.edit()
        .putString("appStyle", "PEACH")
        .putInt("appColor.PEACH", 0xffc54636)
        .putBoolean("followApp", false)
        .putString("widgetStyle", "SIMPLE")
        .commit();
    Appearance.setMode(p, Appearance.Mode.DARK);
    assertTrue(Appearance.forDisplay(app, p, false).dark);
    assertTrue(Appearance.forDisplay(app, p, true).simple);
    Appearance.setMode(p, Appearance.Mode.AUTO);
    assertTrue(Appearance.forDisplay(app, p, false).peach);
    assertEquals(0xffc54636, Appearance.forDisplay(app, p, false).seed);
    p.edit().putString("appStyle", "NIGHT").remove("systemNight").commit();
    assertTrue(Appearance.forDisplay(app, p, false).dark);
  }

  @Test
  public void singleHeaderWithCutoutAndNarrowScreen() {
    try (var ctl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctl.get();
      View v = ((ViewGroup) h.findViewById(android.R.id.content)).getChildAt(0);
      v.dispatchApplyWindowInsets(
          new WindowInsets.Builder()
              .setInsets(
                  WindowInsets.Type.systemBars(),
                  android.graphics.Insets.of(0, h.dp(29), 0, h.dp(15)))
              .setInsets(
                  WindowInsets.Type.displayCutout(), android.graphics.Insets.of(0, h.dp(40), 0, 0))
              .build());
      for (int w : new int[] {320, 360, 412})
        for (int n :
            new int[] {
              Home.HOME,
              Home.DUAL,
              Home.SETTINGS,
              Home.DEVICES,
              Home.DIAGNOSTICS,
              Home.RADIO,
              Home.PROBES,
              Home.KEYS,
              Home.HOME
            }) {
          h.showPage(n);
          v.measure(
              View.MeasureSpec.makeMeasureSpec(h.dp(w), View.MeasureSpec.EXACTLY),
              View.MeasureSpec.makeMeasureSpec(h.dp(780), View.MeasureSpec.EXACTLY));
          v.layout(0, 0, h.dp(w), h.dp(780));
          assertTrue(h.header.getTop() >= h.dp(40));
          assertEquals(3, h.header.getChildCount());
          assertTrue(h.title.getRight() <= h.themeButton.getLeft());
          if (!h.isMain(n)) assertTrue(h.nav.getRight() <= h.title.getLeft());
          assertEquals(n == Home.HOME, h.monitorBadge.isShown());
          assertTrue(h.themeButton.getWidth() >= h.dp(48));
          assertTrue(h.title.getLineCount() <= 2);
          assertNotSame(h.header, h.monitorBadge.getParent());
          if (n == Home.DUAL) assertEquals("双机", h.title.getText().toString());
          if (n == Home.DEVICES) assertEquals("设备与后台监听", h.title.getText().toString());
        }
    }
  }

  static <T extends TextView> T find(View v, Class<T> kind, String name) {
    if (v.getVisibility() != View.VISIBLE) return null;
    if (kind.isInstance(v) && name.contentEquals(((TextView) v).getText())) return kind.cast(v);
    if (v instanceof ViewGroup g)
      for (int n = 0; n < g.getChildCount(); n++) {
        T candidate = find(g.getChildAt(n), kind, name);
        if (candidate != null) return candidate;
      }
    return null;
  }

  @Implements(AppWidgetManager.class)
  public static class QuietLauncher extends ShadowAppWidgetManager {
    int count;
    boolean rejectCallback = false;
    boolean lastHadCallback;

    @Implementation
    @Override
    protected boolean isRequestPinAppWidgetSupported() {
      return true;
    }

    @Implementation
    @Override
    protected boolean requestPinAppWidget(
        ComponentName provider, Bundle extras, PendingIntent result) {
      count++;
      lastHadCallback = result != null;
      assertTrue(extras == null || extras.isEmpty());
      return !rejectCallback || result == null;
    }
  }

  private static void waitMs(long duration) {
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(duration));
  }

  @Test
  @Config(shadows = QuietLauncher.class)
  public void xiaomiTimeoutGrantAndLatePlacementDoNotDoublePin() {
    ShadowBuild.setManufacturer("Xiaomi");
    ShadowBuild.setModel("24031PN0DC");
    try (var ctl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctl.get();
      h.showPage(Home.SETTINGS);
      h.showPage(Home.WIDGETS);
      h.widgetPicker.selectSize(6);
      QuietLauncher launcher =
          (QuietLauncher) Shadows.shadowOf(h.getSystemService(AppWidgetManager.class));
      var spec = BatteryWidget.PRESETS[6];
      launcher.bindAppWidgetId(41, spec.name(h));
      Button add = ReflectionHelpers.getField(h.widgetPicker, "pinButton");
      add.performClick();
      assertEquals(1, launcher.count);
      assertFalse(add.isEnabled());
      waitMs(4700);
      assertEquals(WidgetPin.UNKNOWN, WidgetPin.state(h.prefs, WidgetPin.now()));
      assertTrue(add.isEnabled());
      assertEquals("重新添加", add.getText().toString());
      assertEquals(1, launcher.count);
      assertNull(Shadows.shadowOf(h).getNextStartedActivity());
      Button grant = find(h.root, Button.class, "设置桌面权限");
      assertNotNull(grant);
      grant.performClick();
      Intent editor = Shadows.shadowOf(h).getNextStartedActivity();
      assertEquals("miui.intent.action.APP_PERM_EDITOR", editor.getAction());
      assertEquals("com.miui.securitycenter", editor.getPackage());
      assertEquals(h.getPackageName(), editor.getStringExtra("extra_pkgname"));
      ctl.pause().resume();
      assertEquals(6, h.previewIndex);
      assertEquals(1, launcher.count);
      launcher.bindAppWidgetId(42, spec.name(h));
      add.performClick();
      assertEquals(1, launcher.count);
      assertEquals(WidgetPin.ADDED, WidgetPin.state(h.prefs, WidgetPin.now()));
      assertNull(find(h.root, Button.class, "设置桌面权限"));
    }
  }

  @Test
  @Config(shadows = QuietLauncher.class)
  public void silentAdditionIsDetectedWithoutAReceipt() {
    ShadowBuild.setManufacturer("Xiaomi");
    try (var ctl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctl.get();
      h.showPage(Home.WIDGETS);
      var launcher = (QuietLauncher) Shadows.shadowOf(h.getSystemService(AppWidgetManager.class));
      Button add = ReflectionHelpers.getField(h.widgetPicker, "pinButton");
      add.performClick();
      launcher.bindAppWidgetId(54, BatteryWidget.PRESETS[10].name(h));
      waitMs(450);
      assertEquals(WidgetPin.ADDED, WidgetPin.state(h.prefs, WidgetPin.now()));
      assertEquals(1, launcher.count);
      assertTrue(add.isEnabled());
      assertFalse(h.prefs.contains("left"));
    }
  }

  @Test
  @Config(shadows = QuietLauncher.class)
  public void callbackRefusalFallsBackOnceWithoutForcingPermissions() {
    ShadowBuild.setManufacturer("Samsung");
    try (var ctl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctl.get();
      h.showPage(Home.WIDGETS);
      var launcher = (QuietLauncher) Shadows.shadowOf(h.getSystemService(AppWidgetManager.class));
      launcher.rejectCallback = true;
      WidgetPin.request(h, 10);
      assertEquals(2, launcher.count);
      waitMs(4800);
      assertEquals(WidgetPin.WAIT, WidgetPin.state(h.prefs, WidgetPin.now()));
      assertEquals(2, launcher.count);
      assertNull(find(h.root, Button.class, "设置桌面权限"));
      assertNull(Shadows.shadowOf(h).getNextStartedActivity());
    }
  }

  @Test
  @Config(shadows = QuietLauncher.class)
  public void userRetryAfterPermissionUsesSameSizeWithoutExtras() {
    ShadowBuild.setManufacturer("Xiaomi");
    try (var ctl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctl.get();
      h.showPage(Home.SETTINGS);
      h.showPage(Home.WIDGETS);
      h.widgetPicker.selectSize(2);
      var launcher = (QuietLauncher) Shadows.shadowOf(h.getSystemService(AppWidgetManager.class));
      Button add = ReflectionHelpers.getField(h.widgetPicker, "pinButton");
      add.performClick();
      assertTrue(launcher.lastHadCallback);
      waitMs(4600);
      find(h.root, Button.class, "设置桌面权限").performClick();
      ctl.pause().resume();
      assertEquals(1, launcher.count);
      assertEquals("重新添加", add.getText().toString());
      add.performClick();
      assertEquals(2, launcher.count);
      assertFalse(launcher.lastHadCallback);
      assertEquals(2, h.prefs.getInt(WidgetPin.INDEX, -1));
      launcher.bindAppWidgetId(73, BatteryWidget.PRESETS[2].name(h));
      waitMs(480);
      assertEquals(WidgetPin.ADDED, WidgetPin.state(h.prefs, WidgetPin.now()));
      assertEquals(2, launcher.count);
      assertNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
    }
  }
}
