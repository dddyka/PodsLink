// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.os.Bundle;
import android.util.SizeF;
import android.widget.RemoteViews;
import android.widget.Toast;
import java.util.*;

public class BatteryWidget extends AppWidgetProvider {
  public static final class Mini extends BatteryWidget {}

  public static final class Duo extends BatteryWidget {}

  public static final class Trio extends BatteryWidget {}

  public static final class Column extends BatteryWidget {}

  public static final class Small extends BatteryWidget {}

  public static final class Slim extends BatteryWidget {}

  public static final class Strip extends BatteryWidget {}

  public static final class LongStrip extends BatteryWidget {}

  public static final class Square extends BatteryWidget {}

  public static final class Medium extends BatteryWidget {}

  public static final class Panel extends BatteryWidget {}

  public static final class LargePanel extends BatteryWidget {}

  public static final class Book extends BatteryWidget {}

  public static final class Tall extends BatteryWidget {}

  public static final class Grid extends BatteryWidget {}

  public static final class Board extends BatteryWidget {}

  record Preset(Class<? extends BatteryWidget> provider, int width, int height) {
    String label() {
      return width + "×" + height;
    }

    ComponentName name(Context context) {
      return new ComponentName(context, provider);
    }
  }

  static final Preset[] PRESETS = {
    new Preset(Mini.class, 1, 1),
    new Preset(Duo.class, 1, 2),
    new Preset(Trio.class, 1, 3),
    new Preset(Column.class, 1, 4),
    new Preset(Small.class, 2, 1),
    new Preset(Slim.class, 3, 1),
    new Preset(Strip.class, 4, 1),
    new Preset(LongStrip.class, 5, 1),
    new Preset(Square.class, 2, 2),
    new Preset(Medium.class, 3, 2),
    new Preset(Panel.class, 4, 2),
    new Preset(LargePanel.class, 5, 2),
    new Preset(Book.class, 2, 3),
    new Preset(Tall.class, 2, 4),
    new Preset(Grid.class, 3, 3),
    new Preset(Board.class, 4, 4)
  };

  static void pin(Context c, Preset preset) {
    try {
      AppWidgetManager m = AppWidgetManager.getInstance(c);
      if (m.isRequestPinAppWidgetSupported() && m.requestPinAppWidget(preset.name(c), null, null))
        return;
    } catch (IllegalStateException | SecurityException | IllegalArgumentException ignored) {
    }
    Toast.makeText(c, R.string.widget_manual, Toast.LENGTH_LONG).show();
  }

  static int layoutFor(float w, float h) {
    if (w >= 145 && h >= 142) return R.layout.widget_large;
    if (w >= 136 && h >= 72) return R.layout.widget_wide;
    if (w >= 82 && h >= 140) return R.layout.widget_tall;
    if (w >= 82 && h >= 72) return R.layout.widget_rows;
    if (w >= 81) return R.layout.widget_bar;
    if (h >= 125) return R.layout.widget_stack;
    if (h >= 74) return R.layout.widget_short;
    return R.layout.widget_micro;
  }

  // Create one display snapshot per update even when several widgets or orientations are active.
  private record Reading(
      String label,
      String compact,
      String value,
      boolean charging,
      boolean old,
      String time,
      String date,
      String description) {}

  private static final class Snapshot {
    final String pkg, previous;
    final Reading[] readings = new Reading[3];
    final PendingIntent tap;
    final int bg, fg;

    Snapshot(Context c) {
      SharedPreferences p = Store.of(c);
      pkg = c.getPackageName();
      bg = p.getInt("widgetColor", Palette.DEFAULT);
      fg = Palette.ink(bg);
      previous = c.getString(R.string.previous);
      tap =
          PendingIntent.getActivity(
              c,
              0,
              new Intent(c, Home.class).setAction("WIDGET"),
              PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      int[] names = {R.string.left, R.string.right, R.string.case_part};
      int[] compact = {R.string.left_short, R.string.right_short, R.string.case_short};
      Locale locale = c.getResources().getConfiguration().getLocales().get(0);
      var clock = new java.text.SimpleDateFormat("HH:mm", locale);
      var day = new java.text.SimpleDateFormat("MM/dd", locale);
      for (int i = 0; i < readings.length; i++) {
        String key = Store.PARTS[i];
        long at = p.getLong(key + "At", 0);
        boolean old = at != 0 && !Store.live(p, key);
        boolean charging =
            at != 0
                && p.getBoolean(key + "ChargeKnown", true)
                && p.getBoolean(key + "Charging", false);
        String label = c.getString(names[i]);
        String value = Store.battery(p, key);
        Date date = new Date(at);
        String time = at == 0 ? "" : clock.format(date);
        String shortTime =
            at == 0 || android.text.format.DateUtils.isToday(at) ? time : day.format(date);
        String fullTime = shortTime.equals(time) ? time : shortTime + " " + time;
        String description = label + " " + value + " " + UiText.local(c, Store.detail(p, key));
        readings[i] =
            new Reading(
                label,
                c.getString(compact[i]),
                value,
                charging,
                old,
                fullTime,
                shortTime,
                description);
      }
    }
  }

