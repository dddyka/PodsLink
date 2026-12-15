// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.companion.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class Home extends Activity {
  int INK, GREEN, DIM, PAPER, MINT, accent, surface;
  int page, group;
  boolean resumed, backRegistered;
  final Map<View, Integer> sections = new LinkedHashMap<>();
  ScrollView scroll;
  TextView title, diagnosis, handoffNote;
  Button nav;
  final android.window.OnBackInvokedCallback back = this::goBack;
  final Runnable paint =
      () -> {
        if (resumed) render();
      };

  void invalidateState() {
    if (resumed && !main.hasCallbacks(paint)) main.post(paint);
  }

  final SharedPreferences.OnSharedPreferenceChangeListener changed = (p, k) -> invalidateState();
  final Handler main = new Handler(Looper.getMainLooper());
  SharedPreferences prefs;
  LinearLayout root, section;
  TextView link, last, scan, transfer, platform;
  final TextView[] levels = new TextView[3], details = new TextView[3];
  final Button[] modeButtons = new Button[3];
  TextView modeStatus, keyStatus, peerStatus;
  Button requestKeys, scanPermission, manualKeys;
  Button probe, give, systemModes, check;
  TextView connectionTest;
  Button power, podButton, peerButton, accessButton, association;
  Runnable afterPermission;
  long manualSince;

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    prefs = Store.of(this);
    page =
        state == null
            ? ("WIDGET".equals(getIntent().getAction()) ? READINGS : HOME)
            : state.getInt("page", HOME);
    parentPage = state == null ? 0 : state.getInt("parentPage", 0);
    skipOpen = state != null;
    buildScreen();
    LocaleRefresh.sync(this);
  }

  @Override
  protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    out.putInt("page", page);
    out.putInt("parentPage", parentPage);
  }

  static final int HOME = 0,
      SETTINGS = 1,
      DIAGNOSTICS = 2,
      DUAL = 3,
      DEVICES = 4,
      MEDIA = 5,
      WIDGETS = 6,
      ABOUT = 7,
      READINGS = 8;
  final Button[] tabs = new Button[3];
  final ChargeDial[] dials = new ChargeDial[3];
  final TextView[] summaries = new TextView[3];
  int parentPage = HOME;
  boolean skipOpen;
  Button languageButton, take, configureDevice;
  TextView brief, peerHeading;

  String s(int key) {
    return getString(key);
  }

  String local(String value) {
    return UiText.local(this, value);
  }

  void goBack() {
    showPage(isMain(page) ? HOME : parentPage);
  }

  boolean isMain(int n) {
    return n == HOME || n == SETTINGS || n == DUAL;
  }

  private void addTab(LinearLayout bar, int index, int dest, int name, int icon) {
    Button b = button(bar, s(name), () -> showPage(dest));
    b.setGravity(Gravity.CENTER);
    b.setPadding(dp(3), dp(8), dp(3), dp(8));
    b.setMinHeight(dp(64));
    b.setTextSize(13);
    b.setCompoundDrawablesWithIntrinsicBounds(0, icon, 0, 0);
    b.setCompoundDrawablePadding(dp(3));
    b.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
    tabs[index] = b;
  }

  GradientDrawable rounded(int color, int radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(radius));
    return d;
  }

  void paintButton(Button b, int background, int color, int radius) {
    var ripple = android.content.res.ColorStateList.valueOf((color & 0xffffff) | 0x21000000);
    b.setBackground(
        new android.graphics.drawable.RippleDrawable(ripple, rounded(background, radius), null));
    b.setTextColor(color);
  }

  void row(String name, Runnable action) {
    Button b = button(name, action);
    b.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.chevron, 0);
    b.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(DIM));
    b.setMinHeight(dp(52));
    b.setTextColor(INK);
  }

  void note(String text) {
    TextView t = label(text, 13, DIM, false);
    t.setPadding(0, dp(4), 0, dp(8));
    section.addView(t);
  }

  void buildScreen() {
    accent = prefs.getInt("appColor", Palette.DEFAULT);
    INK = Palette.mix(accent, Color.BLACK, .74f);
    GREEN = Palette.mix(accent, Color.BLACK, .45f);
    DIM = Palette.mix(INK, Color.WHITE, .26f);
    PAPER = Palette.mix(accent, Color.WHITE, .935f);
    surface = Palette.mix(accent, Color.WHITE, .993f);
    MINT = Palette.ink(accent);
    sections.clear();
    group = HOME;
    LinearLayout shell = column();
    shell.setBackgroundColor(PAPER);
    shell.setOnApplyWindowInsetsListener(
        (v, i) -> {
          Insets bars =
              i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
          return i;
        });
    getWindow().setDecorFitsSystemWindows(false);
    setContentView(shell);
    LinearLayout header = new LinearLayout(this);
    header.setGravity(Gravity.CENTER_VERTICAL);
    header.setPadding(dp(20), dp(8), dp(16), dp(4));
    shell.addView(header, -1, -2);
    nav = button(header, s(R.string.back), this::goBack);
    nav.setMinWidth(dp(48));
    nav.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.back, 0, 0, 0);
    nav.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(GREEN));
    nav.setPadding(0, 0, dp(12), 0);
    nav.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
    title = label("", 25, INK, true);
    title.setAccessibilityHeading(true);
    header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
    scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    root = column();
    scroll.addView(root);
    root.setPadding(dp(16), 0, dp(16), dp(18));
    LinearLayout bar = new LinearLayout(this);
    bar.setPadding(dp(12), dp(6), dp(12), dp(6));
    bar.setGravity(Gravity.CENTER_VERTICAL);
    bar.setBackgroundColor(surface);
    shell.addView(bar, -1, -2);
    addTab(bar, 0, HOME, R.string.buds, R.drawable.buds);
    addTab(bar, 1, DUAL, R.string.dual, R.drawable.swap);
    addTab(bar, 2, SETTINGS, R.string.settings, R.drawable.sliders);

    section = card(accent);
    LinearLayout deviceRow = new LinearLayout(this);
    deviceRow.setGravity(Gravity.CENTER_VERTICAL);
    section.addView(deviceRow);
    deviceRow.addView(
        label("AirPods Pro 3", 21, MINT, true), new LinearLayout.LayoutParams(0, -2, 1));
    Button detail = button(deviceRow, s(R.string.details), () -> showPage(READINGS));
    detail.setTextColor(MINT);
    detail.setTextSize(13);
    detail.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    detail.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
    link = label("", 14, MINT, false);
    section.addView(link);
    LinearLayout battery = new LinearLayout(this);
    battery.setPadding(0, dp(18), 0, dp(15));
    section.addView(battery);
    int[] parts = {R.string.left, R.string.right, R.string.case_part};
    for (int i = 0; i < 3; i++) {
      LinearLayout col = column();
      col.setGravity(Gravity.CENTER_HORIZONTAL);
      battery.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
      dials[i] = new ChargeDial(this, i, MINT, accent);
      col.addView(dials[i], new LinearLayout.LayoutParams(-1, dp(68)));
      levels[i] = label("—", 23, MINT, true);
      levels[i].setGravity(Gravity.CENTER);
      levels[i].setMaxLines(1);
      levels[i].setAutoSizeTextTypeUniformWithConfiguration(
          12, 23, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
      col.addView(levels[i], -1, dp(34));
      TextView part = label(s(parts[i]), 13, MINT, false);
      part.setGravity(Gravity.CENTER);
      col.addView(part);
      summaries[i] = label("", 11, MINT, false);
      summaries[i].setGravity(Gravity.CENTER);
      col.addView(summaries[i]);
      col.setOnClickListener(v -> showPage(READINGS));
    }
    LinearLayout actions = new LinearLayout(this);
    section.addView(actions);
    take =
        button(
            actions,
            s(R.string.take),
            () ->
                permit(
                    () -> {
                      if (prefs.getString("pod", "").isEmpty()) {
                        choose(false);
                        return;
                      }
                      prefs.edit().remove("helpAt").apply();
                      manualSince = SystemClock.elapsedRealtime();
                      serviceAction("TAKE");
                    }));
    give = button(actions, s(R.string.give), () -> serviceAction("GIVE"));
    Button read = button(actions, s(R.string.refresh), () -> permit(this::readBattery));
    for (Button b : new Button[] {take, give, read}) {
      b.setGravity(Gravity.CENTER);
      b.setTextSize(14);
      b.setMinHeight(dp(48));
      b.setPadding(dp(4), dp(6), dp(4), dp(6));
      var lp = new LinearLayout.LayoutParams(0, -1, 1);
      if (b == read) lp.setMarginStart(dp(8));
      b.setLayoutParams(lp);
      paintButton(
          b, b == read ? Palette.mix(accent, MINT, .16f) : MINT, b == read ? MINT : accent, 15);
    }
    section = card(surface);
    heading(s(R.string.listening));
    LinearLayout modeRow = new LinearLayout(this);
    modeRow.setBaselineAligned(false);
    section.addView(modeRow);
    for (int mode = 2; mode <= 4; mode++) {
      int selected = mode;
      Button choice =
          button(
              modeRow,
              "",
              () ->
                  permit(
                      () ->
                          startForegroundService(
                              serviceIntent("MODE").putExtra("mode", selected))));
      choice.setGravity(Gravity.CENTER);
      choice.setTextSize(14);
      choice.setMinHeight(dp(52));
      choice.setPadding(dp(3), dp(7), dp(3), dp(7));
      choice.setMaxLines(1);
      choice.setAutoSizeTextTypeUniformWithConfiguration(
          9, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
      var lp = new LinearLayout.LayoutParams(0, -1, 1);
      if (mode != 2) lp.setMarginStart(dp(5));
      choice.setLayoutParams(lp);
      modeButtons[mode - 2] = choice;
    }
    modeStatus = label("", 13, DIM, false);
    modeStatus.setPadding(0, dp(10), 0, 0);
    section.addView(modeStatus);
    section = card(surface);
    brief = label("", 14, INK, false);
    section.addView(brief);
    configureDevice = button("", () -> showPage(DEVICES));

    group = DUAL;
    section = card(surface);
    heading(s(R.string.other_phone));
    peerHeading = label("", 19, GREEN, true);
    section.addView(peerHeading);
    peerButton = button("", () -> permit(() -> choose(true)));
    toggle(s(R.string.transfer_auto), "switch", false, true);
    handoffNote = label("", 14, DIM, false);
    section.addView(handoffNote);
    section = card(surface);
    heading(s(R.string.switching));
    transfer = label("", 15, INK, true);
    section.addView(transfer);
    peerStatus = label("", 13, DIM, false);
    section.addView(peerStatus);
    row(s(R.string.device_access), () -> showPage(DEVICES));
    row(s(R.string.diagnostics), () -> showPage(DIAGNOSTICS));

    group = SETTINGS;
    section = card(surface);
    heading(s(R.string.control));
    row(s(R.string.device_access), () -> showPage(DEVICES));
    row(s(R.string.wear_media), () -> showPage(MEDIA));
    section = card(surface);
    heading(s(R.string.personalize));
    languageButton = button("", this::showLanguages);
    languageButton.setTextColor(INK);
    languageButton.setMinHeight(dp(52));
    languageButton.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.chevron, 0);
    languageButton.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(DIM));
    row(s(R.string.widgets), () -> showPage(WIDGETS));
    row(s(R.string.interface_color), () -> pick(false));
    section = card(surface);
    row(s(R.string.diagnostics), () -> showPage(DIAGNOSTICS));
    row(s(R.string.about), () -> showPage(ABOUT));

    group = DEVICES;
    section = card(surface);
    heading(s(R.string.buds));
    podButton = button("", () -> permit(() -> choose(false)));
    association = button(s(R.string.manage_buds), () -> permit(() -> associate(false)));
    platform = label("", 13, DIM, false);
    section.addView(platform);
    button(s(R.string.pair_peer), () -> permit(() -> associate(true)));
    section = card(surface);
    heading(s(R.string.background));
    power =
        button(
            "",
            () -> {
              if (Monitor.active) {
                Monitor.markStopped(this);
                stopService(new Intent(this, Monitor.class));
                return;
              }
              permit(
                  () -> {
                    if (prefs.getString("pod", "").isEmpty()) {
                      choose(false);
                      return;
                    }
                    startMonitor();
                  });
            });
    toggle(s(R.string.background_auto), "autoBackground", true, false);
    toggle(s(R.string.auto_open), "autoOpen", true, false);
    toggle(s(R.string.restore), "restore", true, false);
    note(s(R.string.background_hint));
    section = card(surface);
    heading(s(R.string.system));
    scanPermission = button(s(R.string.scan_permission), this::requestFullScan);
    button(s(R.string.bt_settings), () -> openSettings(Settings.ACTION_BLUETOOTH_SETTINGS));
    button(
        s(R.string.app_settings),
        () ->
            startActivity(
                new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", getPackageName(), null))));
    group = MEDIA;
    section = card(surface);
    toggle(s(R.string.pause), "wear", true, false);
    toggle(s(R.string.resume), "resume", true, false);
    accessButton = button("", () -> openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
    note(s(R.string.media_hint));
    group = DIAGNOSTICS;
    section = card(surface);
    heading(s(R.string.inspect));
    connectionTest = label("", 14, DIM, false);
    section.addView(connectionTest);
    check = button(s(R.string.check), () -> permit(() -> serviceAction("CHECK")));
    section = card(surface);
    heading(s(R.string.diag_battery));
    scan = label("", 13, DIM, false);
    section.addView(scan);
    diagnosis = label("", 14, DIM, false);
    section.addView(diagnosis);
    button(s(R.string.system_read), () -> permit(() -> detail(0)));
    button(s(R.string.near), () -> permit(this::readBattery));
    probe = button(s(R.string.recheck), () -> serviceAction("PROBE"));
    systemModes = button(s(R.string.system_mode), this::systemModeMenu);
    section = card(surface);
    heading(s(R.string.keys));
    keyStatus = label("", 14, DIM, false);
    section.addView(keyStatus);
    requestKeys = button(s(R.string.get_keys), () -> serviceAction("KEYS"));
    manualKeys = button(s(R.string.enter_keys), this::enterKeys);

    group = WIDGETS;
    section = card(surface);
    heading(s(R.string.widget_size));
    note(s(R.string.widget_guide));
    for (int i = 0; i < BatteryWidget.PRESETS.length; i += 4) {
      LinearLayout row = new LinearLayout(this);
      section.addView(row);
      for (int n = i; n < i + 4 && n < BatteryWidget.PRESETS.length; n++) {
        BatteryWidget.Preset spec = BatteryWidget.PRESETS[n];
        Button pin = button(row, spec.label(), () -> BatteryWidget.pin(this, spec));
        pin.setGravity(Gravity.CENTER);
        pin.setTextSize(14);
        var lp = new LinearLayout.LayoutParams(0, dp(50), 1);
        lp.setMargins(dp(2), dp(3), dp(2), dp(3));
        pin.setLayoutParams(lp);
        paintButton(pin, PAPER, GREEN, 13);
      }
    }
    section = card(surface);
    button(s(R.string.widget_color), () -> pick(true));
    note(s(R.string.widget_hint));

    group = ABOUT;
    section = card(surface);
    heading(s(R.string.app_name));
    note(s(R.string.about_text));
    button(s(R.string.license), this::showProjectLicense);
    button(s(R.string.third_party), this::showLicenses);
    group = READINGS;
    section = card(surface);
    for (int i = 0; i < 3; i++) {
      heading(s(parts[i]));
      details[i] = label("", 14, DIM, false);
      details[i].setPadding(0, 0, 0, dp(16));
      section.addView(details[i]);
    }
    last = label("", 13, GREEN, true);
    section.addView(last);
    button(s(R.string.refresh), () -> permit(this::readBattery));
    showPage(page);
  }

  void showLanguages() {
    String[] names = Languages.labels(this);
    Palette.tintDialog(
        new AlertDialog.Builder(this)
            .setTitle(s(R.string.language))
            .setSingleChoiceItems(
                names,
                Languages.current(this),
                (dialog, which) -> {
                  dialog.dismiss();
                  Languages.select(this, which);
                })
            .setNegativeButton(android.R.string.cancel, null)
            .show(),
        accent);
  }

  void showPage(int n) {
    if (!isMain(n) && isMain(page)) parentPage = page;
    page = n;
    for (var e : sections.entrySet())
      e.getKey().setVisibility(e.getValue() == page ? View.VISIBLE : View.GONE);
    int[] titles = {
      R.string.brand,
      R.string.settings,
      R.string.diagnostics,
      R.string.dual,
      R.string.device_access,
      R.string.wear_media,
      R.string.widgets,
      R.string.about,
      R.string.battery_details
    };
    title.setText(titles[n]);
    nav.setVisibility(isMain(page) ? View.GONE : View.VISIBLE);
    int which = isMain(page) ? page : parentPage;
    for (int i = 0; i < 3; i++) {
      boolean on = which == new int[] {HOME, DUAL, SETTINGS}[i];
      Button b = tabs[i];
      b.setSelected(on);
      b.setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
      b.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(on ? GREEN : DIM));
      paintButton(b, on ? PAPER : Color.TRANSPARENT, on ? GREEN : DIM, 18);
    }
    if (page != HOME && !backRegistered) {
      getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, back);
      backRegistered = true;
    }
    if (page == HOME && backRegistered) {
      getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
      backRegistered = false;
    }
    scroll.scrollTo(0, 0);
    render();
  }

  void showProjectLicense() {
    showNotice(
        s(R.string.license),
        "GPL-3.0.txt",
        s(R.string.app_name)
            + " · 0.5.4\nGPL-3.0-only\n"
            + s(R.string.license_text)
            + "\nPodsLink-0.5.4-source.zip\n\n");
  }

  void showLicenses() {
    showNotice(s(R.string.third_party), "THIRD_PARTY_NOTICES.txt", "");
  }

  private void showNotice(String heading, String asset, String preface) {
    String notice;
    try (var stream = getAssets().open(asset)) {
      notice = preface + new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    } catch (java.io.IOException e) {
      notice = preface + s(R.string.license_error);
    }
    Palette.tintDialog(
        new AlertDialog.Builder(this)
            .setTitle(heading)
            .setMessage(notice)
            .setPositiveButton(s(R.string.close), null)
            .show(),
        accent);
  }

  void pick(boolean widget) {
    String key = widget ? "widgetColor" : "appColor";
    Palette.choose(
        this,
        widget ? s(R.string.widget_color) : s(R.string.interface_color),
        prefs.getInt(key, Palette.DEFAULT),
        color -> {
          prefs.edit().putInt(key, color).apply();
          if (widget) BatteryWidget.refresh(this);
          else buildScreen();
        });
  }

  void systemModeMenu() {
    String[] items = {
      local(ListenMode.name(2)), local(ListenMode.name(3)), local(ListenMode.name(4))
    };
    Palette.tintDialog(
        new AlertDialog.Builder(this)
            .setTitle(s(R.string.mode_pick))
            .setItems(items, (d, n) -> permit(() -> detail(n + 2)))
            .setNegativeButton(s(R.string.cancel), null)
            .show(),
        accent);
  }

  private void detail(int mode) {
    String mac = prefs.getString("pod", "");
    if (!BluetoothAdapter.checkBluetoothAddress(mac)) {
      choose(false);
      return;
    }
    if (SystemDetail.bound == null) {
      Palette.tintDialog(
          new AlertDialog.Builder(this)
              .setTitle(s(R.string.system_details))
              .setMessage(s(R.string.access_info))
              .setPositiveButton(
                  s(R.string.enable_access),
                  (d, w) -> openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS))
              .setNeutralButton(s(R.string.manual_view), (d, w) -> openHeadset(mac))
              .setNegativeButton(s(R.string.cancel), null)
              .show(),
          accent);
      return;
    }
    if (!SystemDetail.begin(mac, mode)) {
      toast(s(R.string.confirm_pair));
      return;
    }
    openHeadset(mac);
  }

  private void openHeadset(String mac) {
    Bundle args = new Bundle();
    args.putString("device_address", mac);
    Intent i =
        new Intent("com.android.settings.BLUETOOTH_DEVICE_DETAIL_SETTINGS")
            .setPackage("com.android.settings")
            .putExtra(":settings:show_fragment_args", args)
            .putExtra("device_address", mac);
    try {
      startActivity(i);
    } catch (ActivityNotFoundException | SecurityException e) {
      toast(s(R.string.tap_settings));
      openSettings(Settings.ACTION_BLUETOOTH_SETTINGS);
    }
  }

  void readBattery() {
    if (prefs.getString("pod", "").isEmpty()) {
      choose(false);
      return;
    }
    if (!fullScanAllowed()) {
      serviceAction("BATTERY");
      requestFullScan();
      return;
    }
    if (!getSystemService(android.location.LocationManager.class).isLocationEnabled()) {
      serviceAction("BATTERY");
      openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
      return;
    }
    serviceAction("BATTERY");
    askNotifications();
  }

  void heading(String text) {
    TextView t = label(text, 20, INK, true);
    t.setAccessibilityHeading(true);
    t.setPadding(0, 0, 0, dp(7));
    section.addView(t);
  }

  int dp(float n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  LinearLayout column() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  LinearLayout card(int color) {
    LinearLayout c = column();
    GradientDrawable g = new GradientDrawable();
    g.setColor(color);
    g.setCornerRadius(dp(21));
    c.setBackground(g);
    c.setPadding(dp(16), dp(15), dp(16), dp(15));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.topMargin = dp(12);
    root.addView(c, lp);
    sections.put(c, group);
    return c;
  }

  TextView label(String s, int size, int color, boolean bold) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextColor(color);
    t.setTextSize(size);
    if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
    return t;
  }

  Button button(String s, Runnable action) {
    return button(section, s, action);
  }

  Button button(LinearLayout parent, String s, Runnable action) {
    Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
    b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    b.setAllCaps(false);
    b.setMinWidth(0);
    b.setMinimumWidth(0);
    b.setMinHeight(dp(48));
    b.setSingleLine(false);
    b.setPadding(dp(2), 0, dp(2), 0);
    b.setTextColor(GREEN);
    b.setTextSize(15);
    b.setText(s);
    b.setOnClickListener(v -> action.run());
    parent.addView(b);
    return b;
  }

  void toggle(String text, String key, boolean initial, boolean restart) {
    Switch s = new Switch(this);
    s.setText(text);
    s.setTextColor(INK);
    s.setTextSize(15);
    s.setMinHeight(dp(52));
    s.setSwitchPadding(dp(10));
    int[][] states = {{android.R.attr.state_checked}, {}};
    int control = Palette.mix(accent, Color.BLACK, .32f);
    s.setThumbTintList(
        new android.content.res.ColorStateList(states, new int[] {control, 0xff777777}));
    s.setTrackTintList(
        new android.content.res.ColorStateList(
            states, new int[] {Palette.mix(control, surface, .42f), 0xffc5c5c5}));
    s.setChecked(prefs.getBoolean(key, initial));
    section.addView(s);
    s.setOnCheckedChangeListener(
        (v, checked) -> {
          prefs.edit().putBoolean(key, checked).apply();
          if (key.equals("restore") || key.equals("autoBackground")) Presence.configure(this);
          if (key.equals("wear") && Monitor.visibilityChanged != null)
            Monitor.visibilityChanged.run();
          if (restart && Monitor.active && Store.bluetoothAllowed(this)) startMonitor();
          render();
        });
  }

  void render() {
    if (power == null || platform == null) return;
    boolean active = Monitor.active, connected = Monitor.connected;
    boolean dual = prefs.getBoolean("switch", false),
        hasPeer = !prefs.getString("peer", "").isEmpty();
    boolean chosen = !prefs.getString("pod", "").isEmpty();
    boolean authorized = chosen && managed();
    String peer = prefs.getString("peerName", s(R.string.no_device));
    link.setText(s(connected ? R.string.connected : active ? R.string.waiting : R.string.offline));
    for (int i = 0; i < 3; i++) {
      String key = Store.PARTS[i];
      String level = Store.battery(prefs, key);
      boolean stale = prefs.contains(key) && !Store.live(prefs, key);
      boolean charging =
          prefs.getBoolean(key + "ChargeKnown", true) && prefs.getBoolean(key + "Charging", false);
      levels[i].setText(level);
      summaries[i].setVisibility(stale ? View.VISIBLE : View.GONE);
      summaries[i].setText(s(R.string.previous));
      levels[i].setContentDescription(level + (charging ? " · " + local("充电中") : ""));
      dials[i].setLevel(prefs.getInt(key, -1), stale, charging);
      details[i].setText(
          (prefs.contains(key) ? level + "  ·  " : "") + local(Store.detail(prefs, key)));
    }
    take.setVisibility(connected && dual && hasPeer ? View.GONE : View.VISIBLE);
    take.setText(
        s(!chosen ? R.string.select_buds : connected ? R.string.connected_short : R.string.take));
    take.setEnabled(!connected || !chosen);
    give.setVisibility(connected && dual && hasPeer ? View.VISIBLE : View.GONE);
    String action = local(prefs.getString("transferNote", ""));
    brief.setText(
        !chosen
            ? s(R.string.first_setup)
            : !authorized
                ? s(R.string.need_access)
                : !active
                    ? s(R.string.need_monitor)
                    : !action.isEmpty()
                        ? action
                        : dual && hasPeer
                            ? s(R.string.dual) + "  ·  " + peer
                            : s(R.string.bg_ready));
    configureDevice.setVisibility(!chosen || !authorized || !active ? View.VISIBLE : View.GONE);
    configureDevice.setText(s(R.string.device_access));
    modeStatus.setText(local(connected ? Monitor.modeNote : "连接耳机后可检测听音模式"));
    check.setEnabled(dual && hasPeer && active);
    peerHeading.setText(peer);
    handoffNote.setText(s(R.string.dual_hint));
    peerButton.setText(s(hasPeer ? R.string.change_phone : R.string.choose_phone));
    String state =
        !dual
            ? s(R.string.dual_off)
            : !hasPeer
                ? s(R.string.choose_phone)
                : !active
                    ? s(R.string.need_monitor)
                    : action.isEmpty() ? s(R.string.wait_play) : action;
    transfer.setText(state);
    peerStatus.setText(dual && hasPeer && active ? local(Monitor.peerNote) : "");
    peerStatus.setVisibility(dual && hasPeer && active ? View.VISIBLE : View.GONE);
    connectionTest.setText(
        s(R.string.manage_short)
            + " · "
            + s(authorized ? R.string.granted : R.string.denied)
            + "\n"
            + s(R.string.media_control)
            + " · "
            + s(Store.playerAccess(this) ? R.string.granted : R.string.denied)
            + "\n"
            + state
            + "\n"
            + local(Monitor.peerNote));
    if (page == DIAGNOSTICS) {
      diagnosis.setText(
          Build.MANUFACTURER
              + " "
              + Build.MODEL
              + " · Android "
              + Build.VERSION.RELEASE
              + "\n"
              + s(R.string.scan_permission)
              + " · "
              + s(fullScanAllowed() ? R.string.granted : R.string.denied)
              + "\n"
              + s(R.string.location)
              + " · "
              + s(
                  getSystemService(android.location.LocationManager.class).isLocationEnabled()
                      ? R.string.on
                      : R.string.off)
              + "\n"
              + local(prefs.getString("probeNote", "尚未运行近场检测"))
              + "\n"
              + local(prefs.getString("basNote", "尚无标准电量读数"))
              + "\n"
              + local(prefs.getString("detailNote", ""))
              + "\n"
              + local(Monitor.modeNote)
              + "\n"
              + local(prefs.getString("restoreNote", "")));
      keyStatus.setText(local(keysText()));
    }
    requestKeys.setEnabled(connected);
    manualKeys.setEnabled(chosen);
    scanPermission.setVisibility(fullScanAllowed() ? View.GONE : View.VISIBLE);
    probe.setEnabled(connected);
    systemModes.setEnabled(connected);
    for (int i = 0; i < modeButtons.length; i++) {
      Button b = modeButtons[i];
      boolean current = connected && Monitor.confirmedMode == i + 2;
      String mode = local(ListenMode.name(i + 2));
      b.setText((current ? "✓ " : "") + (i == 1 ? s(R.string.ambient_short) : mode));
      b.setContentDescription(mode + (current ? " · " + s(R.string.selected) : ""));
      b.setEnabled(connected);
      b.setSelected(current);
      paintButton(b, current ? accent : PAPER, current ? MINT : connected ? INK : DIM, 15);
    }
    long at = prefs.getLong("readAt", 0), systemAt = prefs.getLong("systemAt", 0);
    String summary = at == 0 ? s(R.string.no_parts) : s(R.string.last_read) + "  " + Store.time(at);
    if (systemAt > 0)
      summary +=
          "\n"
              + s(R.string.total)
              + "  "
              + prefs.getInt("systemLevel", 0)
              + "% · "
              + Store.time(systemAt);
    last.setText(summary);
    podButton.setText(
        s(R.string.select_buds) + "   " + prefs.getString("podName", s(R.string.no_device)));
    power.setText(s(active ? R.string.stop : R.string.start));
    scan.setText(
        active ? local(prefs.getString("scanNote", "后台监听中，等待蓝牙或播放事件")) : s(R.string.first_setup));
    accessButton.setText(
        s(Store.playerAccess(this) ? R.string.media_manage : R.string.media_allow));
    platform.setText(s(authorized ? R.string.has_access : R.string.need_access));
    languageButton.setText(
        s(R.string.language) + "   ·   " + Languages.labels(this)[Languages.current(this)]);
    if (manualSince > 0
        && SystemClock.elapsedRealtime() - manualSince < 35_000
        && prefs.getLong("helpAt", 0) >= manualSince) {
      manualSince = 0;
      try {
        if (android.media.MediaRouter2.getInstance(this).showSystemOutputSwitcher()) return;
      } catch (RuntimeException ignored) {
      }
      openSettings(Settings.ACTION_BLUETOOTH_SETTINGS);
    }
  }

  private boolean managed() {
    String mac = prefs.getString("pod", "");
    try {
      return !mac.isEmpty() && Presence.association(this, mac) >= 0;
    } catch (RuntimeException ex) {
      return false;
    }
  }

  private boolean fullScanAllowed() {
    return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == 0;
  }

  private void requestFullScan() {
    Palette.tintDialog(
        new AlertDialog.Builder(this)
            .setTitle(s(R.string.scan_permission))
            .setMessage(s(R.string.scan_info))
            .setPositiveButton(
                s(R.string.proceed),
                (d, w) ->
                    requestPermissions(
                        new String[] {
                          Manifest.permission.ACCESS_COARSE_LOCATION,
                          Manifest.permission.ACCESS_FINE_LOCATION
                        },
                        12))
            .setNegativeButton(s(R.string.cancel), null)
            .show(),
        accent);
  }

  private Intent serviceIntent(String action) {
    return new Intent(this, Monitor.class)
        .setAction(action)
        .putExtra("fullScan", fullScanAllowed());
  }

  private void serviceAction(String action) {
    startForegroundService(serviceIntent(action));
  }

  private String keysText() {
    String mac = prefs.getString("pod", "");
    return "身份密钥 IRK · "
        + (Vault.saved(prefs, mac, 1) ? "已保存" : "未获取")
        + "\n加密密钥 ENC · "
        + (Vault.saved(prefs, mac, 4) ? "已保存" : "未获取")
        + (Monitor.keyNote.isEmpty() ? "" : "\n" + Monitor.keyNote);
  }

  private EditText keyInput(LinearLayout form, String title) {
    form.addView(label(title, 14, INK, true));
    EditText field = new EditText(this);
    field.setSingleLine();
    field.setInputType(
        android.text.InputType.TYPE_CLASS_TEXT
            | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
    field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
    field.setSaveEnabled(false);
    field.setHint(s(R.string.key_format));
    field.setTextSize(15);
    form.addView(field);
    return field;
  }

  private void enterKeys() {
    String mac = prefs.getString("pod", "");
    if (mac.isEmpty()) return;
    LinearLayout form = column();
    form.setPadding(dp(20), dp(12), dp(20), 0);
    EditText irk = keyInput(form, s(R.string.irk));
    EditText enc = keyInput(form, s(R.string.enc));
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle(s(R.string.key_title))
            .setView(form)
            .setPositiveButton(s(R.string.save), null)
            .setNegativeButton(s(R.string.cancel), null)
            .setNeutralButton(
                s(R.string.remove_keys),
                (d, w) ->
                    Palette.tintDialog(
                        new AlertDialog.Builder(this)
                            .setMessage(s(R.string.confirm_delete))
                            .setNegativeButton(s(R.string.cancel), null)
                            .setPositiveButton(
                                s(R.string.clear),
                                (dialogue, which) -> {
                                  Vault.forget(prefs, mac);
                                  Monitor.keyNote = "已清除本机保存的密钥";
                                  render();
                                })
                            .show(),
                        accent))
            .create();
    dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    dialog.setOnShowListener(
        shown ->
            dialog
                .getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(
                    v -> {
                      byte[][] values = new byte[2][];
                      EditText[] fields = {irk, enc};
                      for (int i = 0; i < fields.length; i++) {
                        String value = fields[i].getText().toString().trim();
                        if (value.isEmpty()) continue;
                        try {
                          values[i] = PodKeys.parse(value);
                        } catch (IllegalArgumentException ex) {
                          fields[i].setError(s(R.string.invalid_key));
                          return;
                        }
                      }
                      if (values[0] == null && values[1] == null) {
                        irk.setError(s(R.string.one_key));
                        return;
                      }
                      if (!Vault.save(prefs, mac, values[0], values[1])) {
                        toast(s(R.string.save_failed));
                        return;
                      }
                      Monitor.keyNote = "已保存输入的密钥";
                      dialog.dismiss();
                      render();
                    }));
    dialog.show();
    Palette.tintDialog(dialog, accent);
  }

  private void connectOnOpen() {
    if (!prefs.getBoolean("explicitStop", false)
        && prefs.getBoolean("autoOpen", true)
        && !prefs.getString("pod", "").isEmpty()
        && Store.bluetoothAllowed(this)) {
      serviceAction("OPEN");
      askNotifications();
    }
  }

  @Override
  public void onStart() {
    super.onStart();
    if (!skipOpen) connectOnOpen();
    skipOpen = false;
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    if ("WIDGET".equals(intent.getAction())) {
      parentPage = HOME;
      page = HOME;
      showPage(READINGS);
    }
  }

  void startMonitor() {
    serviceAction("RELOAD");
    askNotifications();
  }

  private void askNotifications() {
    if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != 0
        && !prefs.getBoolean("notified", false)) {
      prefs.edit().putBoolean("notified", true).apply();
      requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 10);
    }
  }

  void permit(Runnable r) {
    if (Store.bluetoothAllowed(this)) {
      r.run();
      return;
    }
    afterPermission = r;
    requestPermissions(
        new String[] {Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN},
        9);
  }

  @Override
  public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
    super.onRequestPermissionsResult(request, permissions, grants);
    if (request == 12) {
      if (fullScanAllowed()) readBattery();
      else if (!fullScanAllowed()) toast(s(R.string.scan_denied));
      render();
      return;
    }
    if (request != 9) return;
    Runnable then = afterPermission;
    afterPermission = null;
    if (then != null && Store.bluetoothAllowed(this)) then.run();
    else toast(s(R.string.nearby_required));
  }

  void choose(boolean phone) {
    BluetoothManager bm = getSystemService(BluetoothManager.class);
    BluetoothAdapter a = bm == null ? null : bm.getAdapter();
    if (a == null || !a.isEnabled()) {
      openSettings(Settings.ACTION_BLUETOOTH_SETTINGS);
      return;
    }
    List<BluetoothDevice> devices = new ArrayList<>(a.getBondedDevices());
    String excluded = prefs.getString(phone ? "pod" : "peer", "");
    devices.removeIf(d -> d.getAddress().equals(excluded));
    devices.sort(Comparator.comparing(d -> String.valueOf(d.getName())));
    if (devices.isEmpty()) {
      toast(s(R.string.pair_first));
      openSettings(Settings.ACTION_BLUETOOTH_SETTINGS);
      return;
    }
    String[] names = new String[devices.size()];
    for (int i = 0; i < names.length; i++) {
      BluetoothDevice d = devices.get(i);
      names[i] =
          (d.getName() == null ? s(R.string.bt_device) : d.getName())
              + "   ·   "
              + d.getAddress().substring(12);
    }
    Palette.tintDialog(
        new AlertDialog.Builder(this)
            .setTitle(phone ? s(R.string.choose_phone) : s(R.string.choose_pro))
            .setItems(
                names,
                (dialog, i) -> {
                  BluetoothDevice d = devices.get(i);
                  String key = phone ? "peer" : "pod";
                  SharedPreferences.Editor edit = prefs.edit();
                  if (!phone && !d.getAddress().equals(prefs.getString("pod", "")))
                    Store.forgetReadings(edit);
                  edit.putString(key, d.getAddress())
                      .putString(key + "Name", names[i])
                      .remove("transferNote")
                      .apply();
                  if (Monitor.active) startMonitor();
                  if (!phone) connectOnOpen();
                  BatteryWidget.refresh(this);
                  render();
                })
            .setNegativeButton(s(R.string.cancel), null)
            .show(),
        accent);
  }

  void associate(boolean peer) {
    String mac = prefs.getString(peer ? "peer" : "pod", "");
    if (mac.isEmpty()) {
      toast(peer ? s(R.string.choose_peer_first) : s(R.string.choose_pod_first));
      return;
    }
    CompanionDeviceManager m = getSystemService(CompanionDeviceManager.class);
    if (m == null) {
      toast(s(R.string.no_cdm));
      return;
    }
    if (Presence.association(this, mac) >= 0) {
      toast(peer ? s(R.string.allow_other) : s(R.string.allow_pod));
      return;
    }
    AssociationRequest req =
        new AssociationRequest.Builder()
            .addDeviceFilter(new BluetoothDeviceFilter.Builder().setAddress(mac).build())
            .setSingleDevice(true)
            .build();
    CompanionDeviceManager.Callback callback =
        new CompanionDeviceManager.Callback() {
          @Override
          public void onAssociationPending(IntentSender sender) {
            try {
              startIntentSenderForResult(sender, 11, null, 0, 0, 0);
            } catch (IntentSender.SendIntentException ex) {
              toast(s(R.string.permission_error));
            }
          }

          @Override
          public void onAssociationCreated(AssociationInfo info) {
            Presence.configure(Home.this);
            render();
            toast(peer ? s(R.string.other_ok) : s(R.string.pod_ok));
          }

          @Override
          public void onFailure(CharSequence reason) {
            toast(peer ? s(R.string.visible_retry) : s(R.string.case_retry));
          }
        };
    try {
      m.associate(req, getMainExecutor(), callback);
    } catch (RuntimeException ex) {
      toast(s(R.string.bt_error));
    }
  }

  void openSettings(String action) {
    try {
      startActivity(new Intent(action));
    } catch (ActivityNotFoundException ex) {
      startActivity(new Intent(Settings.ACTION_SETTINGS));
    }
  }

  void toast(String text) {
    Toast.makeText(this, text, Toast.LENGTH_LONG).show();
  }

  @Override
  public void onResume() {
    super.onResume();
    resumed = true;
    Monitor.uiChanged = this::invalidateState;
    if (Monitor.visibilityChanged != null) Monitor.visibilityChanged.run();
    prefs.registerOnSharedPreferenceChangeListener(changed);
    if (PlayerAccess.changed != null) PlayerAccess.changed.run();
    render();
  }

  @Override
  public void onPause() {
    manualSince = 0;
    resumed = false;
    Monitor.uiChanged = null;
    if (Monitor.visibilityChanged != null) Monitor.visibilityChanged.run();
    prefs.unregisterOnSharedPreferenceChangeListener(changed);
    main.removeCallbacks(paint);
    super.onPause();
  }
}
