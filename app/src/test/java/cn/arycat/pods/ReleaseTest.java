// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import static org.junit.Assert.*;

import android.appwidget.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.time.Duration;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37, qualifiers = "zh-rCN")
public class ReleaseTest {
  Context c;
  SharedPreferences p;

  @Before
  public void setup() {
    c = RuntimeEnvironment.getApplication();
    p = Store.of(c);
    BatteryWidget.forgetIds();
  }

  @After
  public void cleanup() {
    Monitor.connected = false;
    Monitor.active = false;
    BatteryWidget.forgetIds();
  }

  static void advance(long ms) {
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
  }

  @Test
  public void pinButtonHandlesAcceptanceForEverySizeWithoutInsertingExamples() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      var h = ctrl.get();
      h.showPage(Home.SETTINGS);
      h.showPage(Home.WIDGETS);
      var m = h.getSystemService(AppWidgetManager.class);
      var host = Shadows.shadowOf(m);
      host.setRequestPinAppWidgetSupported(true);
      Button button = ReflectionHelpers.getField(h.widgetPicker, "pinButton");
      for (int i = 0; i < BatteryWidget.PRESETS.length; i++) {
        var preset = BatteryWidget.PRESETS[i];
        h.widgetPicker.selectSize(i);
        assertTrue(button.isEnabled());
        assertTrue(button.performClick());
        advance(20);
        h.widgetPicker.checkResult();
        assertEquals(preset.label(), 1, m.getAppWidgetIds(preset.name(h)).length);
        assertEquals(preset.label(), WidgetPin.ADDED, WidgetPin.state(p, WidgetPin.now()));
        assertFalse(p.contains("left"));
      }
      assertNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
    }
  }

  @Test
  public void launcherWithoutPinOffersManualRoute() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      h.showPage(Home.WIDGETS);
      Shadows.shadowOf(h.getSystemService(AppWidgetManager.class))
          .setRequestPinAppWidgetSupported(false);
      WidgetPin.request(h, 10);
      h.render();
      Button help = ReflectionHelpers.getField(h.widgetPicker, "homeHelp");
      assertEquals(WidgetPin.MANUAL, WidgetPin.state(p, WidgetPin.now()));
      assertTrue(help.isShown());
      assertNull(Shadows.shadowOf(h).getNextStartedActivity());
    }
  }

  @Test
  public void denialTimesOutAndLateValidReceiptIsRecognized() {
    long now = WidgetPin.now();
    WidgetPin.begin(p, 3, new int[] {8, 9}, "tok", now);
    assertFalse(WidgetPin.verify(p, 3, new int[] {8, 9, 0}, now + 50));
    assertFalse(WidgetPin.verify(p, 4, new int[] {10}, now + 100));
    assertEquals(WidgetPin.WAIT, WidgetPin.state(p, now + 11999));
    assertEquals(WidgetPin.UNKNOWN, WidgetPin.state(p, now + 12000));
    assertTrue(WidgetPin.verify(p, 3, new int[] {8, 9, 10}, now + 15000));
    assertEquals(WidgetPin.ADDED, WidgetPin.state(p, now + 16000));
    assertFalse(WidgetPin.verify(p, 3, new int[] {11}, now + 16001));
    assertEquals(WidgetPin.NONE, WidgetPin.state(p, now + 160000));
  }

  @Test
  public void inFlightPinSurvivesRecreationAndPreventsDoubleTap() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      h.showPage(Home.WIDGETS);
      WidgetPin.begin(p, 10, new int[] {2}, "original", WidgetPin.now());
      WidgetPin.request(h, 10);
      assertEquals("original", p.getString(WidgetPin.TOKEN, ""));
      ctrl.recreate();
      h = ctrl.get();
      assertEquals(Home.WIDGETS, h.page);
      Button add = ReflectionHelpers.getField(h.widgetPicker, "pinButton");
      assertFalse(add.isEnabled());
      advance(12050);
      assertTrue(add.isEnabled());
      TextView note = ReflectionHelpers.getField(h.widgetPicker, "pinNote");
      assertTrue(note.getText().toString().contains("尚未确认"));
      WidgetPin.updated(c, BatteryWidget.Mini.class, new int[] {3});
      assertEquals(WidgetPin.UNKNOWN, WidgetPin.state(p, WidgetPin.now()));
      WidgetPin.updated(c, BatteryWidget.Panel.class, new int[] {2, 3});
      assertEquals(WidgetPin.ADDED, WidgetPin.state(p, WidgetPin.now()));
    }
  }

  @Test
  public void emptyReadDoesNotClaimThatPreviousValuesExist() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      ReflectionHelpers.callInstanceMethod(h, "waitForPower");
      advance(13550);
      assertEquals(h.getString(R.string.read_empty), h.message.getText().toString());
      assertEquals("—", Store.battery(p, "box"));
      assertFalse(p.contains("systemLevel"));
    }
  }

  @Test
  public void notificationRefreshCannotCancelWidgetExpiry() {
    var ctrl = Robolectric.buildService(Monitor.class).create();
    try {
      Monitor m = ctrl.get();
      Monitor.active = true;
      AppWidgetManager manager = AppWidgetManager.getInstance(c);
      var host = Shadows.shadowOf(manager);
      int id = 77;
      host.bindAppWidgetId(id, BatteryWidget.PRESETS[6].name(c));
      var options = new Bundle();
      options.putParcelableArrayList(
          AppWidgetManager.OPTION_APPWIDGET_SIZES,
          new ArrayList<>(List.of(new android.util.SizeF(240, 48))));
      manager.updateAppWidgetOptions(id, options);
      var e = p.edit();
      long stamp = System.currentTimeMillis() - 50_000;
      Store.reading(p, e, "left", 46, true, 3, stamp);
      e.commit();
      BatteryWidget.refresh(c);
      assertTrue(
          ((TextView) host.getViewFor(id).findViewById(R.id.leftName))
              .getText()
              .toString()
              .contains("ϟ"));
      advance(300);
      long deadline = ReflectionHelpers.getField(m, "nextWidgetExpiry");
      assertEquals(stamp + 90_000, deadline);
      // Java wall time is independent of the shadow looper. Shift the stamp and
      // the scheduled deadline together, then fire the notice before the widget task.
      p.edit().putLong("leftAt", stamp - 40_001).commit();
      ReflectionHelpers.setField(m, "nextWidgetExpiry", deadline - 40_001);
      assertFalse(Store.live(p, "left"));
      ReflectionHelpers.callInstanceMethod(m, "refreshNotice");
      assertEquals(Long.MAX_VALUE, (long) ReflectionHelpers.getField(m, "nextWidgetExpiry"));
      String label =
          ((TextView) host.getViewFor(id).findViewById(R.id.leftName)).getText().toString();
      assertFalse(label, label.startsWith("·"));
      assertFalse(label, label.contains("ϟ"));
      assertEquals(46, p.getInt("left", -1));
    } finally {
      ctrl.destroy();
    }
  }

  @Test
  public void readingFeedbackRequiresLiveDataAndNotJustANewCacheEntry() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      ReflectionHelpers.callInstanceMethod(h, "waitForPower");
      PowerReader.cached(
          p,
          63,
          new String[] {"33", "30", "15", "true", "false", "unknown"},
          System.currentTimeMillis());
      h.render();
      assertEquals(h.getString(R.string.read_pending), h.message.getText().toString());
      advance(13550);
      assertEquals(h.getString(R.string.read_missing), h.message.getText().toString());
      ReflectionHelpers.callInstanceMethod(h, "waitForPower");
      var e = p.edit();
      Store.reading(p, e, "right", 0, false, 3, System.currentTimeMillis());
      e.commit();
      h.render();
      assertEquals(h.getString(R.string.read_done), h.message.getText().toString());
    }
  }

  @Test
  public void oldCacheIsNeverRelabelledAsLiveTelemetry() {
    String[] data = {"22", "34", "10", "false", "unknown", "true"};
    PowerReader.cached(p, 45, data, 1000);
    PowerReader.cached(p, 45, data, 1500);
    assertEquals(1000, p.getLong("systemAt", 0));
    assertEquals(1000, p.getLong("boxAt", 0));
    assertTrue(p.getBoolean("systemCached", false));
    assertEquals(StatusBattery.EMPTY, StatusBattery.read(c, p, 10, 1700));
    p.edit()
        .putBoolean("systemCached", false)
        .putInt("systemLevel", 72)
        .putLong("systemAt", 1800)
        .commit();
    PowerReader.cached(p, 23, data, 1900);
    assertEquals(72, p.getInt("systemLevel", -1));
  }

  @Test
  public void noChargeGlyphOnExpiredValuesAndFreshEarWins() {
    var e = p.edit();
    Store.reading(p, e, "left", 3, true, 3, 1000);
    Store.reading(p, e, "right", 81, false, 3, 95000);
    e.commit();
    var n = StatusBattery.read(c, p, 100, 96000);
    assertEquals(81, n.number());
    assertFalse(n.text().contains("ϟ"));
    var view = BatteryWidget.view(c, R.layout.widget_bar).apply(c, new FrameLayout(c));
    assertFalse(((TextView) view.findViewById(R.id.left)).getText().toString().contains("ϟ"));
    assertFalse(((TextView) view.findViewById(R.id.leftName)).getText().toString().contains("ϟ"));
    assertTrue(Store.detail(p, "left").contains("上次"));
  }

  @Test
  public void badFrameCannotReplaceARealBattery() {
    byte[] frame = {4, 0, 4, 0, 4, 0, 1, 4, 1, 0, 5, 1};
    Store.directBattery(p, frame, 500);
    frame[6] = 2;
    frame[9] = 93;
    Store.directBattery(p, frame, 600);
    assertEquals(0, p.getInt("left", -1));
    assertEquals(500, Store.newest(p));
    var e = p.edit();
    assertFalse(Store.reading(p, e, "left", 102, true, 3, 650));
    assertFalse(Store.reading(p, e, "left", 80, false, 1, 55000));
    assertFalse(Store.reading(p, e, "left", 65, null, 6, 56000));
    e.commit();
    assertEquals(500, Store.newest(p));
    assertEquals("优化充电", Store.charging(p, "left"));
    e = p.edit();
    assertTrue(Store.reading(p, e, "left", 70, false, 1, 91500));
    e.commit();
    assertEquals("≈70%", Store.battery(p, "left"));
  }

  @Test
  public void missingBroadcastDoesNotClearVerifiedReading() {
    long t = System.currentTimeMillis();
    Monitor.active = true;
    var e = p.edit();
    Store.reading(p, e, "box", 0, true, 2, t - 65000);
    e.commit();
    e = p.edit();
    assertFalse(Store.reading(p, e, "box", -1, false, 1, t));
    e.commit();
    assertTrue(Store.live(p, "box"));
    assertEquals("0%", Store.battery(p, "box"));
    assertEquals(t - 65000, p.getLong("boxAt", 0));
  }

  @Test
  public void lastReadingCanNeverShowAsCurrentInAnIcon() {
    var e = p.edit();
    Store.reading(p, e, "left", 94, true, 3, 1100);
    e.commit();
    var n = StatusBattery.read(c, p, 1000, 91200);
    assertEquals(-1, n.number());
    assertTrue(n.text().contains("上次"));
    assertFalse(n.text().contains("ϟ"));
    assertEquals(R.drawable.pods_icon, n.icon(c));
    assertEquals(StatusBattery.EMPTY, StatusBattery.read(c, p, 1000, 602000));
  }

  @Test
  public void visibleScanBudgetIsSharedAcrossRapidNavigation() {
    var app = RuntimeEnvironment.getApplication();
    Shadows.shadowOf(app)
        .grantPermissions(
            android.Manifest.permission.BLUETOOTH_CONNECT,
            android.Manifest.permission.BLUETOOTH_SCAN,
            android.Manifest.permission.ACCESS_FINE_LOCATION);
    var adapter = app.getSystemService(BluetoothManager.class).getAdapter();
    Shadows.shadowOf(adapter).setState(BluetoothAdapter.STATE_ON);
    var scanner = Shadows.shadowOf(adapter.getBluetoothLeScanner());
    Radar r = new Radar(app, new Handler(Looper.getMainLooper()), adapter, d -> {}, () -> {});
    try {
      r.policy(false, true);
      assertEquals(1, scanner.getActiveScans().size());
      advance(12001);
      assertTrue(scanner.getActiveScans().isEmpty());
      r.policy(false, false);
      r.policy(false, true);
      assertEquals(1, scanner.getActiveScans().size());
      for (int i = 0; i < 8; i++) {
        r.policy(false, false);
        r.policy(false, true);
      }
      assertTrue(scanner.getActiveScans().isEmpty());
    } finally {
      r.close();
    }
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      assertTrue(Monitor.powerVisible);
      h.showPage(Home.SETTINGS);
      assertFalse(Monitor.powerVisible);
      h.showPage(Home.WIDGETS);
      assertFalse(Monitor.powerVisible);
      h.showPage(Home.PROBES);
      assertTrue(Monitor.powerVisible);
      ctrl.pause();
      assertFalse(Monitor.powerVisible);
    }
  }

  @Test
  public void diagnosticsRememberWhichSettingsScreenLedHere() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      for (int route : new int[] {Home.RULES, Home.DEVICES}) {
        Home h = ctrl.get();
        h.showPage(Home.SETTINGS);
        h.showPage(route);
        h.showPage(Home.DIAGNOSTICS);
        h.testsButton.performClick();
        ctrl.recreate();
        h = ctrl.get();
        h.goBack();
        assertEquals(Home.DIAGNOSTICS, h.page);
        h.goBack();
        assertEquals(route, h.page);
        h.goBack();
        assertEquals(Home.SETTINGS, h.page);
      }
    }
  }

  @Test
  public void bleNeedsSelectedIdentityAndNearbyPairCannotTriggerPlayback() {
    var app = RuntimeEnvironment.getApplication();
    Shadows.shadowOf(app)
        .grantPermissions(
            android.Manifest.permission.BLUETOOTH_CONNECT,
            android.Manifest.permission.BLUETOOTH_SCAN,
            android.Manifest.permission.ACCESS_FINE_LOCATION);
    var adapter = app.getSystemService(BluetoothManager.class).getAdapter();
    Shadows.shadowOf(adapter).setState(BluetoothAdapter.STATE_ON);
    String address = "11:22:33:44:55:66";
    p.edit().putString("pod", address).commit();
    Monitor.connected = Monitor.active = true;
    int[] edges = {0};
    Radar radar =
        new Radar(app, new Handler(Looper.getMainLooper()), adapter, d -> edges[0]++, () -> {});
    try {
      radar.policy(true, true);
      for (int i = 0; i < 2; i++) {
        String a = i == 0 ? "11:22:33:44:55:67" : address;
        BluetoothDevice device = org.robolectric.shadows.ShadowBluetoothDevice.newInstance(a);
        for (int index = 0; index < 4; index++) {
          byte[] raw = new byte[31];
          raw[0] = 30;
          raw[1] = -1;
          raw[2] = 76;
          raw[4] = 7;
          raw[5] = 25;
          raw[6] = 1;
          raw[7] = 0x27;
          raw[8] = 0x20;
          raw[9] = (byte) (index < 2 ? 0x2a : 0x20);
          raw[10] = (byte) 0x67;
          raw[11] = 5;
          ScanRecord record =
              ReflectionHelpers.callStaticMethod(
                  ScanRecord.class,
                  "parseFromBytes",
                  ReflectionHelpers.ClassParameter.from(byte[].class, raw));
          radar.onScanResult(
              1, new ScanResult(device, record, -36, SystemClock.elapsedRealtimeNanos()));
          advance(500);
        }
        if (i == 0) {
          assertFalse(p.contains("left"));
          assertEquals(0, edges[0]);
        } else {
          assertEquals(70, p.getInt("left", -1));
          assertEquals("≈70%", Store.battery(p, "left"));
          assertEquals(1, edges[0]);
        }
      }
    } finally {
      radar.close();
    }
  }

  @Test
  public void deDupAndCorrectionsDoNotCreateNotifications() {
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      h.feedback("one");
      h.feedback("two");
      assertEquals("two", h.message.getText().toString());
      assertEquals(View.VISIBLE, h.message.getVisibility());
      assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, h.message.getAccessibilityLiveRegion());
      advance(3000);
      assertEquals(View.GONE, h.message.getVisibility());
      h.feedback("three");
      h.showPage(Home.DUAL);
      assertEquals(View.GONE, h.message.getVisibility());
      assertNotNull(h.tabs[1].getStateListAnimator());
      assertEquals(
          0,
          c.getSystemService(android.app.NotificationManager.class)
              .getActiveNotifications()
              .length);
    }
  }

  @Test
  public void nightOverrideDoesNotEraseColorsOrIndependentWidget() {
    var cfg = new android.content.res.Configuration(c.getResources().getConfiguration());
    cfg.uiMode =
        (cfg.uiMode & ~android.content.res.Configuration.UI_MODE_NIGHT_MASK)
            | android.content.res.Configuration.UI_MODE_NIGHT_YES;
    Context night = c.createConfigurationContext(cfg);
    p.edit()
        .putBoolean("systemNight", true)
        .putBoolean("followApp", false)
        .putString("appStyle", "GLASS")
        .putInt("appColor.GLASS", 0xff553322)
        .putString("widgetStyle", "PEACH")
        .commit();
    assertTrue(Appearance.forDisplay(night, p, false).dark);
    assertTrue(Appearance.forDisplay(night, p, true).peach);
    assertEquals(0xff553322, Appearance.load(p, false).seed);
    p.edit().putBoolean("followApp", true).commit();
    assertTrue(Appearance.forDisplay(night, p, true).dark);
    assertTrue(Appearance.forDisplay(c, p, false).glass);
  }

  @Test
  public void localSettingsSurviveOpeningEveryPageAndConfigurationChange() {
    p.edit()
        .putString("peerName", "Flip6")
        .putInt("left", 33)
        .putString("appStyle", "SIMPLE")
        .putBoolean("autoOpen", false)
        .putBoolean("explicitStop", true)
        .putBoolean("switch", true)
        .putBoolean("protectPlayback", true)
        .commit();
    try (var ctrl = Robolectric.buildActivity(Home.class).setup()) {
      Home h = ctrl.get();
      for (int i = 0; i <= Home.APPEARANCE; i++) {
        h.showPage(i);
        assertEquals(i, h.page);
      }
      ctrl.recreate();
      assertEquals("Flip6", p.getString("peerName", ""));
      assertEquals(33, p.getInt("left", 0));
      assertTrue(ctrl.get().appearance.simple);
      assertTrue(p.getBoolean("explicitStop", false));
      assertTrue(p.getBoolean("protectPlayback", false));
      assertTrue(ctrl.get().homeAuto.isChecked());
      assertNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
    }
  }
}
