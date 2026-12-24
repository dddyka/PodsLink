// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.content.*;

public final class LocaleRefresh extends BroadcastReceiver {
  static void sync(Context context) {
    sync(context, false);
  }

  static void sync(Context context, boolean force) {
    String tags = context.getResources().getConfiguration().getLocales().toLanguageTags();
    SharedPreferences p = Store.of(context);
    // Keep the locale value usable on its own, including when mode follows the OS.
    int night =
        Appearance.auto(p) && Appearance.follows(p)
            ? context.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK
            : 0;
    if (!force
        && tags.equals(p.getString("widgetLocale", null))
        && night == p.getInt("widgetNight", -1)) return;
    p.edit().putString("widgetLocale", tags).putInt("widgetNight", night).apply();
    BatteryWidget.refresh(context);
  }

  @Override
  public void onReceive(Context context, Intent intent) {
    if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
      BatteryWidget.forgetIds();
      Store.of(context).edit().remove("widgetLocale").apply();
      sync(context);
    } else if (Intent.ACTION_LOCALE_CHANGED.equals(intent.getAction())) {
      sync(context);
    }
  }
}
