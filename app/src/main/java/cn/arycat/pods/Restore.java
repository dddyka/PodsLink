// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.content.*;

public final class Restore extends BroadcastReceiver {
  static boolean wanted(SharedPreferences p) {
    return p.getBoolean("restore", true)
        && p.getBoolean("listeningWanted", false)
        && !p.getString("pod", "").isEmpty();
  }

  public void onReceive(Context c, Intent i) {
    if (!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())
        && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) return;
    start(c);
  }

  static void start(Context c) {
    start(c, -1);
  }

  static void start(Context c, int appearance) {
    SharedPreferences p = Store.of(c);
    if (!wanted(p) || !Store.bluetoothAllowed(c)) return;
    try {
      c.startForegroundService(
          new Intent(c, Monitor.class).setAction("RESTORE").putExtra("appearance", appearance));
    } catch (IllegalStateException | SecurityException e) {
      p.edit().putString("restoreNote", "系统限制了后台恢复，请打开随听").apply();
    }
  }
}
