// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import static cn.arycat.pods.Appearance.Style;
import static cn.arycat.pods.Appearance.alpha;

import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

final class StylePicker {
  private final Home host;
  private final boolean widget;
  private final Appearance current;
  private final boolean follows;
  private FrameLayout preview;
  private View sample;
  private Button sizeChoice, pinButton, homeHelp, permissions, layoutHelp;
  private TextView grantNote;
  private final boolean mi = LauncherAccess.xiaomi();
  private TextView pinNote;
  private final Runnable checkPin = this::checkResult;

  void stop() {
    host.main.removeCallbacks(checkPin);
  }

  void checkResult() {
    if (host.widgetPicker != this || host.page != Home.WIDGETS || !host.resumed) return;
    WidgetPin.reconcile(host);
    showPin();
  }

  void showPin() {
    stop();
    if (pinNote == null || host.page != Home.WIDGETS) return;
    long t = WidgetPin.now();
    int state = WidgetPin.state(host.prefs, t);
    boolean wait = state == WidgetPin.WAIT;
    int ix = host.prefs.getInt(WidgetPin.INDEX, -1);
    if (!wait && ix != host.previewIndex) state = WidgetPin.NONE;
    boolean returned = mi && ix == host.previewIndex && host.permissionPreset == host.previewIndex;
    boolean needsHelp = state == WidgetPin.UNKNOWN || state == WidgetPin.MANUAL;
    boolean retry = needsHelp || returned && state != WidgetPin.ADDED && !wait;
    int msg =
        switch (state) {
          case WidgetPin.WAIT -> mi ? R.string.mi_wait : R.string.pin_wait;
          case WidgetPin.ADDED -> R.string.pin_done;
          case WidgetPin.UNKNOWN -> mi ? R.string.mi_unconfirmed : R.string.pin_missing;
          case WidgetPin.MANUAL -> mi ? R.string.pin_failed : R.string.pin_manual;
          default -> 0;
        };
    if (returned && retry) msg = R.string.pin_return;
    pinNote.setVisibility(msg == 0 ? View.GONE : View.VISIBLE);
    if (msg != 0)
      pinNote.setText(
          (ix >= 0 && ix < BatteryWidget.PRESETS.length && (ix == host.previewIndex || wait)
                  ? BatteryWidget.PRESETS[ix].label() + "  "
                  : "")
              + host.s(msg));
    pinButton.setEnabled(!wait);
    pinButton.setAlpha(wait ? .68f : 1f);
    pinButton.setText(
        wait ? R.string.pin_pending : retry ? R.string.pin_retry : R.string.widget_size);
    sizeChoice.setEnabled(!wait);
    homeHelp.setVisibility(needsHelp || state == WidgetPin.ADDED ? View.VISIBLE : View.GONE);
    permissions.setVisibility(mi && state != WidgetPin.ADDED ? View.VISIBLE : View.GONE);
    grantNote.setText(mi ? R.string.mi_hint : R.string.pin_layout_tip);
    grantNote.setVisibility(
        mi && state != WidgetPin.ADDED || !mi && needsHelp ? View.VISIBLE : View.GONE);
    layoutHelp.setVisibility(needsHelp ? View.VISIBLE : View.GONE);
    if (wait && host.resumed) host.main.postDelayed(checkPin, WidgetPin.nextCheck(host.prefs, t));
  }

  Switch match;
  SeekBar opacityBar;

  StylePicker(Home host, boolean widget) {
    this.host = host;
    this.widget = widget;
    current = Appearance.forDisplay(host, host.prefs, widget);
    follows = widget && Appearance.follows(host.prefs);
  }

