// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import static cn.arycat.pods.Palette.mix;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;

/**
 * Keep the original preference keys. A temporary night palette must not replace the daytime one.
 */
final class Appearance {
  enum Style {
    GLASS(R.string.look_glass, 0xff2463d7),
    SIMPLE(R.string.look_simple, Palette.DEFAULT),
    NIGHT(R.string.look_night, 0xff91c6ff),
    PEACH(R.string.look_peach, 0xffa53f24);
    final int title, seed;

    Style(int title, int seed) {
      this.title = title;
      this.seed = seed;
    }

    String colorKey(boolean widget) {
      String key = widget ? "widgetColor" : "appColor";
      return this == SIMPLE ? key : key + "." + name();
    }

    static Style read(SharedPreferences p, boolean widget) {
      String saved = p.getString(widget ? "widgetStyle" : "appStyle", null);
      for (Style s : values()) if (s.name().equals(saved)) return s;
      return p.contains(SIMPLE.colorKey(widget)) ? SIMPLE : GLASS;
    }
  }

  enum Mode {
    AUTO(R.string.mode_automatic, R.drawable.mode_auto),
    LIGHT(R.string.mode_light, R.drawable.mode_sun),
    DARK(R.string.mode_dark, R.drawable.mode_moon);
    final int title, icon;

    Mode(int title, int icon) {
      this.title = title;
      this.icon = icon;
    }
  }

  static boolean follows(SharedPreferences p) {
    return p.getBoolean("followApp", !p.contains("widgetStyle") && !p.contains("widgetColor"));
  }

  static boolean auto(SharedPreferences p) {
    // An explicitly selected legacy Night remains fixed after an upgrade.
    return p.getBoolean("systemNight", Style.read(p, false) != Style.NIGHT);
  }

  static Mode mode(SharedPreferences p) {
    return auto(p) ? Mode.AUTO : Style.read(p, false) == Style.NIGHT ? Mode.DARK : Mode.LIGHT;
  }

  private static Style daylight(SharedPreferences p) {
    Style s = Style.read(p, false);
    if (s != Style.NIGHT) return s;
    String last = p.getString("lastDayStyle", null);
    for (Style option : Style.values())
      if (option != Style.NIGHT && option.name().equals(last)) return option;
    return Style.GLASS;
  }

  static void setMode(SharedPreferences p, Mode next) {
    Style day = daylight(p);
    p.edit()
        .putBoolean("systemNight", next == Mode.AUTO)
        .putString("appStyle", (next == Mode.DARK ? Style.NIGHT : day).name())
        .putString("lastDayStyle", day.name())
        .apply();
  }

  static void selectStyle(SharedPreferences p, Style style, boolean showingNight) {
    if (style == Style.NIGHT) {
      setMode(p, Mode.DARK);
      return;
    }
    p.edit()
        .putBoolean("systemNight", auto(p) && !showingNight)
        .putString("appStyle", style.name())
        .putString("lastDayStyle", style.name())
        .apply();
  }

  static int seed(SharedPreferences p, Style s, boolean widget) {
    // The previous picker could copy a built-in default into the widget preference.
    int chosen = p.getInt(s.colorKey(widget), s.seed);
    if ((s == Style.GLASS && chosen == 0xff076960)
        || (s == Style.NIGHT && chosen == 0xff75f1cf)
        || (s == Style.SIMPLE && chosen == 0xff24574d)) return s.seed;
    return chosen;
  }

