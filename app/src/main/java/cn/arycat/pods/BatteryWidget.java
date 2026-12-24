// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;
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
      int level,
      boolean charging,
      boolean old,
      String time,
      String date,
      String description) {}

  private static final class Snapshot {
    final String pkg;
    final Reading[] readings = new Reading[3];
    final PendingIntent tap;
    final int bg, fg;
    final Appearance look;
    final Bitmap[] dials = new Bitmap[3], rails = new Bitmap[3];
    final String title;

    // A single small bitmap per component and shape is shared across all host sizes.
    Bitmap meter(int n, boolean rail) {
      Bitmap[] cache = rail ? rails : dials;
      if (cache[n] == null) {
        Reading value = readings[n];
        cache[n] =
            rail
                ? MeterArt.rail(look, n, value.level, value.old)
                : new MeterArt(look, n)
                    .bitmap(value.level, value.old, value.charging && !value.old);
      }
      return cache[n];
    }

    Snapshot(Context c) {
      SharedPreferences p = Store.of(c);
      pkg = c.getPackageName();
      look = Appearance.forDisplay(c, p, true);
      bg = look.widgetBg;
      fg = look.widgetFg;
      String saved = p.getString("podName", "AirPods Pro 3");
      int suffix = saved.lastIndexOf("   ·   ");
      title = suffix > 0 ? saved.substring(0, suffix) : saved;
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
      var zone = java.time.ZoneId.systemDefault();
      var today =
          java.time.Instant.ofEpochMilli(System.currentTimeMillis()).atZone(zone).toLocalDate();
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
            at == 0 || date.toInstant().atZone(zone).toLocalDate().equals(today)
                ? time
                : day.format(date);
        String fullTime = shortTime.equals(time) ? time : shortTime + " " + time;
        String description = label + " " + value + " " + UiText.local(c, Store.detail(p, key));
        readings[i] =
            new Reading(
                label,
                c.getString(compact[i]),
                value,
                p.getInt(key, -1),
                charging,
                old,
                fullTime,
                shortTime,
                description);
      }
    }
  }

  // Sample values are confined to this unpinned, noninteractive settings preview.
  static RemoteViews preview(Context c, int layout) {
    Snapshot sample = new Snapshot(c);
    int[] levels = {82, 79, 51};
    for (int i = 0; i < 3; i++) {
      Reading r = sample.readings[i];
      sample.readings[i] =
          new Reading(
              r.label, r.compact, levels[i] + "%", levels[i], i == 2, false, "09:41", "09:41", "");
    }
    return view(sample, layout);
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
    boolean labelCharge = layout == R.layout.widget_bar || layout == R.layout.widget_short;
    int fg = snapshot.fg;
    v.setColorStateList(
        R.id.widget,
        "setBackgroundTintList",
        android.content.res.ColorStateList.valueOf(snapshot.bg));
    Appearance look = snapshot.look;
    boolean compact = mini || layout == R.layout.widget_stack;
    v.setViewVisibility(R.id.finish, look.simple ? View.GONE : View.VISIBLE);
    if (!look.simple) {
      int finish =
          look.glass
              ? (compact ? R.drawable.glaze_compact : R.drawable.glaze)
              : look.dark
                  ? (compact ? R.drawable.night_compact : R.drawable.night)
                  : (compact ? R.drawable.peach_compact : R.drawable.peach);
      v.setImageViewResource(R.id.finish, finish);
    }
    int[] art = {R.id.leftArt, R.id.rightArt, R.id.boxArt};
    boolean rail = layout == R.layout.widget_bar || layout == R.layout.widget_short;
    if (layout == R.layout.widget_large) {
      v.setTextColor(R.id.widgetTitle, fg);
      v.setTextViewText(R.id.widgetTitle, snapshot.title);
    }
    StringJoiner summary = new StringJoiner(", ");
    for (int i = 0; i < 3; i++) {
      Reading r = snapshot.readings[i];
      String name = shortest ? r.compact : r.label;
      if (layout != R.layout.widget_micro) {
        v.setViewVisibility(art[i], look.simple ? View.GONE : View.VISIBLE);
        if (!look.simple) v.setImageViewBitmap(art[i], snapshot.meter(i, rail));
      }
      // The meter, quieter type and the existing timestamp distinguish cached readings.
      // Keep the full status in content descriptions, including on the smallest layout.
      int nameColor =
          r.old ? Palette.mix(look.widgetSecondary, look.widgetBg, .19f) : look.widgetSecondary;
      int valueColor = r.old ? Palette.mix(fg, look.widgetBg, .24f) : fg;
      v.setTextColor(names[i], nameColor);
      v.setTextColor(values[i], valueColor);
      boolean mark =
          !r.old && r.charging && (look.simple || rail || layout == R.layout.widget_micro);
      v.setTextViewText(names[i], name + (mark && labelCharge ? " ϟ" : ""));
      v.setTextViewText(values[i], r.value + (mark && !labelCharge ? "ϟ" : ""));
      if (!mini) {
        v.setTextColor(times[i], look.widgetSecondary);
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
    draw(snapshot, m, id, m.getAppWidgetOptions(id));
  }

  private static void draw(Snapshot snapshot, AppWidgetManager m, int id, Bundle options) {
    try {
      m.updateAppWidget(id, responsive(snapshot, options));
    } catch (RuntimeException incompatibleHost) {
      // A single layout still works if an OEM rejects a multi-size parcel.
      try {
        int w = options == null ? 0 : options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);
        int h = options == null ? 0 : options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT);
        m.updateAppWidget(id, view(snapshot, layoutFor(w, h)));
      } catch (RuntimeException removedDuringUpdate) {
        found = false;
      }
    }
  }

  @Override
  public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
    Snapshot snapshot = new Snapshot(c);
    WidgetPin.updated(c, getClass(), ids);
    for (int id : ids) {
      installed.add(id);
      draw(snapshot, m, id);
    }
  }

  @Override
  public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle options) {
    WidgetPin.updated(c, getClass(), new int[] {id});
    installed.add(id);
    draw(new Snapshot(c), m, id, options);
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