  static RemoteViews view(Context c, int layout) {
    return view(new Snapshot(c), layout);
  }

  private static RemoteViews view(Snapshot snapshot, int layout) {
    RemoteViews v = new RemoteViews(snapshot.pkg, layout);
    int[] names = {R.id.leftName, R.id.rightName, R.id.boxName};
    int[] values = {R.id.left, R.id.right, R.id.box};
    int[] times = {R.id.leftTime, R.id.rightTime, R.id.boxTime};
    boolean mini =
        layout == R.layout.widget_micro
            || layout == R.layout.widget_short
            || layout == R.layout.widget_bar;
    boolean shortest = mini || layout == R.layout.widget_rows || layout == R.layout.widget_stack;
    boolean labelCharge =
        layout == R.layout.widget_bar
            || layout == R.layout.widget_short
            || layout == R.layout.widget_stack;
    int fg = snapshot.fg;
    v.setColorStateList(
        R.id.widget,
        "setBackgroundTintList",
        android.content.res.ColorStateList.valueOf(snapshot.bg));
    if (layout == R.layout.widget_large) v.setTextColor(R.id.widgetTitle, fg);
    StringJoiner summary = new StringJoiner(", ");
    for (int i = 0; i < 3; i++) {
      Reading r = snapshot.readings[i];
      String prefix =
          r.old ? (layout == R.layout.widget_tall ? snapshot.previous + " · " : "·") : "";
      String name = shortest ? r.compact : r.label;
      v.setTextColor(names[i], fg);
      v.setTextColor(values[i], fg);
      v.setTextViewText(names[i], prefix + name + (r.charging && labelCharge ? " ϟ" : ""));
      v.setTextViewText(values[i], r.value + (r.charging && !labelCharge ? "ϟ" : ""));
      if (!mini) {
        v.setTextColor(times[i], fg);
        v.setTextViewText(times[i], shortest ? r.date : r.time);
      }
      summary.add(r.description);
      v.setContentDescription(values[i], r.description);
    }
    v.setContentDescription(R.id.widget, summary.toString());
    v.setOnClickPendingIntent(R.id.widget, snapshot.tap);
    return v;
  }

  static RemoteViews responsive(Context c, Bundle options) {
    return responsive(new Snapshot(c), options);
  }

  private static RemoteViews responsive(Snapshot snapshot, Bundle options) {
    ArrayList<SizeF> actual =
        options == null
            ? null
            : options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF.class);
    Map<SizeF, Integer> layouts = new LinkedHashMap<>();
    if (actual != null && actual.size() <= 16) {
      for (SizeF size : actual)
        if (size != null && size.getWidth() > 0 && size.getHeight() > 0)
          layouts.put(size, layoutFor(size.getWidth(), size.getHeight()));
    }
    if (layouts.isEmpty()) {
      for (int[] size :
          new int[][] {
            {34, 34}, {34, 74}, {34, 125}, {81, 34}, {82, 72}, {82, 140}, {136, 72}, {145, 142}
          }) layouts.put(new SizeF(size[0], size[1]), layoutFor(size[0], size[1]));
    }
    int first = layouts.values().iterator().next();
    if (layouts.values().stream().allMatch(id -> id == first)) return view(snapshot, first);
    Map<SizeF, RemoteViews> sizes = new LinkedHashMap<>();
    // Android attaches each ideal size to its own RemoteViews instance.
    layouts.forEach((size, id) -> sizes.put(size, view(snapshot, id)));
    return new RemoteViews(sizes);
  }

  // No widget alarms. Discover IDs once per process, then track platform lifecycle updates.
  private static final Set<Integer> installed = new LinkedHashSet<>();
  private static boolean found;

  static void forgetIds() {
    installed.clear();
    found = false;
  }

  static void refresh(Context c) {
    AppWidgetManager m = AppWidgetManager.getInstance(c);
    if (m == null) return;
    if (!found) {
      for (Preset preset : PRESETS)
        for (int id : m.getAppWidgetIds(preset.name(c))) installed.add(id);
      found = true;
    }
    if (installed.isEmpty()) return;
    Snapshot snapshot = new Snapshot(c);
    for (int id : installed) draw(snapshot, m, id);
  }

  private static void draw(Snapshot snapshot, AppWidgetManager m, int id) {
    m.updateAppWidget(id, responsive(snapshot, m.getAppWidgetOptions(id)));
  }

  @Override
  public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
    Snapshot snapshot = new Snapshot(c);
    for (int id : ids) {
      installed.add(id);
      draw(snapshot, m, id);
    }
  }

  @Override
  public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle options) {
    installed.add(id);
    m.updateAppWidget(id, responsive(c, options));
  }

  @Override
  public void onDeleted(Context c, int[] ids) {
    for (int id : ids) installed.remove(id);
  }

  @Override
  public void onDisabled(Context c) {
    forgetIds();
  }

  @Override
  public void onRestored(Context c, int[] oldIds, int[] newIds) {
    forgetIds();
  }
}