  void add() {
    Home h = host;
    h.section = h.card();
    if (widget) {
      h.heading(h.s(R.string.preview_sample));
      preview = new FrameLayout(h);
      preview.setBackground(
          new Backdrop(
              h.appearance.dark
                  ? h.appearance
                  : new Appearance(Style.GLASS, Style.GLASS.seed, 48)));
      preview.setOutlineProvider(
          new ViewOutlineProvider() {
            public void getOutline(View v, Outline o) {
              o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), h.dp(20));
            }
          });
      preview.setClipToOutline(true);
      preview.setClipToPadding(false);
      preview.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fitPreview());
      preview.setPadding(h.dp(10), h.dp(10), h.dp(10), h.dp(10));
      h.section.addView(preview, -1, h.dp(143));
      LinearLayout controls = new LinearLayout(h);
      controls.setBaselineAligned(false);
      controls.setPadding(0, h.dp(10), 0, h.dp(4));
      h.section.addView(controls, -1, -2);
      sizeChoice = h.button(controls, "", this::sizes);
      sizeChoice.setGravity(Gravity.CENTER);
      sizeChoice.setTextSize(14);
      sizeChoice.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1.1f));
      h.paintButton(sizeChoice, h.appearance.tint, h.actionColor, 24);
      Button add =
          pinButton =
              h.button(
                  controls,
                  h.s(R.string.widget_size),
                  () -> {
                    WidgetPin.request(h, h.previewIndex);
                    showPin();
                  });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1.5f);
      lp.setMarginStart(h.dp(8));
      add.setLayoutParams(lp);
      add.setGravity(Gravity.CENTER);
      add.setTextSize(14);
      h.paintButton(add, h.accent, h.onAccent, 24);
      pinNote = h.label("", 13, h.INK, false);
      pinNote.setPadding(h.dp(4), h.dp(8), h.dp(4), h.dp(6));
      pinNote.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
      h.section.addView(pinNote);
      grantNote = h.label("", 13, h.DIM, false);
      grantNote.setPadding(h.dp(3), h.dp(6), h.dp(3), 0);
      grantNote.setLineSpacing(h.dp(2), 1);
      h.section.addView(grantNote, -1, -2);
      permissions = h.row(h.s(R.string.mi_grant), () -> LauncherAccess.permissionSettings(h));
      layoutHelp = h.row(h.s(R.string.pin_layout), () -> LauncherAccess.layoutSettings(h));
      homeHelp =
          h.button(
              h.s(R.string.pin_home),
              () -> {
                try {
                  h.startActivity(
                      new android.content.Intent(android.content.Intent.ACTION_MAIN)
                          .addCategory(android.content.Intent.CATEGORY_HOME));
                } catch (RuntimeException blocked) {
                  h.feedback(h.s(R.string.widget_manual));
                }
              });
      showPin();
      h.section = h.card();
      match = h.makeSwitch(h.s(R.string.match_app), follows);
      match.setOnCheckedChangeListener(
          (v, checked) -> {
            var e = h.prefs.edit().putBoolean("followApp", checked);
            if (!checked && !h.prefs.contains("widgetStyle")) {
              e.putString("widgetStyle", current.style.name());
              e.putInt(current.style.colorKey(true), current.seed);
            }
            e.apply();
            h.applyLook(true);
          });
    } else {
      h.groupTitle(R.string.app_style);
      h.addNightSwitch();
    }

    Style[] options = Style.values();
    for (int i = 0; i < options.length; i += 2) {
      LinearLayout line = new LinearLayout(h);
      line.setBaselineAligned(false);
      h.section.addView(line, -1, -2);
      for (int k = i; k < i + 2; k++) tile(line, options[k], k == i);
    }
    if (current.glass && !widget) {
      h.section = h.card();
      h.groupTitle(R.string.group_glass);
      Switch useWallpaper =
          h.makeSwitch(h.s(R.string.wallpaper_blur), h.prefs.getBoolean("wallpaperGlass", false));
      useWallpaper.setOnCheckedChangeListener(
          (v, enabled) -> {
            h.prefs.edit().putBoolean("wallpaperGlass", enabled).apply();
            h.updateWallpaper();
            h.retintGlass(h.appearance.opacity, true);
          });
      h.note(h.s(R.string.app_glass_note));
    }
    if (current.glass) addOpacity();
    Button color =
        h.row(h.s(widget ? R.string.widget_color : R.string.interface_color), () -> h.pick(widget));
    GradientDrawable swatch = h.rounded(current.seed, 12);
    swatch.setStroke(Math.max(1, h.dp(.8f)), alpha(h.INK, 68));
    swatch.setSize(h.dp(22), h.dp(22));
    Drawable arrow = h.getDrawable(R.drawable.chevron).mutate();

    color.setCompoundDrawableTintList(null);
    color.setCompoundDrawablesRelativeWithIntrinsicBounds(swatch, null, arrow, null);
    arrow.setTint(h.DIM);
    color.setCompoundDrawablePadding(h.dp(12));
    boolean custom = h.prefs.contains(current.style.colorKey(widget));
    if (custom && !follows)
      h.button(
          h.s(R.string.default_color),
          () -> {
            h.prefs.edit().remove(current.style.colorKey(widget)).apply();
            h.applyLook(widget);
          });
    if (widget && current.glass) h.note(h.s(R.string.widget_glass_note));
    if (widget) h.note(h.s(R.string.widget_hint));
    if (!widget) {
      h.section = h.card();
      h.menu(R.string.widgets, R.drawable.grid_widget, Home.WIDGETS);
    }
  }

  private void tile(LinearLayout parent, Style style, boolean first) {
    Home h = host;
    boolean on = current.style == style;
    int seed = on ? current.seed : Appearance.seed(h.prefs, style, widget);
    Appearance a = new Appearance(style, seed, 48);
    LinearLayout tile = h.column();
    tile.setGravity(Gravity.CENTER);
    tile.setPadding(h.dp(5), h.dp(12), h.dp(5), h.dp(9));
    GradientDrawable bg =
        Backdrop.panel(a, h.getResources().getDisplayMetrics().density, true, false);
    if (a.glass) {
      bg.setColors(new int[] {0xffe8f5ff, 0xffcfeaff, 0xffb9dafe});
    }
    bg.setCornerRadius(h.dp(18));
    int border = on ? h.appearance.primary : alpha(h.INK, 38);
    bg.setStroke(h.dp(on ? 2.5f : 1), border);
    tile.setBackground(new RippleDrawable(ColorStateList.valueOf(alpha(a.heroText, 40)), bg, null));
    tile.setSelected(on);
    tile.setFocusable(true);
    Motion.touch(h, tile);
    tile.setContentDescription(h.s(style.title));
    tile.setOnClickListener(
        v -> {
          if (on && !follows) {
            h.feedback(h.s(style.title) + "  ·  " + h.s(R.string.selected));
            return;
          }
          if (widget)
            h.prefs
                .edit()
                .putString("widgetStyle", style.name())
                .putBoolean("followApp", false)
                .apply();
          else Appearance.selectStyle(h.prefs, style, h.appearance.dark);
          h.applyLook(widget);
        });
    LinearLayout icons = new LinearLayout(h);
    for (int i = 0; i < 3; i++) {
      ChargeDial icon = new ChargeDial(h, i, a);
      icon.setLevel(new int[] {85, 71, 53}[i], false, false);
      icon.setPadding(0, 0, 0, 0);
      icons.addView(icon, new LinearLayout.LayoutParams(0, -1, 1));
    }
    tile.addView(icons, -1, h.dp(34));
    TextView name = h.label((on ? "✓  " : "") + h.s(style.title), 13, a.heroText, true);
    name.setGravity(Gravity.CENTER);
    name.setPadding(0, h.dp(7), 0, 0);
    name.setMaxLines(1);
    name.setAutoSizeTextTypeUniformWithConfiguration(
        9, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
    tile.addView(name, -1, h.dp(31));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
    lp.setMargins(first ? 0 : h.dp(5), h.dp(5), first ? h.dp(5) : 0, h.dp(5));
    parent.addView(tile, lp);
    (widget ? h.widgetChoices : h.appChoices)[style.ordinal()] = tile;
  }

  void preview() {
    if (preview == null || sample != null) return;
    selectSize(host.previewIndex);
  }

  void selectSize(int index) {
    if (index < 0 || index >= BatteryWidget.PRESETS.length) index = 10;
    Home h = host;
    boolean animate = sample != null && index != h.previewIndex;
    h.previewIndex = index;
    showPin();
    var choice = BatteryWidget.PRESETS[index];
    sizeChoice.setAutoSizeTextTypeUniformWithConfiguration(
        10, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
    sizeChoice.setMaxLines(1);
    sizeChoice.setText(h.s(R.string.size_short) + "  " + choice.label() + "  ▾");
    int w = 60 * choice.width() - 16, height = 60 * choice.height() - 16;
    sample = BatteryWidget.preview(h, BatteryWidget.layoutFor(w, height)).apply(h, preview);
    sample.setClickable(false);
    sample.setFocusable(false);
    sample.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    preview.removeAllViews();
    var region = preview.getLayoutParams();
    region.height = h.dp(Math.max(100, height + 24));
    preview.setLayoutParams(region);
    // Scale the sample, never the actual launcher widget, in a narrow settings window.
    sample.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fitPreview());
    preview.addView(sample, new FrameLayout.LayoutParams(h.dp(w), h.dp(height), Gravity.CENTER));
    if (animate) Motion.enter(sample, h.dp(5));
  }

  private void fitPreview() {
    if (sample == null || sample.getWidth() <= 0 || preview.getWidth() <= host.dp(20)) return;
    float factor = Math.min(1f, (preview.getWidth() - host.dp(20)) / (float) sample.getWidth());
    sample.setScaleX(factor);
    sample.setScaleY(factor);
  }

  private void sizes() {
    Home h = host;
    LinearLayout grid = h.column();
    grid.setPadding(h.dp(12), h.dp(16), h.dp(12), h.dp(4));
    android.app.AlertDialog dialog =
        new android.app.AlertDialog.Builder(h)
            .setTitle(h.s(R.string.size_short))
            .setNegativeButton(android.R.string.cancel, null)
            .create();
    for (int i = 0; i < BatteryWidget.PRESETS.length; i += 4) {
      LinearLayout row = new LinearLayout(h);
      grid.addView(row, -1, -2);
      for (int j = i; j < Math.min(i + 4, BatteryWidget.PRESETS.length); j++) {
        final int n = j;
        Button item =
            h.button(
                row,
                BatteryWidget.PRESETS[n].label(),
                () -> {
                  dialog.dismiss();
                  selectSize(n);
                });
        item.setGravity(Gravity.CENTER);
        item.setTextSize(14);
        item.setSelected(n == h.previewIndex);
        var lp = new LinearLayout.LayoutParams(0, h.dp(49), 1);
        lp.setMargins(h.dp(2), h.dp(3), h.dp(2), h.dp(3));
        item.setLayoutParams(lp);
        h.paintButton(
            item,
            item.isSelected() ? h.accent : h.appearance.tint,
            item.isSelected() ? h.onAccent : h.INK,
            16);
      }
    }
    TextView guide = h.label(h.s(R.string.widget_guide), 13, h.DIM, false);
    guide.setPadding(h.dp(6), h.dp(8), h.dp(6), h.dp(4));
    grid.addView(guide);
    ScrollView container = new ScrollView(h);
    container.addView(grid);
    dialog.setView(container);
    dialog.show();
    Palette.tintDialog(dialog, h.accent);
  }

  private void addOpacity() {
    Home h = host;
    String title = h.s(widget ? R.string.glass_opacity : R.string.glass_transparency);
    LinearLayout header = new LinearLayout(h);
    header.setGravity(Gravity.CENTER_VERTICAL);
    header.setBaselineAligned(false);
    header.setPadding(0, h.dp(6), 0, 0);
    h.section.addView(header, -1, -2);
    TextView name = h.label("", 14, h.INK, false);
    header.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
    SeekBar slider = opacityBar = new SeekBar(h);
    slider.setContentDescription(title);
    slider.setMin(widget ? 64 : 0);
    slider.setMax(widget ? 95 : Appearance.MAX_TRANSPARENCY);
    slider.setProgress(widget ? current.opacity : 100 - current.opacity);
    slider.setKeyProgressIncrement(1);
    slider.setThumbTintList(ColorStateList.valueOf(h.actionColor));
    slider.setProgressTintList(ColorStateList.valueOf(h.actionColor));
    slider.setProgressBackgroundTintList(ColorStateList.valueOf(alpha(h.actionColor, 48)));
    h.section.addView(slider, -1, h.dp(48));
    Runnable label =
        () -> {
          String percent = slider.getProgress() + "%";
          name.setText(title + "   " + percent);
          slider.setStateDescription(percent);
        };
    label.run();
    if (!widget) {
      Button reset =
          h.button(
              header,
              h.s(R.string.reset_glass),
              () -> {
                slider.setProgress(Appearance.DEFAULT_TRANSPARENCY);
                label.run();
                h.retintGlass(100 - Appearance.DEFAULT_TRANSPARENCY, true);
                h.prefs.edit().remove("appOpacity").apply();
              });
      reset.setTextSize(13);
      reset.setGravity(Gravity.CENTER);
      reset.setPadding(h.dp(9), 0, h.dp(9), 0);
      reset.setMinWidth(h.dp(48));
      reset.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
    }
    slider.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          boolean dragging;

          public void onProgressChanged(SeekBar bar, int value, boolean user) {
            if (!user) return;
            label.run();
            if (widget && sample != null) {
              Appearance a = new Appearance(current.style, current.seed, value);
              sample.setBackgroundTintList(ColorStateList.valueOf(a.widgetBg));
            } else if (!widget && dragging) h.retintGlass(100 - value, false);
            if (!dragging) save(value);
          }

          public void onStartTrackingTouch(SeekBar bar) {
            dragging = true;
          }

          public void onStopTrackingTouch(SeekBar bar) {
            dragging = false;
            save(bar.getProgress());
          }

          private void save(int value) {
            if (widget) {
              h.prefs.edit().putInt("widgetOpacity", value).apply();
              BatteryWidget.refresh(h);
            } else {
              // Preserve existing installations' opacity values and the widget's independent key.
              h.retintGlass(100 - value, true);
              h.prefs.edit().putInt("appOpacity", 100 - value).apply();
            }
          }
        });
  }
}
