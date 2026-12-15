// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import static org.junit.Assert.*;

import android.appwidget.*;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import android.widget.TextView;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37)
public final class ScreenTest {
  @Test
  public void projectLicenseAndSourceOfferAreReadableOffline() {
    try (ActivityController<Home> controller = Robolectric.buildActivity(Home.class).setup()) {
      Home a = controller.get();
      a.showPage(1);
      a.showProjectLicense();
      android.app.AlertDialog dialog =
          org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
      TextView message = dialog.findViewById(android.R.id.message);
      String text = message.getText().toString();
      assertTrue(text.contains("GPL-3.0-only"));
      assertTrue(text.contains("PodsLink-0.5.2-source.zip"));
      assertTrue(text.contains("Version 3, 29 June 2007"));
      assertTrue(text.contains("END OF TERMS AND CONDITIONS"));
      dialog.dismiss();
    }
  }

  @Test
  public void settingsShowBundledLicenseOffline() {
    try (ActivityController<Home> controller = Robolectric.buildActivity(Home.class).setup()) {
      Home a = controller.get();
      a.showPage(1);
      a.showLicenses();
      android.app.AlertDialog dialog =
          org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
      TextView message = dialog.findViewById(android.R.id.message);
      String content = message.getText().toString();
      assertTrue(content.contains("Copyright (C) 2021-2025 LSPosed"));
      assertTrue(content.contains("END OF TERMS AND CONDITIONS"));
      dialog.dismiss();
    }
  }

  @Test
  public void homeStartsWithUnknownReadingsAndNoModeControls() {
    try (ActivityController<Home> controller = Robolectric.buildActivity(Home.class).setup()) {
      Home a = controller.get();
      assertEquals("—", a.levels[0].getText().toString());
      assertEquals("尚无读数", a.details[2].getText().toString());
      assertFalse(a.modeButtons[0].isEnabled());
      assertTrue(a.power.isEnabled());
    }
  }

  @Test
  public void missingCaseReportPreservesItsOwnValueAndTime() {
    try (ActivityController<Home> controller = Robolectric.buildActivity(Home.class).setup()) {
      Home a = controller.get();
      SharedPreferences p = Store.of(a);
      long old = System.currentTimeMillis() - 3_600_000;
      SharedPreferences.Editor e = p.edit();
      Store.storePart(e, "box", 40, true, old);
      e.commit();
      e = p.edit();
      Store.storePart(e, "box", -1, false, System.currentTimeMillis());
      Store.storePart(e, "left", 90, false, System.currentTimeMillis());
      e.commit();
      a.render();
      assertEquals("40%", a.levels[2].getText().toString());
      assertEquals(old, p.getLong("boxAt", 0));
      assertTrue(a.details[2].getText().toString().contains("上次 · 充电中"));
      assertTrue(a.details[2].getText().toString().contains(Store.time(old)));
    }
  }