  static Appearance forDisplay(Context c, SharedPreferences p, boolean widget) {
    if (auto(p) && (!widget || follows(p))) {
      boolean night =
          (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
              == Configuration.UI_MODE_NIGHT_YES;
      Style s = night ? Style.NIGHT : daylight(p);
      return new Appearance(s, seed(p, s, false), opacity(p, widget));
    }
    return load(p, widget);
  }

  static final int DEFAULT_TRANSPARENCY = 58;
  static final int MAX_TRANSPARENCY = 85;

  static int opacity(SharedPreferences p, boolean widget) {
    if (widget) return Math.max(64, Math.min(95, p.getInt("widgetOpacity", 72)));
    return p.getInt("appOpacity", 100 - DEFAULT_TRANSPARENCY);
  }

  static Appearance load(SharedPreferences p, boolean widget) {
    boolean own = widget && !follows(p);
    Style s = Style.read(p, own);
    return new Appearance(s, seed(p, s, own), opacity(p, widget));
  }

  static int alpha(int rgb, int a) {
    return (rgb & 0xffffff) | (Math.max(0, Math.min(255, a)) << 24);
  }

  static int withContrast(int rgb, int bg, float floor) {
    int goal = Palette.ink(bg);
    double lum = Color.luminance(bg) + .05;
    for (int i = 0; i <= 20; i++) {
      int result = mix(rgb, goal, i / 20f);
      double other = Color.luminance(result) + .05;
      if (Math.max(other, lum) / Math.min(other, lum) >= floor) return result;
    }
    return goal;
  }

  final Style style;
  final int seed, opacity, ink, action, secondary, canvas, surface, primary, onPrimary;
  final int heroText, heroMuted, tint, widgetBg, widgetFg, widgetSecondary;
  final boolean glass, dark, simple, peach;

  Appearance(Style s, int seed, int amount) {
    style = s;
    this.seed = seed | 0xff000000;
    opacity = Math.max(100 - MAX_TRANSPARENCY, Math.min(amount, 100));
    glass = s == Style.GLASS;
    simple = s == Style.SIMPLE;
    dark = s == Style.NIGHT;
    peach = s == Style.PEACH;
    if (simple) {
      ink = mix(seed, Color.BLACK, .74f);
      action = mix(seed, Color.BLACK, .45f);
      secondary = mix(ink, Color.WHITE, .26f);
      canvas = mix(seed, Color.WHITE, .935f);
      surface = mix(seed, Color.WHITE, .993f);
      primary = seed;
      tint = canvas;
      widgetBg = seed;
    } else if (dark) {
      ink = 0xfff1f6ff;
      secondary = 0xffb5c8e4;
      canvas = 0xff0c1b33;
      surface = 0xff182c49;
      primary = withContrast(seed, surface, 6.5f);
      action = primary;
      tint = mix(surface, primary, .125f);
      widgetBg = mix(canvas, primary, seed == s.seed ? .08f : .14f);
    } else if (peach) {
      ink = 0xff422521;
      secondary = 0xff77544c;
      canvas = 0xfffff0de;
      surface = 0xfffffcf5;
      primary = withContrast(seed, 0xffffd5b6, 4.6f);
      action = primary;
      tint = mix(surface, primary, .09f);
      widgetBg = mix(0xffffe0bb, seed, .075f);
    } else {
      ink = 0xff102d54;
      secondary = 0xff465f7f;
      canvas = 0xffcde8ff;
      surface = 0xfff8fcff;
      primary = withContrast(seed, 0xfff0f7ff, 4.5f);
      action = withContrast(primary, 0xffd8ecff, 4.5f);
      tint = mix(0xfff6fbff, primary, .085f);
      widgetBg =
          alpha(
              mix(0xfff5fbff, seed, seed == s.seed ? .05f : .095f),
              Math.round(2.55f * Math.max(64, opacity)));
    }
    onPrimary = dark && seed == s.seed ? 0xff0c2449 : Palette.ink(primary);
    heroText = simple ? onPrimary : ink;
    heroMuted = simple ? heroText : secondary;
    widgetFg = simple ? onPrimary : dark || peach ? ink : 0xff0b2146;
    widgetSecondary = simple ? widgetFg : dark ? 0xffbbcfea : peach ? 0xff633b30 : 0xff142e51;
  }

  int roundness() {
    return peach ? 28 : simple ? 20 : 23;
  }

  int buttonRadius() {
    return peach ? 28 : 16;
  }

  int heroPanel() {
    return simple ? seed : peach ? mix(0xffffd2a5, seed, .055f) : surface;
  }

  int dialAccent(int index) {
    if (simple) return onPrimary;
    if (peach) return index == 0 ? primary : index == 1 ? 0xffa24452 : 0xff8c5026;
    int second = dark ? 0xff7ad9ff : 0xff188bd6;
    int third = dark ? 0xffb9baff : 0xff6369d7;
    return index == 0 ? primary : mix(primary, index == 1 ? second : third, .84f);
  }
}
