// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.os.Bundle;
import android.util.SizeF;
import android.widget.RemoteViews;
import java.util.*;

public class BatteryWidget extends AppWidgetProvider {
  public static final class Strip extends BatteryWidget {}

  public static final class Square extends BatteryWidget {}

  public static final class Panel extends BatteryWidget {}

  public static final class Column extends BatteryWidget {}

  public static final class Tall extends BatteryWidget {}

  private static final Class<?>[] TYPES = {
    Strip.class, Square.class, Panel.class, Column.class, Tall.class
  };

  static RemoteViews view(Context c, int layout) {
    SharedPreferences p = Store.of(c);
    RemoteViews v = new RemoteViews(c.getPackageName(), layout);
    int[] names = {R.id.leftName, R.id.rightName, R.id.boxName};
    int[] values = {R.id.left, R.id.right, R.id.box};
    int[] times = {R.id.leftTime, R.id.rightTime, R.id.boxTime};
    int bg = p.getInt("widgetColor", Palette.DEFAULT), fg = Palette.ink(bg);
    v.setColorStateList(
        R.id.widget, "setBackgroundTintList", android.content.res.ColorStateList.valueOf(bg));
    String[] labels = {"左耳", "右耳", "盒"};
    for (int i = 0; i < 3; i++) {
      String key = Store.PARTS[i];
      v.setTextColor(names[i], fg);
      v.setTextColor(values[i], fg);
      v.setTextColor(times[i], fg);
      long at = p.getLong(key + "At", 0);
      boolean old = at != 0 && !Store.live(p, key);
      v.setTextViewText(names[i], (old ? "上次·" : "") + labels[i]);
      v.setTextViewText(
          values[i],
          Store.battery(p, key)
              + (at != 0
                      && p.getBoolean(key + "ChargeKnown", true)
                      && p.getBoolean(key + "Charging", false)
                  ? "ϟ"
                  : ""));
      v.setTextViewText(
          times[i],
          at == 0
              ? ""
              : android.text.format.DateUtils.isToday(at)
                  ? android.text.format.DateFormat.getTimeFormat(c).format(new Date(at))
                  : new java.text.SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())
                      .format(new Date(at)));
    }
    v.setContentDescription(R.id.widget, "电量更新时间及充电状态，点按查看完整日期");
    v.setOnClickPendingIntent(
        R.id.widget,
        PendingIntent.getActivity(
            c,
            0,
            new Intent(c, Home.class),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    return v;
  }

  private static void draw(Context c, AppWidgetManager m, int[] ids) {
    if (ids.length == 0) return;
    Map<SizeF, RemoteViews> sizes = new LinkedHashMap<>();
    RemoteViews stack = view(c, R.layout.widget_stack);
    RemoteViews wide = view(c, R.layout.widget_wide);
    sizes.put(new SizeF(40, 40), stack);
    sizes.put(new SizeF(140, 40), wide);
    sizes.put(new SizeF(82, 78), view(c, R.layout.widget_rows));
    sizes.put(new SizeF(82, 165), stack);
    sizes.put(new SizeF(190, 95), wide);
    m.updateAppWidget(ids, new RemoteViews(sizes));
  }

  static void refresh(Context c) {
    AppWidgetManager m = AppWidgetManager.getInstance(c);
    for (Class<?> type : TYPES) draw(c, m, m.getAppWidgetIds(new ComponentName(c, type)));
  }

  @Override
  public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
    draw(c, m, ids);
  }

  @Override
  public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle b) {
    draw(c, m, new int[] {id});
  }
}
