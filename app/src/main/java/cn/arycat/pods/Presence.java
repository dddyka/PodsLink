// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.companion.*;
import android.content.*;

public final class Presence extends CompanionDeviceService {
  static int association(Context c, String address) {
    CompanionDeviceManager m = c.getSystemService(CompanionDeviceManager.class);
    if (m == null) return -1;
    for (AssociationInfo item : m.getMyAssociations())
      if (item.getDeviceMacAddress() != null
          && item.getDeviceMacAddress().toString().equalsIgnoreCase(address)) return item.getId();
    return -1;
  }

  static void configure(Context c) {
    SharedPreferences p = Store.of(c);
    CompanionDeviceManager m = c.getSystemService(CompanionDeviceManager.class);
    if (m == null) return;
    boolean on = Restore.wanted(p);
    try {
      observe(p, m, "observation", on ? association(c, p.getString("pod", "")) : -1);
      observe(
          p,
          m,
          "peerObservation",
          on && p.getBoolean("switch", false) ? association(c, p.getString("peer", "")) : -1);
    } catch (RuntimeException ex) {
      p.edit().putString("restoreNote", "系统未接受设备出现监听，保留开机恢复").apply();
    }
  }

  private static void observe(
      SharedPreferences p, CompanionDeviceManager m, String key, int target) {
    int old = p.getInt(key, -1);
    if (old == target) return;
    if (old >= 0) {
      if (m.getMyAssociations().stream().anyMatch(i -> i.getId() == old))
        m.stopObservingDevicePresence(
            new ObservingDevicePresenceRequest.Builder().setAssociationId(old).build());
      p.edit().remove(key).apply();
    }
    if (target >= 0) {
      m.startObservingDevicePresence(
          new ObservingDevicePresenceRequest.Builder().setAssociationId(target).build());
      p.edit().putInt(key, target).apply();
    }
  }

  @Override
  public void onDevicePresenceEvent(DevicePresenceEvent event) {
    SharedPreferences p = Store.of(this);
    if (!Restore.wanted(p)
        || Monitor.active
        || (event.getAssociationId() != p.getInt("observation", -1)
            && event.getAssociationId() != p.getInt("peerObservation", -1))) return;
    if (event.getEvent() == DevicePresenceEvent.EVENT_BT_CONNECTED
        || event.getEvent() == DevicePresenceEvent.EVENT_BLE_APPEARED) Restore.start(this);
  }
}
