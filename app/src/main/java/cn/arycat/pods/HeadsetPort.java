// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.bluetooth.*;
import java.io.*;
import java.lang.reflect.*;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

/**
 * Only used on the selected, paired, A2DP-connected device. No broad runtime exemptions. The
 * compatibility adapter cannot grant BLUETOOTH_CONNECT or system Bluetooth privileges.
 */
final class HeadsetPort {
  private static final int PSM = 0x1001;

  static BluetoothSocket open(BluetoothDevice device) throws Exception {
    if (device.getBondState() != BluetoothDevice.BOND_BONDED) throw new SecurityException("bond");
    BluetoothSocket s;
    try {
      s =
          (BluetoothSocket)
              BluetoothDevice.class.getMethod("createL2capSocket", int.class).invoke(device, PSM);
    } catch (NoSuchMethodException | IllegalAccessException unavailable) {
      s =
          (BluetoothSocket)
              HiddenApiBypass.invoke(BluetoothDevice.class, device, "createL2capSocket", PSM);
    }
    if (s == null) throw new IOException("socket");
    if (!device.equals(s.getRemoteDevice())
        || s.getConnectionType() != BluetoothSocket.TYPE_L2CAP) {
      s.close();
      throw new IOException("transport");
    }
    return s;
  }

  // Android can provide only an aggregate, or separately labeled cache entries. Cache is never
  // live.
  static int level(BluetoothDevice d) {
    try {
      int n = (Integer) HiddenApiBypass.invoke(BluetoothDevice.class, d, "getBatteryLevel");
      return n >= 0 && n <= 100 ? n : -1;
    } catch (Exception | LinkageError e) {
      return -1;
    }
  }

  static String metadata(BluetoothDevice d, int id) {
    if (id < 10 || id > 15) return "";
    try {
      byte[] raw = (byte[]) HiddenApiBypass.invoke(BluetoothDevice.class, d, "getMetadata", id);
      if (raw != null && raw.length <= 8)
        return new String(raw, java.nio.charset.StandardCharsets.US_ASCII).trim();
    } catch (Exception | LinkageError ignored) {
    }
    return "";
  }
}
