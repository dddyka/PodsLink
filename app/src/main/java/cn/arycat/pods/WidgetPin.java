// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.*;
import android.os.SystemClock;
import java.util.*;

/** A positive return from requestPinAppWidget means dispatched, never installed. */
public final class WidgetPin extends BroadcastReceiver {
  static final int NONE = 0, WAIT = 1, ADDED = 2, MANUAL = 3, UNKNOWN = 4;
  static final long TIMEOUT = 12_000;
  static final String DELAY = "pinWaitMs";
  static final int MI_TIMEOUT = 4_500;

  static long timeout(SharedPreferences p) {
    return p.getInt(DELAY, (int) TIMEOUT);
  }

  // Always recheck against the original baseline, even after returning from the permission screen.
  static long nextCheck(SharedPreferences p, long t) {
    long age = t - p.getLong(AT, t);
    long limit = timeout(p);
    for (long point : new long[] {400, 1350, 3000, limit}) if (age < point) return point - age;
    return 1;
  }

  static final String ACTION = "cn.arycat.pods.WIDGET_PINNED";
  static final String KEY = "pinState";
  static final String TOKEN = "pinToken";
  static final String INDEX = "pinPreset";
  static final String PRIOR = "pinPrior";
  static final String AT = "pinTime";

  static long now() {
    return SystemClock.elapsedRealtime();
  }

  static boolean supported(Context c) {
    try {
      return c.getSystemService(AppWidgetManager.class).isRequestPinAppWidgetSupported();
    } catch (RuntimeException unavailable) {
      return false;
    }
  }

  static int state(SharedPreferences p, long t) {
    long age = t - p.getLong(AT, -1);
    int state = p.getInt(KEY, NONE);
    if (age < 0 || age > 120_000) return NONE;
    if (state == WAIT && age >= timeout(p)) return UNKNOWN;
    return state;
  }

  static void begin(SharedPreferences p, int index, int[] previous, String token, long t) {
    Set<String> known = new HashSet<>();
    for (int id : previous) known.add(Integer.toString(id));
    p.edit()
        .putInt(INDEX, index)
        .putString(TOKEN, token)
        .putStringSet(PRIOR, known)
        .putLong(AT, t)
        .putInt(DELAY, LauncherAccess.xiaomi() ? MI_TIMEOUT : (int) TIMEOUT)
        .putInt(KEY, WAIT)
        .apply();
  }

  private static void manual(SharedPreferences p, int index) {
    p.edit()
        .putLong(AT, now())
        .putInt(INDEX, index)
        .remove(PRIOR)
        .remove(TOKEN)
        .putInt(KEY, MANUAL)
        .apply();
  }

  static boolean pending(SharedPreferences p) {
    int s = state(p, now());
    return s == WAIT || s == UNKNOWN;
  }

  static void request(Home h, int index) {
    SharedPreferences p = h.prefs;
    if (index < 0 || index >= BatteryWidget.PRESETS.length || !h.resumed) return;
    int before = state(p, now());
    if (before == WAIT) return;
    boolean minimalRetry =
        LauncherAccess.xiaomi()
            && (before == UNKNOWN || before == MANUAL)
            && p.getInt(INDEX, -1) == index;
    if (before == UNKNOWN) {
      reconcile(h);
      if (state(p, now()) == ADDED && p.getInt(INDEX, -1) == index) return;
    }
    if (before == ADDED && p.getInt(INDEX, -1) == index && now() - p.getLong(AT, 0) < 1000) return;
    h.permissionPreset = -1;
    var spec = BatteryWidget.PRESETS[index];
    if (!supported(h)) {
      manual(p, index);
      return;
    }
    try {
      AppWidgetManager m = h.getSystemService(AppWidgetManager.class);
      var provider = spec.name(h);
      String token = UUID.randomUUID().toString();
      begin(p, index, m.getAppWidgetIds(provider), token, now());
      if (minimalRetry) {
        // A second tap after silence uses only the component. onUpdate and app-widget IDs still
        // confirm installation even on launchers that never deliver a PendingIntent.
        if (!m.requestPinAppWidget(provider, null, null)
            && state(p, now()) != ADDED
            && !verify(p, index, m.getAppWidgetIds(provider), now())) manual(p, index);
        return;
      }
      Intent result = new Intent(h, WidgetPin.class).setAction(ACTION).setIdentifier(token);
      // The immutable callback only wakes verification. Read installed ids from the system.
      PendingIntent callback =
          PendingIntent.getBroadcast(
              h, 0, result, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT);
      // All 16 providers define previewLayout. Keep the IPC small and let the launcher
      // inflate its own preview instead of sending a RemoteViews with bitmaps and tap intents.
      // Only retry a synchronous rejection. Silence after true never triggers a second pin.
      boolean sent;
      try {
        sent = m.requestPinAppWidget(provider, null, callback);
      } catch (IllegalArgumentException | android.os.BadParcelableException incompatible) {
        sent = false;
      }
      if (!sent
          && state(p, now()) != ADDED
          && !verify(p, index, m.getAppWidgetIds(provider), now())) {
        callback.cancel();
        sent = m.requestPinAppWidget(provider, android.os.Bundle.EMPTY, null);
      }
      if (!sent && state(p, now()) != ADDED) {
        manual(p, index);
      }
    } catch (RuntimeException rejected) {
      if (state(p, now()) != ADDED) manual(p, index);
    }
  }

  static boolean verify(SharedPreferences p, int index, int[] ids, long t) {
    int state = state(p, t);
    if ((state != WAIT && state != UNKNOWN) || p.getInt(INDEX, -1) != index || !p.contains(PRIOR))
      return false;
    Set<String> known = p.getStringSet(PRIOR, Collections.emptySet());
    for (int id : ids) {
      if (id <= 0 || known.contains(Integer.toString(id))) continue;
      p.edit().putInt(KEY, ADDED).remove(TOKEN).remove(PRIOR).putLong(AT, t).apply();
      return true;
    }
    return false;
  }

  static void updated(Context c, Class<?> provider, int[] ids) {
    var p = Store.of(c);
    int i = p.getInt(INDEX, -1);
    if (i >= 0
        && i < BatteryWidget.PRESETS.length
        && BatteryWidget.PRESETS[i].provider() == provider) verify(p, i, ids, now());
  }

  static void reconcile(Context c) {
    var p = Store.of(c);
    int i = p.getInt(INDEX, -1);
    if (!pending(p) || i < 0 || i >= BatteryWidget.PRESETS.length) return;
    try {
      var m = c.getSystemService(AppWidgetManager.class);
      if (verify(p, i, m.getAppWidgetIds(BatteryWidget.PRESETS[i].name(c)), now())) {
        BatteryWidget.forgetIds();
        BatteryWidget.refresh(c);
      }
    } catch (RuntimeException unavailable) {
      /* keep the unconfirmed state */
    }
  }

  @Override
  public void onReceive(Context c, Intent result) {
    if (result == null
        || !ACTION.equals(result.getAction())
        || result.getIdentifier() == null
        || !result.getIdentifier().equals(Store.of(c).getString(TOKEN, null))) return;
    reconcile(c);
  }
}
