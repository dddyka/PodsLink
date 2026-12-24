// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.bluetooth.*;
import android.content.*;
import android.os.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** One bounded read from the selected, already paired device. */
final class StandardBattery extends BluetoothGattCallback {
  private static UUID uuid(String n) {
    return UUID.fromString("0000" + n + "-0000-1000-8000-00805f9b34fb");
  }

  final Context ctx;
  final Handler main;
  final SharedPreferences prefs;
  final ArrayDeque<BluetoothGattCharacteristic> queue = new ArrayDeque<>();
  final Runnable timeout = () -> finish("标准电量读取超时");
  BluetoothGatt gatt;
  boolean single, received;
  String part;

  StandardBattery(Context c, Handler h) {
    ctx = c;
    main = h;
    prefs = Store.of(c);
  }

  void start(BluetoothDevice device) {
    try {
      gatt =
          device.connectGatt(
              ctx,
              false,
              this,
              BluetoothDevice.TRANSPORT_AUTO,
              BluetoothDevice.PHY_LE_1M_MASK,
              main);
      if (gatt != null) {
        note("正在读取标准电量服务");
        main.postDelayed(timeout, 9000);
      } else note("标准电量服务不可用");
    } catch (RuntimeException ex) {
      finish("系统未允许标准电量读取");
    }
  }

  void note(String s) {
    prefs.edit().putString("basNote", s).apply();
  }

  @Override
  public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
    if (g != gatt) return;
    if (status != 0 || state == BluetoothProfile.STATE_DISCONNECTED) {
      finish("耳机未提供标准电量连接");
      return;
    }
    if (state == BluetoothProfile.STATE_CONNECTED) {
      try {
        if (!g.discoverServices()) finish("无法发现标准电量服务");
      } catch (RuntimeException lost) {
        finish("系统未允许标准电量读取");
      }
    }
  }

  @Override
  public void onServicesDiscovered(BluetoothGatt g, int status) {
    if (g != gatt) return;
    if (status == 0)
      for (BluetoothGattService s : g.getServices())
        if (uuid("180f").equals(s.getUuid()))
          for (BluetoothGattCharacteristic ch : s.getCharacteristics())
            if (uuid("2a19").equals(ch.getUuid())
                && (ch.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0)
              queue.add(ch);
    single = queue.size() == 1;
    next();
  }

  static String component(String label) {
    return switch (label.strip().toLowerCase(Locale.ROOT)) {
      case "left", "left earbud", "left ear", "左耳", "左", "左イヤホン", "왼쪽" -> "left";
      case "right", "right earbud", "right ear", "右耳", "右", "右イヤホン", "오른쪽" -> "right";
      case "case", "charging case", "充电盒", "充電盒", "充電ケース", "ケース", "충전 케이스" -> "box";
      default -> null;
    };
  }

  void next() {
    if (queue.isEmpty()) {
      finish(received ? "已收到标准电量" : "耳机未提供可识别的标准电量");
      return;
    }
    part = null;
    BluetoothGattDescriptor desc = queue.peek().getDescriptor(uuid("2901"));
    try {
      if (desc == null || !gatt.readDescriptor(desc)) readLevel();
    } catch (RuntimeException lost) {
      finish("系统未允许标准电量读取");
    }
  }

  void readLevel() {
    try {
      if (!gatt.readCharacteristic(queue.peek())) {
        queue.remove();
        next();
      }
    } catch (RuntimeException lost) {
      finish("系统未允许标准电量读取");
    }
  }

  @Override
  public void onDescriptorRead(
      BluetoothGatt g, BluetoothGattDescriptor d, int status, byte[] bytes) {
    if (g != gatt || queue.peek() != d.getCharacteristic()) return;
    if (status == 0) part = component(new String(bytes, StandardCharsets.UTF_8));
    readLevel();
  }

  @Override
  public void onCharacteristicRead(
      BluetoothGatt g, BluetoothGattCharacteristic c, byte[] bytes, int status) {
    if (g != gatt || queue.peek() != c) return;
    if (status == 0 && bytes.length == 1 && (bytes[0] & 255) <= 100 && (part != null || single)) {
      long now = System.currentTimeMillis();
      int level = bytes[0] & 255;
      SharedPreferences.Editor e = prefs.edit();
      if (part != null) {
        if (Store.reading(prefs, e, part, level, null, 6, now)) e.putLong("readAt", now);
      } else
        e.putBoolean("systemCached", false).putInt("systemLevel", level).putLong("systemAt", now);
      e.apply();
      received = true;
      BatteryWidget.refresh(ctx);
    }
    queue.remove();
    next();
  }

  void finish(String s) {
    note(s);
    close();
  }

  void close() {
    main.removeCallbacks(timeout);
    BluetoothGatt old = gatt;
    gatt = null;
    queue.clear();
    if (old != null)
      try {
        old.close();
      } catch (RuntimeException ignored) {
      }
  }
}
