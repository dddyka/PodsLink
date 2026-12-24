// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.bluetooth.*;
import android.content.*;
import android.os.*;
import java.util.concurrent.*;

/** Battery sources have their own lifetime. No peer, mode or media permissions are sampled here. */
final class PowerReader implements AutoCloseable {
  final Context context;
  final Handler main;
  final SharedPreferences p;
  final Radar radar;
  private final Runnable refreshDirect;
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private final Runnable delayed = this::supplement;
  private StandardBattery bas;
  private BluetoothDevice current;
  private long generation, attachedAt;
  private long lastAuto = -60000, lastBas = -60000;
  private boolean closed;
  private byte[] lastPacket;
  private long lastDirect, lastManual = -60000;

  private void refresh() {
    if (!closed) {
      BatteryWidget.refresh(context);
      Monitor.redraw();
    }
  }

  PowerReader(Context c, Handler handler, Radar r, Runnable refreshDirect) {
    this.refreshDirect = refreshDirect;
    context = c;
    main = handler;
    p = Store.of(c);
    radar = r;
  }

  void attach(BluetoothDevice d) {
    if (closed || d.equals(current)) return;
    detach();
    current = d;
    attachedAt = System.currentTimeMillis();
    p.edit().putString("basNote", "等待本次连接的电量").apply();
    snapshot();
    main.postDelayed(delayed, 2200);
  }

  void detach() {
    main.removeCallbacks(delayed);

    lastPacket = null;
    generation++;
    if (bas != null) {
      bas.close();
      bas = null;
    }
    if (current != null) {
      SharedPreferences.Editor edit = p.edit();
      for (String key : Store.PARTS) edit.putBoolean(key + "Live", false);
      edit.apply();
      refresh();
    }
    current = null;
  }

  void directRequest() {
    if (closed || current == null) return;
    long t = SystemClock.elapsedRealtime();
    if (t - lastManual < 1800) return;
    lastManual = t;
    lastPacket = null;
    snapshot();
  }

  void snapshot() {
    BluetoothDevice dev = current;
    if (dev == null || closed) return;
    long token = generation;
    long requested = System.currentTimeMillis();
    io.execute(
        () -> {
          int total = HeadsetPort.level(dev);
          String[] fields = new String[6];
          for (int i = 0; i < 6; i++) fields[i] = HeadsetPort.metadata(dev, 10 + i);
          main.post(
              () -> {
                if (closed
                    || token != generation
                    || !dev.getAddress().equals(p.getString("pod", ""))) return;
                cached(p, total, fields, requested);
                refresh();
              });
        });
  }

  static void cached(SharedPreferences p, int total, String[] fields, long time) {
    SharedPreferences.Editor e = p.edit();
    if (total >= 0 && total <= 100 && !p.contains("systemLevel"))
      e.putInt("systemLevel", total).putLong("systemAt", time).putBoolean("systemCached", true);
    else if (total >= 0
        && total <= 100
        && p.getBoolean("systemCached", false)
        && total != p.getInt("systemLevel", -1)
        && time > p.getLong("systemAt", 0))
      e.putInt("systemLevel", total).putLong("systemAt", time);
    for (int i = 0; i < 3; i++) {
      String key = Store.PARTS[i];
      if (!fields[i].matches("[0-9]{1,3}")) continue;
      int level = Integer.parseInt(fields[i]);
      if (level > 100 || p.getLong(key + "At", 0) >= time || p.getBoolean(key + "Live", false))
        continue;
      if (p.getInt(key + "Rank", -1) != 5 && p.contains(key)) continue;
      String flag = fields[3 + i];
      Boolean charging =
          "true".equalsIgnoreCase(flag) || "1".equals(flag)
              ? Boolean.TRUE
              : "false".equalsIgnoreCase(flag) || "0".equals(flag) ? Boolean.FALSE : null;
      if (p.getInt(key + "Rank", -1) == 5
          && p.getInt(key, -1) == level
          && (charging != null) == p.getBoolean(key + "ChargeKnown", true)
          && (charging == null || p.getBoolean(key + "Charging", false) == charging)) continue;
      Store.reading(p, e, key, level, charging, 5, time);
      e.putBoolean(key + "Live", false);
    }
    e.apply();
  }

  private boolean fresh(String key) {
    long at = p.getLong(key + "At", 0);
    long age = System.currentTimeMillis() - at;
    return at >= attachedAt && age >= 0 && age < 90000 && p.getBoolean(key + "Live", false);
  }

  void foreground() {
    if (current != null
        && (!fresh("left") || !fresh("right") || !fresh("box"))
        && !main.hasCallbacks(delayed)) main.postDelayed(delayed, 450);
  }

  void direct(byte[] packet) {
    if (closed || current == null) return;
    long now = SystemClock.elapsedRealtime();
    if (now - lastDirect < 30_000 && java.util.Arrays.equals(lastPacket, packet)) return;
    lastPacket = packet.clone();
    lastDirect = now;
    Store.directBattery(p, packet, System.currentTimeMillis());
    if (fresh("left") || fresh("right")) {
      if (bas != null) {
        bas.close();
        bas = null;
      }
      p.edit().putString("basNote", "已收到本次连接的耳机分项电量").apply();
    }
    refresh();
  }

  void supplement() {
    if (current == null || closed) return;
    if (fresh("left") && fresh("right") && (fresh("box") || Monitor.uiChanged == null)) return;
    request(false);
  }

  void request(boolean manual) {
    if (closed) return;
    long now = SystemClock.elapsedRealtime();
    if (manual && now - lastManual < 1800) return;
    if (manual) lastManual = now;
    if (!manual && now - lastAuto < 45000) {
      if (!fresh("left") && !fresh("right") && !main.hasCallbacks(delayed))
        main.postDelayed(delayed, 45010 - (now - lastAuto));
      return;
    }
    lastAuto = now;
    if (manual) {
      lastPacket = null;
      snapshot();
    } else if (!fresh("left") || !fresh("right")) refreshDirect.run();
    if (context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == 0
        && context.getSystemService(android.location.LocationManager.class).isLocationEnabled())
      radar.probe(manual);
    else p.edit().putString("probeNote", "蓝牙广播补读需要精确位置权限并开启系统定位").apply();
    if (current == null || now - lastBas < 45000 || fresh("left") && fresh("right")) return;
    lastBas = now;
    if (bas != null) bas.close();
    bas = new StandardBattery(context, main);
    bas.start(current);
  }

  public void close() {
    closed = true;
    detach();

    io.shutdownNow();
  }
}
