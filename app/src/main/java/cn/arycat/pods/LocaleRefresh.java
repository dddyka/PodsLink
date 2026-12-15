// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.content.*;

public final class LocaleRefresh extends BroadcastReceiver {
  static void sync(Context context) {
    String tags = context.getResources().getConfiguration().getLocales().toLanguageTags();
    SharedPreferences p = Store.of(context);
    if (tags.equals(p.getString("widgetLocale", null))) return;
    p.edit().putString("widgetLocale", tags).apply();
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
