// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.app.NotificationManager;
import android.content.*;
import java.text.DateFormat;
import java.util.Date;

final class Store {
  static SharedPreferences of(Context c) {
    SharedPreferences p = c.getSharedPreferences("pods", Context.MODE_PRIVATE);
    if (p.contains("bridge")) p.edit().remove("bridge").apply();
    return p;
  }

  static String battery(SharedPreferences p, String key) {
    int level = p.getInt(key, -1);
    return level < 0 || level > 100
        ? "—"
        : (p.getInt(key + "Rank", 0) == 1 ? "≈" : "") + level + "%";
  }

  static final String[] PARTS = {"left", "right", "box"};

  static void storePart(
      SharedPreferences.Editor edit, String key, int level, boolean charging, long time) {
    edit.putBoolean(key + "Live", level >= 0);
    if (level >= 0)
      edit.putInt(key, level).putBoolean(key + "Charging", charging).putLong(key + "At", time);
  }

  static void directBattery(SharedPreferences prefs, byte[] frame, long now) {
    if (frame == null
        || frame.length < 7
        || frame[0] != 4
        || frame[1] != 0
        || frame[2] != 4
        || frame[3] != 0
        || frame[4] != 4
        || frame[5] != 0
        || (frame[6] & 255) > 8
        || frame.length != 7 + 5 * (frame[6] & 255)) return;
    SharedPreferences.Editor edit = prefs.edit();
    boolean received = false;
    for (int off = 7; off + 5 <= frame.length; off += 5) {
      int component = frame[off] & 255, level = frame[off + 2] & 255, status = frame[off + 3] & 255;
      String part =
          component == 4 ? "left" : component == 2 ? "right" : component == 8 ? "box" : null;
      if (part == null) continue;
      boolean present = level <= 100 && status != 4;
      Boolean charging =
          status == 1 || status == 5 ? Boolean.TRUE : status == 2 ? Boolean.FALSE : null;
      if (!reading(prefs, edit, part, present ? level : -1, charging, 3, now)) continue;
      if (present) edit.putBoolean(part + "Optimized", status == 5);
      received |= present;
    }
    if (received) edit.putLong("readAt", now);
    edit.apply();
  }

  static boolean reading(
      SharedPreferences p,
      SharedPreferences.Editor e,
      String key,
      int level,
      Boolean charge,
      int rank,
      long now) {
    if (level > 100 || now <= 0) return false;
    long age = now - p.getLong(key + "At", 0);
    int previousRank = p.getInt(key + "Rank", 0);
    if (previousRank == 5) previousRank = 0;
    if (rank == 1 && previousRank >= 2 && age >= 0 && age < 90000) return false;
    // A missing BLE slot says nothing about another source. Keep its time and validity.
    if (level < 0 && previousRank > 0 && rank != previousRank) return false;
    if (rank == 6) { // labelled GATT battery service, no charging bit
      if (previousRank == 3 && age >= 0 && age < 90000 && p.getBoolean(key + "Live", false))
        return false;
    }
    if (previousRank == 6) previousRank = 2;
    if ((previousRank == 4 ? 2 : previousRank) > (rank == 4 || rank == 6 ? 2 : rank)
        && p.getBoolean(key + "Live", false)
        && age >= 0
        && age < 45_000) return false;
    if (level < 0) {
      e.putBoolean(key + "Live", false);
      return false;
    }
    e.putInt(key, level)
        .putBoolean(key + "Live", true)
        .putLong(key + "At", now)
        .putInt(key + "Rank", rank)
        .putBoolean(key + "ChargeKnown", charge != null);
    e.remove(key + "Optimized");
    if (charge != null) e.putBoolean(key + "Charging", charge);
    return true;
  }

  static boolean live(SharedPreferences p, String key) {
    return Monitor.active
        && p.getBoolean(key + "Live", false)
        && System.currentTimeMillis() >= p.getLong(key + "At", 0)
        && System.currentTimeMillis() - p.getLong(key + "At", 0) < 90_000;
  }

  static String charging(SharedPreferences p, String key) {
    if (p.getBoolean(key + "Optimized", false)) return "优化充电";
    if (!p.getBoolean(key + "ChargeKnown", true)) return "充电状态未知";
    return p.getBoolean(key + "Charging", false) ? "充电中" : "未充电";
  }

  static String detail(SharedPreferences p, String key) {
    long at = p.getLong(key + "At", 0);
    if (at == 0) return "尚无读数";
    int source = p.getInt(key + "Rank", 1);
    String label =
        source == 6
            ? "BAS"
            : source == 5
                ? "系统缓存"
                : source == 4 ? "系统详情" : source == 3 ? "耳机直读" : source == 2 ? "加密广播" : "广播估值";
    return (live(p, key) ? "" : "上次 · ") + charging(p, key) + "\n" + label + "\n" + time(at);
  }

  static long newest(SharedPreferences p) {
    long t = 0;
    for (String part : PARTS) if (p.contains(part)) t = Math.max(t, p.getLong(part + "At", 0));
    return t;
  }

  static String time(long ms) {
    return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(ms));
  }

  static boolean playerAccess(Context c) {
    return c.getSystemService(NotificationManager.class)
        .isNotificationListenerAccessGranted(new ComponentName(c, PlayerAccess.class));
  }

  static boolean bluetoothAllowed(Context c) {
    return c.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == 0
        && c.checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN) == 0;
  }

  static void forgetReadings(SharedPreferences.Editor e) {
    for (String k : PARTS)
      e.remove(k + "Optimized")
          .remove(k + "Rank")
          .remove(k + "ChargeKnown")
          .remove(k + "At")
          .remove(k + "Charging")
          .remove(k + "Live");
    for (String k :
        new String[] {
          "lastOwner",
          "left",
          "right",
          "box",
          "readAt",
          "transferNote",
          "scanNote",
          "probeNote",
          "basNote",
          "detailNote",
          "boundBle",
          "systemCached",
          "systemLevel",
          "systemAt"
        }) e.remove(k);
  }
}
