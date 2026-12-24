// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.TypedArray;

/** A snapshot from this A2DP connection, never a widget cache or a case-only percentage. */
record StatusBattery(int number, String text, long nextChange) {
  static final StatusBattery EMPTY = new StatusBattery(-1, "", Long.MAX_VALUE);
  static final long MAX_AGE = 10 * 60_000L;
  static final long LIVE_WINDOW = 90_000L;

  static StatusBattery read(Context c, SharedPreferences p, long since, long now) {
    if (since <= 0 || now < since || !p.getBoolean("statusBattery", true)) return EMPTY;
    int number = -1;

    long due = Long.MAX_VALUE;
    StringBuilder text = new StringBuilder();
    int[] labels = {R.string.left_short, R.string.right_short, R.string.case_short};
    for (int i = 0; i < Store.PARTS.length; i++) {
      String k = Store.PARTS[i];
      long stamp = p.getLong(k + "At", 0);
      int n = p.getInt(k, -1);
      int source = p.getInt(k + "Rank", 0);
      if (!p.getBoolean(k + "Live", false)
          || source == 5
          || n < 0
          || n > 100
          || stamp < since
          || stamp > now) continue;
      long ttl = source == 1 ? LIVE_WINDOW : MAX_AGE;
      if (now - stamp >= ttl) continue;
      if (i != 2) {
        if (now - stamp < LIVE_WINDOW) number = number < 0 ? n : Math.min(n, number);
      }
      if (!text.isEmpty()) text.append("  ·  ");
      text.append(c.getString(labels[i])).append(' ');
      if (now - stamp >= LIVE_WINDOW)
        text.append(c.getString(R.string.previous))
            .append(' ')
            .append(android.text.format.DateFormat.format("HH:mm", stamp))
            .append(' ');
      else due = Math.min(due, stamp + LIVE_WINDOW);
      if (source == 1) text.append('≈');
      text.append(n).append('%');
      if (now - stamp < LIVE_WINDOW
          && p.getBoolean(k + "ChargeKnown", true)
          && p.getBoolean(k + "Charging", false)) text.append('ϟ');
      due = Math.min(due, stamp + ttl);
    }
    if (number < 0) {
      long stamp = p.getLong("systemAt", 0);
      int total = p.getInt("systemLevel", -1);
      if (!p.getBoolean("systemCached", false)
          && total >= 0
          && total <= 100
          && stamp >= since
          && stamp <= now
          && now - stamp < MAX_AGE) {
        boolean old = now - stamp >= LIVE_WINDOW;
        if (!old) number = total;
        String prefix =
            (old
                    ? c.getString(R.string.previous)
                        + " "
                        + android.text.format.DateFormat.format("HH:mm", stamp)
                        + " "
                    : "")
                + c.getString(R.string.total)
                + " "
                + total
                + "%";
        text.insert(0, prefix + (text.isEmpty() ? "" : "  ·  "));
        due = Math.min(due, stamp + (old ? MAX_AGE : LIVE_WINDOW));
      }
    }

    return text.isEmpty() ? EMPTY : new StatusBattery(number, text.toString(), due);
  }

  int icon(Context c) {
    if (number < 0 || number > 100) return R.drawable.pods_icon;
    TypedArray ids = c.getResources().obtainTypedArray(R.array.battery_icons);
    try {
      return ids.getResourceId(number, R.drawable.pods_icon);
    } finally {
      ids.recycle();
    }
  }

  static boolean relevant(String key) {
    if (key == null
        || "statusBattery".equals(key)
        || "systemAt".equals(key)
        || "systemLevel".equals(key)
        || "pod".equals(key)
        || "switch".equals(key)) return true;
    for (String k : Store.PARTS) if (key.startsWith(k)) return true;
    return false;
  }
}