  @Test
  public void mediaTransportOnlyResumesTheOwnedPause() {
    try (ActivityController<Home> activity = Robolectric.buildActivity(Home.class).setup()) {
      Home a = activity.get();
      android.media.session.MediaSession session =
          new android.media.session.MediaSession(a, "pods-test");
      android.media.session.MediaController c = session.getController();
      org.robolectric.shadows.ShadowMediaController sc = Shadows.shadowOf(c);
      sc.setPlaybackInfo(
          org.robolectric.shadows.PlaybackInfoBuilder.newBuilder()
              .setVolumeType(1)
              .setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(1).build())
              .build());
      android.media.session.PlaybackState.Builder b =
          new android.media.session.PlaybackState.Builder()
              .setActions(
                  android.media.session.PlaybackState.ACTION_PLAY
                      | android.media.session.PlaybackState.ACTION_PAUSE);
      android.media.session.PlaybackState playing = b.setState(3, 5, 1).build();
      android.media.session.PlaybackState paused = b.setState(2, 5, 0).build();
      sc.setPlaybackState(paused);
      Players players =
          new Players(a, new android.os.Handler(android.os.Looper.getMainLooper()), source -> {});
      Shadows.shadowOf(players.manager).addController(c);
      players.enabled(true);
      try {
        assertFalse(players.pauseWear());
        players.resumeWear();
        assertNotEquals(
            android.media.session.PlaybackState.ACTION_PLAY,
            Shadows.shadowOf(c.getTransportControls()).getLastPerformedAction());
        sc.setPlaybackState(playing);
        assertTrue(players.pauseWear());
        assertEquals(
            android.media.session.PlaybackState.ACTION_PAUSE,
            Shadows.shadowOf(c.getTransportControls()).getLastPerformedAction());
        sc.executeOnPlaybackStateChanged(paused);
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        players.resumeWear();
        assertEquals(
            android.media.session.PlaybackState.ACTION_PLAY,
            Shadows.shadowOf(c.getTransportControls()).getLastPerformedAction());
      } finally {
        players.close();
        session.release();
      }
    }
  }

  @Test
  public void startupConnectUsesTheSelectedHeadsetAndRespectsOptOut() {
    android.app.Application app = RuntimeEnvironment.getApplication();
    org.robolectric.shadows.ShadowApplication shadow = Shadows.shadowOf(app);
    shadow.grantPermissions(
        android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.BLUETOOTH_SCAN);
    Store.of(app)
        .edit()
        .putString("pod", "11:22:33:44:55:66")
        .putBoolean("notified", true)
        .commit();
    try (ActivityController<Home> c = Robolectric.buildActivity(Home.class).setup()) {
      android.content.Intent start = shadow.getNextStartedService();
      assertNotNull(start);
      assertEquals("OPEN", start.getAction());
      assertEquals(Monitor.class.getName(), start.getComponent().getClassName());
      Store.of(app).edit().putBoolean("autoOpen", false).commit();
      c.pause().stop().restart().start().resume();
      assertNull(shadow.getNextStartedService());
    }
  }

  @Test
  public void modeDisplayRequiresAConfirmedModeAndKeysCanBeEnteredIndependently() {
    try (ActivityController<Home> c = Robolectric.buildActivity(Home.class).setup()) {
      Home a = c.get();
      Store.of(a).edit().putString("pod", "11:22:33:44:55:66").commit();
      try {
        Monitor.connected = true;
        Monitor.modeAvailable = true;
        a.render();
        assertTrue(a.modeButtons[0].isEnabled());
        assertEquals("降噪", a.modeButtons[0].getText());
        Monitor.confirmedMode = 3;
        a.render();
        assertTrue(a.modeButtons[1].getText().toString().contains("✓"));
        assertTrue(a.manualKeys.performClick());
        android.app.AlertDialog dialog =
            org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog.isShowing());
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        assertTrue(dialog.isShowing());
      } finally {
        Monitor.connected = false;
        Monitor.modeAvailable = false;
        Monitor.confirmedMode = 0;
      }
    }
  }

  @Test
  public void directReadingsWinOverCoarseBroadcastAndMissingPartsKeepThePreviousTime() {
    try (ActivityController<Home> c = Robolectric.buildActivity(Home.class).setup()) {
      SharedPreferences p = Store.of(c.get());
      long t = System.currentTimeMillis();
      byte[] packet = {4, 0, 4, 0, 4, 0, 3, 4, 1, 78, 2, 0, 2, 1, 63, 1, 0, 8, 1, 81, 5, 0};
      Store.directBattery(p, packet, t);
      assertEquals(78, p.getInt("left", -1));
      assertEquals(63, p.getInt("right", -1));
      assertEquals("优化充电", Store.charging(p, "box"));
      SharedPreferences.Editor e = p.edit();
      Store.reading(p, e, "left", 80, false, 1, t + 1000);
      e.apply();
      assertEquals(t, p.getLong("leftAt", 0));
      assertEquals(78, p.getInt("left", -1));
      packet[19] = (byte) 255;
      packet[20] = 4;
      Store.directBattery(p, packet, t + 3000);
      assertEquals(t, p.getLong("boxAt", 0));
      assertFalse(p.getBoolean("boxLive", true));
      assertEquals(81, p.getInt("box", -1));
      c.get().render();
      assertTrue(c.get().details[2].getText().toString().contains("上次"));
      assertTrue(c.get().details[0].getText().toString().contains("耳机直读"));
    }
  }

  @Test
  public void widgetLayoutsInflateWithAllThreeReadings() {
    try (ActivityController<Home> controller = Robolectric.buildActivity(Home.class).setup()) {
      Home a = controller.get();
      SharedPreferences.Editor e = Store.of(a).edit();
      for (String k : Store.PARTS) Store.storePart(e, k, 60, true, 10000);
      e.commit();
      for (int id : new int[] {R.layout.widget_stack, R.layout.widget_wide, R.layout.widget_rows}) {
        RemoteViews views = BatteryWidget.view(a, id);
        View v = views.apply(a, new FrameLayout(a));
        for (int cell : new int[] {R.id.left, R.id.right, R.id.box})
          assertTrue(((TextView) v.findViewById(cell)).getText().toString().contains("60%"));
        assertFalse(((TextView) v.findViewById(R.id.boxTime)).getText().toString().isEmpty());
      }
    }
  }

  @Test
  public void advancedControlsStayBehindNavigationAndThemePersists() {
    try (ActivityController<Home> c = Robolectric.buildActivity(Home.class).setup()) {
      Home a = c.get();
      assertEquals("随听 Pods", a.title.getText());
      assertFalse(a.podButton.isShown());
      a.nav.performClick();
      assertTrue(a.podButton.isShown());
      assertFalse(a.manualKeys.isShown());
      a.showPage(2);
      assertTrue(a.manualKeys.isShown());
      a.nav.performClick();
      assertEquals(1, a.page);
      Store.of(a).edit().putInt("appColor", 0xffaa4400).commit();
      a.buildScreen();
      assertEquals(1, a.page);
      assertEquals(0xffaa4400, a.accent);
      assertFalse(a.manualKeys.isShown());
      a.nav.performClick();
      assertTrue(a.modeButtons[0].isShown());
      a.showPage(2);
      a.back.onBackInvoked();
      assertEquals(0, a.page);
    }
  }

  @Test
  public void widgetsUseTheirOwnColourAndReadableForeground() {
    try (ActivityController<Home> c = Robolectric.buildActivity(Home.class).setup()) {
      Home a = c.get();
      Store.of(a).edit().putInt("widgetColor", 0xffffffaa).putInt("appColor", 0xff314567).commit();
      for (int layout :
          new int[] {R.layout.widget_rows, R.layout.widget_stack, R.layout.widget_wide}) {
        View view = BatteryWidget.view(a, layout).apply(a, new FrameLayout(a));
        assertEquals(0xffffffaa, view.getBackgroundTintList().getDefaultColor());
        assertEquals(
            android.graphics.Color.BLACK,
            ((TextView) view.findViewById(R.id.box)).getCurrentTextColor());
      }
      assertEquals(android.graphics.Color.WHITE, Palette.ink(0xff000033));
      a.pick(true);
      assertTrue(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().isShowing());
    }
  }

  @Test
  public void restoreHonoursExplicitStopAndOptOut() {
    android.app.Application a = RuntimeEnvironment.getApplication();
    SharedPreferences p = Store.of(a);
    p.edit().putString("pod", "11:22:33:44:55:66").putBoolean("listeningWanted", true).commit();
    assertTrue(Restore.wanted(p));
    p.edit().putBoolean("restore", false).commit();
    assertFalse(Restore.wanted(p));
    p.edit().putBoolean("restore", true).commit();
    Monitor.markStopped(a);
    assertTrue(p.getBoolean("explicitStop", false));
    assertFalse(Restore.wanted(p));
    org.robolectric.shadows.ShadowApplication shadow = Shadows.shadowOf(a);
    shadow.grantPermissions(
        android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_CONNECT);
    new Restore()
        .onReceive(a, new android.content.Intent(android.content.Intent.ACTION_BOOT_COMPLETED));
    assertNull(shadow.getNextStartedService());
    p.edit().putBoolean("listeningWanted", true).commit();
    new Restore()
        .onReceive(a, new android.content.Intent(android.content.Intent.ACTION_BOOT_COMPLETED));
    assertEquals("RESTORE", shadow.getNextStartedService().getAction());
  }

  @Test
  public void genericBatteryIsNotAssignedToAnEar() {
    assertNull(StandardBattery.component("Battery level"));
    assertEquals("box", StandardBattery.component("Charging Case"));
    assertEquals(70, Monitor.appleHandsfreeLevel(new Object[] {2, 2, 0, 1, 6}));
    assertEquals(-1, Monitor.appleHandsfreeLevel(new Object[] {1, 1, 13}));
    assertEquals(-1, Monitor.appleHandsfreeLevel(new Object[] {2, 1, 9}));
  }

  @Test
  public void obsoleteRoutingPreferenceIsRemovedWithoutResettingTheUser() {
    android.app.Application app = RuntimeEnvironment.getApplication();
    SharedPreferences p = Store.of(app);
    p.edit().putBoolean("bridge", true).putBoolean("switch", true).putInt("appColor", 22).commit();
    assertFalse(Store.of(app).contains("bridge"));
    assertTrue(p.getBoolean("switch", false));
    assertEquals(22, p.getInt("appColor", 0));
  }

  @Test
  public void detailReaderRequiresSelectedDeviceAndNeverActsOnDeviceLists() {
    assertFalse(SystemDetail.selectedPage(true, true, true, true, true, true, 2));
    assertFalse(SystemDetail.selectedPage(false, true, false, false, true, true, 2));
    assertFalse(SystemDetail.selectedPage(false, true, false, true, false, true, 1));
    assertTrue(SystemDetail.selectedPage(false, true, false, true, true, false, 1));
    assertTrue(SystemDetail.selectedPage(false, true, false, true, false, true, 2));
    assertFalse(SystemDetail.selectedPage(false, false, true, true, true, true, 2));
  }

  @Test
  public void systemPageAndDirectReadingsRetainCorrectProvenance() {
    SharedPreferences p = Store.of(RuntimeEnvironment.getApplication());
    SharedPreferences.Editor e = p.edit();
    long now = System.currentTimeMillis();
    Store.reading(p, e, "left", 53, null, 4, now);
    e.commit();
    assertTrue(Store.detail(p, "left").contains("系统详情"));
    e = p.edit();
    Store.reading(p, e, "left", 61, true, 3, now + 5);
    e.commit();
    e = p.edit();
    Store.reading(p, e, "left", 50, null, 4, now + 15);
    e.commit();
    assertEquals(61, p.getInt("left", -1));
    assertTrue(Store.detail(p, "left").contains("耳机直读"));
  }

  @Test
  public void idleRadarStartsNoScanAndArmsNoTimer() {
    android.app.Application a = RuntimeEnvironment.getApplication();
    android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    Radar radar = new Radar(a, h, null, i -> {}, () -> {});
    radar.start();
    assertNull(radar.scanner);
    assertFalse(h.hasCallbacks(radar.retry));
    assertFalse(h.hasCallbacks(radar.endBurst));
    radar.close();
  }

  @Test
  public void lossOfMediaSessionAccessKeepsAudioFallback() {
    Players p =
        new Players(
            RuntimeEnvironment.getApplication(),
            new android.os.Handler(android.os.Looper.getMainLooper()),
            live -> {});
    p.enabled(false);
    assertTrue(p.audioEventsOn);
    p.enabled(false);
    assertTrue(p.audioEventsOn);
    p.close();
    assertFalse(p.audioEventsOn);
  }

  @Test
  public void cachedPartsAreMarkedAndCannotReplaceDirectTelemetry() {
    SharedPreferences p = Store.of(RuntimeEnvironment.getApplication());
    long t = System.currentTimeMillis();
    PowerReader.cached(p, 73, new String[] {"86", "127", "0", "1", "true", "0"}, t);
    assertEquals(73, p.getInt("systemLevel", -1));
    assertEquals(86, p.getInt("left", -1));
    assertEquals(0, p.getInt("box", -1));
    assertFalse(p.contains("right"));
    assertTrue(Store.detail(p, "left").contains("系统缓存"));
    assertFalse(Store.live(p, "left"));
    Store.directBattery(p, new byte[] {4, 0, 4, 0, 4, 0, 1, 4, 1, 72, 2, 1}, t + 10);
    PowerReader.cached(p, -1, new String[] {"8", "", "", "0", "", ""}, t + 500);
    assertEquals(72, p.getInt("left", -1));
    assertEquals(3, p.getInt("leftRank", -1));
  }

  @Test
  public void modeTapQueuesACommandInThisAppWithNoOtherService() {
    android.app.Application app = RuntimeEnvironment.getApplication();
    var env = Shadows.shadowOf(app);
    env.grantPermissions(
        android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.BLUETOOTH_SCAN);
    Store.of(app)
        .edit()
        .putBoolean("autoOpen", false)
        .putString("pod", "01:02:03:04:05:06")
        .commit();
    try (ActivityController<Home> c = Robolectric.buildActivity(Home.class).setup()) {
      Monitor.connected = true;
      Monitor.modeAvailable = false;
      Home a = c.get();
      a.render();
      for (int mode = 2; mode <= 4; mode++) {
        assertTrue(a.modeButtons[mode - 2].isEnabled());
        a.modeButtons[mode - 2].performClick();
        android.content.Intent start = env.getNextStartedService();
        assertNotNull(start);
        assertEquals("MODE", start.getAction());
        assertEquals(Monitor.class.getName(), start.getComponent().getClassName());
        assertEquals(mode, start.getIntExtra("mode", -1));
        assertFalse(a.modeButtons[mode - 2].getText().toString().contains("✓"));
      }
    } finally {
      Monitor.connected = false;
      Monitor.modeAvailable = false;
    }
  }

  private static android.bluetooth.BluetoothDevice paired(String address) {
    android.bluetooth.BluetoothDevice d =
        org.robolectric.shadows.ShadowBluetoothDevice.newInstance(address);
    Shadows.shadowOf(d).setBondState(android.bluetooth.BluetoothDevice.BOND_BONDED);
    return d;
  }

  private static void await(java.util.function.BooleanSupplier test) throws Exception {
    long end = System.nanoTime() + 4_000_000_000L;
    while (!test.getAsBoolean() && System.nanoTime() < end) {
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
      Thread.sleep(10);
    }
    assertTrue(test.getAsBoolean());
  }

  @Test
  public void oneSocketCarriesBothDirectionsAndSelfCheckWithoutTakingOver() throws Exception {
    android.app.Application app = RuntimeEnvironment.getApplication();
    Shadows.shadowOf(app)
        .grantPermissions(
            android.Manifest.permission.BLUETOOTH_CONNECT,
            android.Manifest.permission.BLUETOOTH_SCAN);
    var main = new android.os.Handler(android.os.Looper.getMainLooper());
    String mac = "11:22:33:44:55:66";
    var d1 = paired("10:11:22:33:44:55");
    var d2 = paired("20:11:22:33:44:55");
    var s1 =
        org.robolectric.shadow.api.Shadow.newInstanceOf(android.bluetooth.BluetoothSocket.class);
    var s2 =
        org.robolectric.shadow.api.Shadow.newInstanceOf(android.bluetooth.BluetoothSocket.class);
    // Framework model leaves the API 37 remote-address field unset on outgoing test sockets.
    org.robolectric.util.ReflectionHelpers.setField(s1, "mRemoteDevice", java.util.Optional.of(d2));
    org.robolectric.util.ReflectionHelpers.setField(s2, "mRemoteDevice", java.util.Optional.of(d1));
    org.robolectric.shadows.ShadowBluetoothSocket a = org.robolectric.shadow.api.Shadow.extract(s1);
    org.robolectric.shadows.ShadowBluetoothSocket b = org.robolectric.shadow.api.Shadow.extract(s2);
    a.setOutputStream(b.getInputStreamFeeder());
    b.setOutputStream(a.getInputStreamFeeder());
    String[] statuses = {"", ""};
    int[] requests = {0, 0}, responses = {0, 0}, receipts = {0, 0};
    Peer x =
        new Peer(
            null,
            d2.getAddress(),
            mac,
            main,
            (address, idle, reply) -> {
              requests[0]++;
              reply.accept(6);
            },
            address -> true,
            () -> () -> {},
            success -> receipts[0] = success ? 1 : 2,
            () -> 7,
            msg -> statuses[0] = msg);
    Peer y =
        new Peer(
            null,
            d1.getAddress(),
            mac,
            main,
            (address, idle, reply) -> {
              requests[1]++;
              reply.accept(6);
            },
            address -> true,
            () -> () -> {},
            success -> receipts[1] = success ? 1 : 2,
            () -> 3,
            msg -> statuses[1] = msg);
    var threads = java.util.concurrent.Executors.newFixedThreadPool(2);
    try {
      assertEquals(d2, s1.getRemoteDevice());
      assertEquals(d1, s2.getRemoteDevice());
      threads.execute(() -> x.runSocket(s1, true));
      threads.execute(() -> y.runSocket(s2, false));
      await(() -> statuses[0].contains("就绪") && statuses[1].contains("就绪"));
      x.check();
      await(() -> statuses[0].contains("同一副耳机"));
      assertArrayEquals(new int[] {0, 0}, requests);
      y.request(mac, reply -> responses[1] = reply);
      await(() -> responses[1] == 6);
      y.finish(true);
      await(() -> receipts[0] == 1);
      x.request(mac, reply -> responses[0] = reply);
      await(() -> responses[0] == 6);
      x.finish(false);
      await(() -> receipts[1] == 2);
      assertArrayEquals(new int[] {1, 1}, requests);
      x.requestWhile(mac, () -> false, reply -> responses[0] = reply);
      assertEquals(Handoff.Link.BUSY, responses[0]);
      x.offer(mac, reply -> responses[0] = reply);
      await(() -> responses[0] == 1);
      assertArrayEquals(new int[] {1, 1}, requests);
    } finally {
      x.close();
      y.close();
      a.getInputStreamFeeder().close();
      b.getInputStreamFeeder().close();
      threads.shutdownNow();
      threads.awaitTermination(1, java.util.concurrent.TimeUnit.SECONDS);
    }
  }

  @Test
  public void realChannelUsesSubscriptionThenOnlyEchoConfirmsMode() throws Exception {
    android.app.Application app = RuntimeEnvironment.getApplication();
    Shadows.shadowOf(app)
        .grantPermissions(
            android.Manifest.permission.BLUETOOTH_CONNECT,
            android.Manifest.permission.BLUETOOTH_SCAN);
    var dev = paired("11:22:33:44:55:66");
    var s = dev.createRfcommSocketToServiceRecord(java.util.UUID.randomUUID());
    org.robolectric.shadows.ShadowBluetoothSocket sim =
        org.robolectric.shadow.api.Shadow.extract(s);
    var h = new android.os.Handler(android.os.Looper.getMainLooper());
    java.util.List<byte[]> packets = new java.util.ArrayList<>();
    var c =
        new ModeChannel(
            dev,
            h,
            new ModeChannel.Update() {
              public void packet(byte[] frame) {
                packets.add(frame);
              }

              public void show(boolean ok, String msg) {}
            },
            d -> s);
    var sink = sim.getOutputStreamSink();
    try {
      c.start();
      await(
          () -> {
            try {
              return sink.available() >= 16;
            } catch (Exception e) {
              return false;
            }
          });
      assertArrayEquals(ListenMode.HELLO, sink.readNBytes(16));
      var response = sim.getInputStreamFeeder();
      byte[] reply = new byte[18];
      reply[0] = reply[6] = 1;
      reply[2] = 4;
      reply[8] = 2;
      response.write(reply);
      response.flush();
      await(
          () -> {
            try {
              return sink.available() >= 46;
            } catch (Exception e) {
              return false;
            }
          });
      assertArrayEquals(ListenMode.FEATURES, sink.readNBytes(14));
      assertArrayEquals(ListenMode.SUBSCRIBE, sink.readNBytes(10));
      assertArrayEquals(ListenMode.HOST, sink.readNBytes(14));
      assertArrayEquals(Packets.REQUEST_KEYS, sink.readNBytes(8));
      assertTrue("successful handshake enables modes without any battery notification", c.usable);
      assertTrue(packets.isEmpty());
      byte[] battery = {4, 0, 4, 0, 4, 0, 3, 4, 1, 91, 5, 1, 2, 1, 72, 5, 1, 8, 1, 33, 1, 1};

      c.set(3);
      await(
          () -> {
            try {
              return sink.available() >= 11;
            } catch (Exception e) {
              return false;
            }
          });
      assertArrayEquals(ListenMode.command(3), sink.readNBytes(11));
      assertEquals(3, c.waiting);
      response.write(battery);
      response.flush();
      await(() -> packets.size() == 1);
      assertArrayEquals(battery, packets.get(0));
      assertEquals(3, c.waiting);
      response.write(ListenMode.command(2));
      response.flush();
      await(() -> packets.size() == 2);
      assertEquals(3, c.waiting);
      response.write(ListenMode.command(3));
      response.flush();
      await(() -> packets.size() == 3);
      assertEquals(0, c.waiting);
    } finally {
      c.close();
      sim.getInputStreamFeeder().close();
    }
  }

  @Test
  public void staleReadingsDoNotSuppressBackgroundSupplementOnReconnection() {
    var app = RuntimeEnvironment.getApplication();
    var main = new android.os.Handler(android.os.Looper.getMainLooper());
    var p = Store.of(app);
    var edit = p.edit().putLong("readAt", System.currentTimeMillis() - 3600000);
    for (String key : Store.PARTS)
      Store.storePart(edit, key, 78, false, System.currentTimeMillis() - 3600000);
    edit.commit();
    final int[] calls = {0};
    Radar radar = new Radar(app, main, null, n -> {}, () -> {});
    PowerReader power = new PowerReader(app, main, radar, () -> calls[0]++);
    try {
      org.robolectric.util.ReflectionHelpers.setField(
          power, "current", paired("01:02:03:04:05:06"));
      org.robolectric.util.ReflectionHelpers.setField(
          power, "attachedAt", System.currentTimeMillis());
      org.robolectric.util.ReflectionHelpers.setField(
          power, "lastBas", android.os.SystemClock.elapsedRealtime());
      power.supplement();
      power.supplement();
      assertEquals(1, calls[0]);
      power.detach();
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMinutes(1));
      assertEquals(1, calls[0]);
      assertEquals(78, p.getInt("left", -1));
      assertFalse(p.getBoolean("leftLive", true));
    } finally {
      power.close();
      radar.close();
    }
  }
}
