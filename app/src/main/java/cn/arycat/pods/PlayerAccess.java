// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.service.notification.NotificationListenerService;

public final class PlayerAccess extends NotificationListenerService {
  static Runnable changed;

  @Override
  public void onListenerConnected() {
    super.onListenerConnected();
    if (!Monitor.active && changed == null) Restore.start(this);
    if (changed != null) changed.run();
  }

  @Override
  public void onListenerDisconnected() {
    super.onListenerDisconnected();
    if (changed != null) changed.run();
  }
}
