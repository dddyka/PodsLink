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
  int INK, actionColor, DIM, canvasColor, onAccent, accent, surface;
  int page, group;
  Appearance appearance;
  private Backdrop backdrop;
  private WallpaperGlass wallpaper;
  private View hero;
  SharedPreferences prefs;
  TextView message;
  private boolean waitingForPower;
  private long readStarted;
  private final long[] previousRead = new long[Store.PARTS.length];
  private long previousSystem, latestAction;
  private String lastStatus = "";
  private final Runnable hideMessage = () -> Motion.hide(message, true);
  private final Runnable readTimeout =
      () -> {
        if (waitingForPower) {
          waitingForPower = false;
          feedback(
              s(
                  Store.newest(prefs) > 0 || prefs.contains("systemLevel")
                      ? R.string.read_missing
                      : R.string.read_empty));
        }
      };

  void feedback(String text) {
    if (message == null || !resumed || text == null || text.isBlank()) return;
    main.removeCallbacks(hideMessage);
    message.setText(text);
    Motion.notice(message, dp(8));
    main.postDelayed(hideMessage, Math.max(2600, Math.min(5200, text.length() * 90)));
  }

  private void waitForPower() {
    waitingForPower = true;
    for (int i = 0; i < Store.PARTS.length; i++) {
      previousRead[i] = prefs.getLong(Store.PARTS[i] + "At", 0);
    }
    previousSystem = prefs.getLong("systemAt", 0);
    main.removeCallbacks(readTimeout);
    main.postDelayed(readTimeout, 13500);
    feedback(s(R.string.read_pending));
  }

  private boolean receivedReading() {
    for (int i = 0; i < Store.PARTS.length; i++) {
      String part = Store.PARTS[i];
      if (prefs.getLong(part + "At", 0) > previousRead[i]
          && prefs.getBoolean(part + "Live", false)
          && prefs.getInt(part + "Rank", 0) != 5) return true;
    }
    return !prefs.getBoolean("systemCached", false)
        && prefs.getLong("systemAt", 0) > previousSystem;
  }

  private void resultFeedback(boolean requesting, String action) {
    long stamp = prefs.getLong("transferTime", 0);
    if (waitingForPower && receivedReading()) {
      waitingForPower = false;
      main.removeCallbacks(readTimeout);
      feedback(s(R.string.read_done));
    }
    if (stamp != latestAction || !lastStatus.equals(action)) {
      latestAction = stamp;
      lastStatus = action;
      if (resumed
          && !requesting
          && stamp > 0
          && System.currentTimeMillis() - stamp >= 0
          && System.currentTimeMillis() - stamp < 1800
          && (page == DUAL || page == HOME)) feedback(action);
    }
  }

  private GradientDrawable monitorDot;
  StylePicker widgetPicker;
  int previewIndex = 10;
  int permissionPreset = -1;
  boolean widgetViaAppearance;
  int diagnosticsOrigin = -1;
  final View[] appChoices = new View[4], widgetChoices = new View[4];
  boolean resumed, backRegistered;
  final Map<View, Integer> sections = new LinkedHashMap<>();
  ScrollView scroll;
  TextView title, diagnosis, handoffNote;
  Button nav;
  LinearLayout header;
  ImageButton themeButton;
  Switch autoTheme;
  ImageView hereDevice, peerDevice;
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
  Button openBluetooth;
  TextView remoteRoute, localRoute, remotePermission, radioSummary, monitorBadge, deviceName;
  TextView noticeGuide, fallbackHint;
  final TextView[] radioValues = new TextView[5];
  Button notificationButton,
      mediaShortcut,
      dualAction,
      quickPeer,
      radioButton,
      testsButton,
      keysButton;
  Switch homeAuto, dualAuto, statusToggle, idleToggle;
  private boolean binding;
  private final Runnable refreshVisible = this::invalidateState;

  @Override
  public void onCreate(Bundle state) {
    prefs = Store.of(this);
    setTheme(
        Appearance.forDisplay(this, prefs, false).dark ? R.style.NightTheme : R.style.DayTheme);
    super.onCreate(state);
    wallpaper = new WallpaperGlass(getWindow(), dp(6));
    page =
        state == null
            ? ("WIDGET".equals(getIntent().getAction()) ? READINGS : HOME)
            : state.getInt("page", HOME);
    parentPage = state == null ? 0 : state.getInt("parentPage", 0);
    skipOpen = state != null;
    if (state != null) {
      previewIndex = state.getInt("previewIndex", 10);
      permissionPreset = state.getInt("permissionPreset", -1);
      widgetViaAppearance = state.getBoolean("widgetViaAppearance");
      diagnosticsOrigin = state.getInt("diagOrigin", -1);
    }
    buildScreen();
    if (state != null) restorePosition(state.getInt("scrollY", 0));
    LocaleRefresh.sync(this);
  }

  @Override
  protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    out.putInt("page", page);
    out.putInt("scrollY", scroll.getScrollY());
    out.putInt("previewIndex", previewIndex);
    out.putInt("permissionPreset", permissionPreset);
    out.putBoolean("widgetViaAppearance", widgetViaAppearance);
    out.putInt("diagOrigin", diagnosticsOrigin);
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
      READINGS = 8,
      RULES = 9,
      RADIO = 10,
      PROBES = 11,
      KEYS = 12,
      APPEARANCE = 13;
  static final int[] TAB_ORDER = {HOME, DUAL, SETTINGS};
  BottomTabs bottomTabs;

  static int tabIndex(int page) {
    return page == DUAL ? 1 : page == SETTINGS ? 2 : 0;
  }

  final Button[] tabs = new Button[3];
  final ChargeDial[] dials = new ChargeDial[3];
  final TextView[] summaries = new TextView[3];
  int parentPage = HOME;
  boolean skipOpen, openOnResume;
  Button languageButton, take, configureDevice;
  TextView brief, peerHeading;

  String s(int key) {
    return getString(key);
  }

  String local(String value) {
    return UiText.local(this, value);
  }

  private final int[] menuOffsets = new int[APPEARANCE + 1];

  private void returnTo(int destination) {
    showPage(destination);
    if (menuOffsets[destination] > 0) restorePosition(menuOffsets[destination]);
  }

  void goBack() {
    if (page == DIAGNOSTICS && (diagnosticsOrigin == RULES || diagnosticsOrigin == DEVICES)) {
      returnTo(diagnosticsOrigin);
      return;
    }
    if (page == WIDGETS && widgetViaAppearance) {
      returnTo(APPEARANCE);
      return;
    }
    if (isMain(page)) {
      showPage(HOME);
      return;
    }
    returnTo(page == RADIO || page == PROBES || page == KEYS ? DIAGNOSTICS : parentPage);
  }

  boolean isMain(int n) {
    return n == HOME || n == SETTINGS || n == DUAL;
  }

  private void addTab(LinearLayout bar, int index, int dest, int name, int icon) {
    Button b = button(bar, s(name), () -> showPage(dest));
    b.setGravity(Gravity.CENTER);
    b.setPadding(dp(3), dp(6), dp(3), dp(6));
    b.setMinHeight(dp(appearance.simple ? 60 : 55));
    b.setMaxLines(2);
    b.setTextSize(13);
    b.setCompoundDrawablesWithIntrinsicBounds(0, icon, 0, 0);
    b.setCompoundDrawablePadding(dp(3));
    b.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
    bottomTabs.prepare(b);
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
    if (b.getStateListAnimator() == null && b.getForeground() == null) Motion.press(b);
  }

  Button row(String name, Runnable action) {
    Button b = button(name, action);
    b.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.chevron, 0);
    b.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(DIM));
    b.setMinHeight(dp(group == SETTINGS ? 48 : 52));
    b.setTextColor(INK);
    b.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
    return b;
  }

  void groupTitle(int key) {
    TextView heading = label(s(key), 13, actionColor, true);
    heading.setAccessibilityHeading(true);
    heading.setPadding(dp(2), dp(5), dp(2), dp(3));
    section.addView(heading, -1, -2);
  }

  private void divider() {
    View line = new View(this);
    line.setBackgroundColor(Appearance.alpha(INK, appearance.dark ? 32 : 23));
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Math.max(1, dp(.65f)));
    p.setMargins(0, dp(6), 0, dp(6));
    section.addView(line, p);
  }

  private void endpoint(String text, boolean here) {
    LinearLayout line = new LinearLayout(this);
    line.setGravity(Gravity.CENTER_VERTICAL);
    line.setPadding(0, dp(5), 0, dp(5));
    section.addView(line, -1, -2);
    ImageView device = new ImageView(this);
    device.setImageResource(here ? R.drawable.phone : R.drawable.swap);
    device.setPadding(dp(10), dp(10), dp(10), dp(10));
    device.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    line.addView(device, dp(44), dp(44));
    LinearLayout labels = column();
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
    lp.setMarginStart(dp(13));
    line.addView(labels, lp);
    TextView who = label(text, 13, DIM, false);
    who.setMaxLines(2);
    who.setEllipsize(android.text.TextUtils.TruncateAt.END);
    labels.addView(who, -1, -2);
    TextView state = label("", 16, INK, true);
    state.setPadding(0, dp(4), 0, 0);
    labels.addView(state, -1, -2);
    if (here) {
      hereDevice = device;
      localRoute = state;
    } else {
      peerDevice = device;
      peerHeading = who;
      remoteRoute = state;
    }
  }

  private void highlightDevice(ImageView device, boolean connected) {
    if (device.getTag() != null && device.isSelected() == connected) return;
    device.setTag(Boolean.TRUE);
    device.setSelected(connected);
    device.setBackground(rounded(connected ? accent : appearance.tint, 16));
    device.setImageTintList(
        android.content.res.ColorStateList.valueOf(connected ? onAccent : actionColor));
  }

  Button menu(int name, int icon, int dest) {
    Button item = row(s(name), () -> showPage(dest));
    decorate(item, icon);
    return item;
  }

  private void decorate(Button item, int icon) {
    item.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, R.drawable.chevron, 0);
    item.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(actionColor));
    item.setCompoundDrawablePadding(dp(12));
  }

  Switch addNightSwitch() {
    Switch control = makeSwitch(s(R.string.night_auto), Appearance.auto(prefs));
    control.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.mode_moon, 0, 0, 0);
    control.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(actionColor));
    control.setCompoundDrawablePadding(dp(12));
    control.setOnCheckedChangeListener(
        (v, on) ->
            switchMode(
                on
                    ? Appearance.Mode.AUTO
                    : (appearance.dark ? Appearance.Mode.DARK : Appearance.Mode.LIGHT)));
    return control;
  }

  void switchMode(Appearance.Mode mode) {
    if (mode == Appearance.mode(prefs)) return;
    Appearance.setMode(prefs, mode);
    applyLook(false);
  }

  void showModes() {
    var choices = Appearance.Mode.values();
    String[] names = new String[choices.length];
    for (int i = 0; i < choices.length; i++) names[i] = s(choices[i].title);
    Palette.tintDialog(
        new AlertDialog.Builder(this)
            .setTitle(s(R.string.display_mode))
            .setSingleChoiceItems(
                names,
                Appearance.mode(prefs).ordinal(),
                (dialog, choice) -> {
                  dialog.dismiss();
                  switchMode(choices[choice]);
                })
            .setNegativeButton(android.R.string.cancel, null)
            .show(),
        accent);
  }

  private void appBar(LinearLayout shell) {
    header = new LinearLayout(this);
    header.setBackgroundColor(canvasColor);
    header.setBaselineAligned(false);
    header.setClipChildren(true);
    header.setGravity(Gravity.CENTER_VERTICAL);
    header.setPaddingRelative(dp(16), dp(8), dp(14), dp(4));
    shell.addView(header, -1, -2);

    nav = button(header, "", this::goBack);
    nav.setContentDescription(s(R.string.back));

    nav.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.back, 0, 0, 0);
    nav.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(INK));
    nav.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
    int buttonFill = appearance.dark ? 0xff203958 : appearance.glass ? 0xb8ffffff : surface;
    nav.setBackground(roundControl(buttonFill));
    nav.setPaddingRelative(dp(13), 0, 0, 0);

    title = label("", 24, INK, true);
    title.setAccessibilityHeading(true);
    title.setGravity(Gravity.CENTER_VERTICAL);
    title.setPaddingRelative(dp(7), dp(3), dp(5), dp(3));
    title.setMaxLines(2);
    title.setEllipsize(android.text.TextUtils.TruncateAt.END);
    header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
    Appearance.Mode selected = Appearance.mode(prefs);
    themeButton = new ImageButton(this);
    themeButton.setContentDescription(s(R.string.display_mode) + " · " + s(selected.title));
    themeButton.setTooltipText(themeButton.getContentDescription());
    themeButton.setBackground(roundControl(buttonFill));
    themeButton.setImageResource(selected.icon);
    themeButton.setImageTintList(android.content.res.ColorStateList.valueOf(INK));
    themeButton.setOnClickListener(v -> showModes());
    Motion.press(themeButton);
    header.addView(themeButton, dp(48), dp(48));
  }

  private android.graphics.drawable.Drawable roundControl(int fill) {
    return new android.graphics.drawable.InsetDrawable(
        new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(Appearance.alpha(INK, 32)),
            rounded(fill, 24),
            null),
        dp(4));
  }

  private void radioRow(int i, int name, String protocol) {
    LinearLayout line = new LinearLayout(this);
    line.setGravity(Gravity.CENTER_VERTICAL);
    line.setMinimumHeight(dp(54));
    line.setPadding(0, dp(6), 0, dp(6));
    LinearLayout labels = column();
    labels.addView(label(s(name), 15, INK, false));
    labels.addView(label(protocol, 12, DIM, false));
    line.addView(labels, new LinearLayout.LayoutParams(0, -2, 1.3f));
    radioValues[i] = label("", 14, actionColor, true);
    radioValues[i].setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    line.addView(radioValues[i], new LinearLayout.LayoutParams(0, -2, 1));
    section.addView(line, -1, -2);
  }

  void note(String text) {
    TextView t = label(text, 13, DIM, false);
    t.setPadding(0, dp(4), 0, dp(8));
    t.setLineSpacing(dp(2), 1);
    section.addView(t);
  }

  void buildScreen() {
    appearance = Appearance.forDisplay(this, prefs, false);
    setTheme(appearance.dark ? R.style.NightTheme : R.style.DayTheme);
    accent = appearance.primary;
    INK = appearance.ink;
    actionColor = appearance.action;
    DIM = appearance.secondary;
    canvasColor = appearance.canvas;
    surface = appearance.surface;
    onAccent = appearance.onPrimary;
    int heroInk = appearance.heroText;
    boolean compact = getResources().getConfiguration().screenHeightDp < 745;
    if (bottomTabs != null) bottomTabs.snap();
    main.removeCallbacks(hideMessage);
    Motion.hide(message, false);
    sections.clear();
    Arrays.fill(appChoices, null);
    Arrays.fill(widgetChoices, null);
    if (widgetPicker != null) widgetPicker.stop();
    widgetPicker = null;
    group = HOME;
    LinearLayout shell = column();
    backdrop = new Backdrop(appearance);
    shell.setBackground(backdrop);
    shell.setOnApplyWindowInsetsListener(
        (v, i) -> {
          Insets bars =
              i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
          return i;
        });
    getWindow().setDecorFitsSystemWindows(false);
    setContentView(shell);
    int lightBars =
        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
    WindowInsetsController bars = getWindow().getInsetsController();
    if (bars != null) bars.setSystemBarsAppearance(appearance.dark ? 0 : lightBars, lightBars);
    appBar(shell);
    if (resumed) updateWallpaper();
    scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.setVerticalScrollBarEnabled(true);
    scroll.setScrollbarFadingEnabled(true);
    FrameLayout content = new TabSwipe(this);
    shell.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
    content.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
    message = label("", 13, appearance.dark ? 0xff17232b : Color.WHITE, true);
    message.setBackground(
        rounded(appearance.dark ? 0xffe5f2ff : Palette.mix(INK, Color.BLACK, .20f), 22));
    message.setPadding(dp(17), dp(11), dp(17), dp(11));
    message.setGravity(Gravity.CENTER);
    message.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
    message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    message.setVisibility(View.GONE);
    FrameLayout.LayoutParams notice =
        new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    notice.setMargins(dp(17), dp(6), dp(17), dp(8));
    content.addView(message, notice);
    root = column();
    scroll.addView(root);
    int gutter = dp(getResources().getConfiguration().screenWidthDp < 345 ? 12 : 16);
    root.setPadding(gutter, 0, gutter, dp(12));
    BottomTabs bar = bottomTabs = new BottomTabs(this);
    bar.setPadding(dp(12), dp(6), dp(12), dp(6));
    bar.setGravity(Gravity.CENTER_VERTICAL);
    bar.setBaselineAligned(false);
    if (appearance.simple) {
      bar.setBackgroundColor(surface);
      shell.addView(bar, -1, -2);
    } else {
      bar.setPadding(dp(6), dp(5), dp(6), dp(5));
      bar.setBackground(
          Backdrop.panel(
              appearance,
              getResources().getDisplayMetrics().density,
              false,
              true,
              showsWallpaper()));
      LinearLayout.LayoutParams bottom = new LinearLayout.LayoutParams(-1, -2);
      bottom.setMargins(gutter, dp(6), gutter, dp(10));
      shell.addView(bar, bottom);
    }
    addTab(bar, 0, HOME, R.string.buds, R.drawable.buds);
    addTab(bar, 1, DUAL, R.string.dual, R.drawable.swap);
    addTab(bar, 2, SETTINGS, R.string.settings, R.drawable.sliders);

    section = card();
    hero = section;
    LinearLayout deviceRow = new LinearLayout(this);
    deviceRow.setGravity(Gravity.CENTER_VERTICAL);
    section.addView(deviceRow);
    deviceName = label("AirPods Pro 3", appearance.simple ? 21 : 22, heroInk, true);
    deviceName.setMaxLines(2);
    deviceName.setEllipsize(android.text.TextUtils.TruncateAt.END);
    deviceRow.addView(deviceName, new LinearLayout.LayoutParams(0, -2, 1));
    Button detail = button(deviceRow, s(R.string.details), () -> showPage(READINGS));
    detail.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.chevron, 0);
    detail.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(heroInk));
    detail.setTextColor(heroInk);
    detail.setTextSize(13);
    detail.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    detail.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
    link = label("", 14, appearance.heroMuted, false);
    link.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    LinearLayout info = new LinearLayout(this);
    info.setGravity(Gravity.CENTER_VERTICAL);
    info.setBaselineAligned(false);
    info.addView(link, new LinearLayout.LayoutParams(0, -2, 1));
    link.setPaddingRelative(0, 0, dp(6), 0);
    monitorBadge = label("", 12, actionColor, true);
    monitorBadge.setGravity(Gravity.CENTER);
    monitorBadge.setMaxWidth(dp(116));
    monitorBadge.setPadding(dp(10), dp(5), dp(10), dp(5));
    monitorBadge.setBackground(
        rounded(appearance.simple ? Palette.mix(accent, Color.WHITE, .9f) : appearance.tint, 16));
    monitorDot = rounded(DIM, 4);
    monitorDot.setSize(dp(7), dp(7));
    monitorBadge.setCompoundDrawablesRelativeWithIntrinsicBounds(monitorDot, null, null, null);
    monitorBadge.setCompoundDrawablePadding(dp(6));
    info.addView(monitorBadge, -2, -2);
    section.addView(info, -1, -2);
    LinearLayout battery = new LinearLayout(this);
    battery.setPadding(
        0,
        dp(compact ? 10 : appearance.simple ? 15 : 20),
        0,
        dp(compact ? 10 : appearance.simple ? 15 : 19));
    section.addView(battery);
    int[] parts = {R.string.left, R.string.right, R.string.case_part};
    for (int i = 0; i < 3; i++) {
      LinearLayout col = column();
      col.setGravity(Gravity.CENTER_HORIZONTAL);
      battery.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
      dials[i] = new ChargeDial(this, i, appearance);
      col.addView(
          dials[i],
          new LinearLayout.LayoutParams(-1, dp(compact ? 62 : appearance.simple ? 68 : 78)));
      levels[i] = label("—", 24, heroInk, true);
      levels[i].setGravity(Gravity.CENTER);
      levels[i].setMaxLines(1);
      levels[i].setAutoSizeTextTypeUniformWithConfiguration(
          12, appearance.simple ? 23 : 25, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
      if (appearance.dark)
        levels[i].setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
      col.addView(levels[i], -1, dp(appearance.simple ? 34 : 37));
      TextView part = label(s(parts[i]), 13, appearance.heroMuted, false);
      part.setGravity(Gravity.CENTER);
      col.addView(part);
      summaries[i] = label("", 11, appearance.heroMuted, false);
      summaries[i].setGravity(Gravity.CENTER);
      col.addView(summaries[i]);
      Motion.touch(this, col);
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
                      serviceAction("TAKE");
                    }));
    give = button(actions, s(R.string.give), () -> serviceAction("GIVE"));
    Button read = button(actions, s(R.string.refresh), () -> permit(this::readBattery));
    if (!appearance.simple) {
      read.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.sync_power, 0, 0, 0);
      read.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(actionColor));
      read.setCompoundDrawablePadding(dp(3));
      for (Button b : new Button[] {take, give}) {
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.transfer_small, 0, 0, 0);
        b.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(onAccent));
        b.setCompoundDrawablePadding(dp(3));
      }
    }
    for (Button b : new Button[] {take, give, read}) {
      b.setGravity(Gravity.CENTER);
      b.setTextSize(14);
      b.setMaxLines(2);
      b.setAutoSizeTextTypeUniformWithConfiguration(
          11, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
      b.setMinHeight(dp(48));
      int inset =
          appearance.simple ? 4 : getResources().getConfiguration().screenWidthDp < 355 ? 10 : 16;
      b.setPadding(dp(inset), dp(6), dp(inset), dp(6));
      var lp = new LinearLayout.LayoutParams(0, -1, 1);
      if (b == read) lp.setMarginStart(dp(8));
      b.setLayoutParams(lp);
      if (appearance.simple)
        paintButton(
            b,
            b == read ? Palette.mix(accent, onAccent, .16f) : onAccent,
            b == read ? onAccent : accent,
            15);
      else {
        paintButton(
            b,
            b == read ? (appearance.peach ? 0xbafffff8 : appearance.tint) : accent,
            b == read ? actionColor : onAccent,
            appearance.buttonRadius());
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
      }
    }
    section = card();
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
                      () -> {
                        feedback(
                            local(ListenMode.name(selected))
                                + "  ·  "
                                + s(R.string.mode_requested));
                        try {
                          startForegroundService(serviceIntent("MODE").putExtra("mode", selected));
                        } catch (RuntimeException blocked) {
                          feedback(s(R.string.operation_blocked));
                        }
                      }));
      choice.setGravity(Gravity.CENTER);
      choice.setTextSize(14);
      choice.setMinHeight(dp(appearance.simple ? 52 : compact ? 58 : 66));
      if (!appearance.simple) {
        choice.setCompoundDrawablesWithIntrinsicBounds(
            0, new int[] {R.drawable.noise, R.drawable.ambient, R.drawable.adapt}[mode - 2], 0, 0);
        choice.setCompoundDrawablePadding(dp(5));
      }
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
    modeStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    section.addView(modeStatus);
    section = card();
    homeAuto = toggle(s(R.string.auto_short), "switch", false, true);
    homeAuto.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.swap, 0, 0, 0);
    homeAuto.setCompoundDrawablePadding(dp(10));
    homeAuto.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(actionColor));
    brief = label("", 13, DIM, false);
    section.addView(brief);
    configureDevice = button("", () -> showPage(DEVICES));

    quickPeer = button(s(R.string.choose_phone), () -> permit(() -> choose(true)));

    group = DUAL;
    section = card();
    endpoint(s(R.string.this_phone) + "  ·  " + Build.MODEL, true);

    divider();
    endpoint("", false);
    dualAction =
        button(
            "",
            () ->
                permit(
                    () -> {
                      if (prefs.getString("pod", "").isEmpty()) choose(false);
                      else if (prefs.getString("peer", "").isEmpty()) choose(true);
                      else serviceAction(Monitor.connected ? "GIVE" : "TAKE");
                    }));
    dualAction.setGravity(Gravity.CENTER);
    dualAction.setTypeface(Typeface.DEFAULT_BOLD);
    dualAction.setPadding(dp(16), dp(6), dp(16), dp(6));
    LinearLayout.LayoutParams actionLp = new LinearLayout.LayoutParams(-1, -2);
    actionLp.topMargin = dp(16);
    dualAction.setLayoutParams(actionLp);
    paintButton(dualAction, accent, onAccent, appearance.buttonRadius());
    section = card();
    dualAuto = toggle(s(R.string.transfer_auto), "switch", false, true);
    transfer = label("", 13, DIM, false);
    transfer.setLineSpacing(dp(2), 1);
    transfer.setPadding(0, dp(4), 0, dp(7));
    transfer.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    section.addView(transfer);
    openBluetooth =
        button(s(R.string.bt_settings), () -> openSettings(Settings.ACTION_BLUETOOTH_SETTINGS));
    divider();
    menu(R.string.switch_rules, R.drawable.swap, RULES);

    group = RULES;
    section = card();
    heading(s(R.string.choose_devices));
    peerButton = button("", () -> permit(() -> choose(true)));
    button(s(R.string.pair_peer), () -> permit(() -> associate(true)));
    handoffNote = label(s(R.string.dual_hint), 13, DIM, false);
    section.addView(handoffNote);
    section = card();
    groupTitle(R.string.group_handoff);
    toggle(s(R.string.auto_open), "autoOpen", true, false);
    idleToggle = toggle(s(R.string.idle_open), "idleOpen", true, false);
    note(s(R.string.idle_tip));
    divider();
    toggle(s(R.string.quick_link), "quickLink", true, false);
    divider();
    toggle(s(R.string.protect_playback), "protectPlayback", false, false);
    note(s(R.string.protect_hint));
    section = card();
    menu(R.string.diagnostics, R.drawable.sliders, DIAGNOSTICS);

    group = SETTINGS;
    section = card();
    groupTitle(R.string.group_display);
    autoTheme = addNightSwitch();
    menu(R.string.appearance, R.drawable.look_cloud, APPEARANCE);
    menu(R.string.widgets, R.drawable.grid_widget, WIDGETS);
    divider();
    statusToggle = toggle(s(R.string.status_battery), "statusBattery", true, false);
    statusToggle.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.battery, 0, 0, 0);
    statusToggle.setCompoundDrawablePadding(dp(10));
    statusToggle.setCompoundDrawableTintList(
        android.content.res.ColorStateList.valueOf(actionColor));
    noticeGuide = label("", 13, DIM, false);
    noticeGuide.setPaddingRelative(dp(2), 0, dp(2), dp(2));
    noticeGuide.setLineSpacing(dp(2), 1);
    section.addView(noticeGuide);
    notificationButton = button("", this::notificationSettings);
    section = card();
    groupTitle(R.string.group_audio);
    menu(R.string.device_access, R.drawable.phone, DEVICES);
    menu(R.string.switch_rules, R.drawable.swap, RULES);
    menu(R.string.wear_media, R.drawable.buds, MEDIA);
    section = card();
    groupTitle(R.string.group_general);
    languageButton = row("", this::showLanguages);
    decorate(languageButton, R.drawable.lang_globe);
    menu(R.string.about, R.drawable.audio_mark, ABOUT);

    group = DEVICES;
    section = card();
    heading(s(R.string.buds));
    podButton = button("", () -> permit(() -> choose(false)));
    association = button(s(R.string.manage_buds), () -> permit(() -> associate(false)));
    platform = label("", 13, DIM, false);
    section.addView(platform);
    section = card();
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
    toggle(s(R.string.restore), "restore", true, false);
    note(s(R.string.background_hint));
    section = card();
    heading(s(R.string.system));
    scanPermission = button(s(R.string.scan_permission), this::requestFullScan);
    button(s(R.string.scan_enable), () -> openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
    button(s(R.string.bt_settings), () -> openSettings(Settings.ACTION_BLUETOOTH_SETTINGS));
    button(
        s(R.string.app_settings),
        () ->
            startActivity(
                new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", getPackageName(), null))));
    section = card();
    menu(R.string.diagnostics, R.drawable.sliders, DIAGNOSTICS);
    group = MEDIA;
    section = card();
    groupTitle(R.string.group_wear);
    toggle(s(R.string.pause), "wear", true, false);
    toggle(s(R.string.resume), "resume", true, false);
    section = card();
    groupTitle(R.string.group_controls);
    accessButton = button("", () -> openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
    note(s(R.string.media_hint));
    group = DIAGNOSTICS;
    section = card();
    heading(s(R.string.this_phone));
    connectionTest = label("", 15, INK, false);
    connectionTest.setLineSpacing(dp(5), 1);
    section.addView(connectionTest);
    fallbackHint = label(s(R.string.fallback_media), 13, DIM, false);
    fallbackHint.setPadding(0, dp(9), 0, 0);
    section.addView(fallbackHint);
    mediaShortcut =
        button(
            s(R.string.media_allow),
            () -> openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
    section = card();
    heading(s(R.string.other_phone));
    remotePermission = label("", 15, INK, false);
    remotePermission.setLineSpacing(dp(5), 1);
    section.addView(remotePermission);
    peerStatus = label("", 13, DIM, false);
    peerStatus.setPadding(0, dp(8), 0, 0);
    section.addView(peerStatus);
    check = button(s(R.string.check), () -> permit(() -> serviceAction("CHECK")));
    section = card();
    heading(s(R.string.check_more));
    radioButton = row(s(R.string.radio_detail), () -> showPage(RADIO));
    testsButton = row(s(R.string.check_power), () -> showPage(PROBES));
    keysButton = row(s(R.string.keys), () -> showPage(KEYS));

    group = RADIO;
    section = card();
    radioSummary = label("", 18, actionColor, true);
    radioSummary.setAccessibilityHeading(true);
    section.addView(radioSummary);
    divider();
    radioRow(0, R.string.classic, "BR/EDR");
    radioRow(1, R.string.audio_link, "A2DP");
    radioRow(2, R.string.audio_stream, "A2DP");
    radioRow(3, R.string.call_link, "HFP");
    radioRow(4, R.string.control_link, "RFCOMM");
    divider();
    note(s(R.string.idle_explained));
    button(s(R.string.bt_settings), () -> openSettings(Settings.ACTION_BLUETOOTH_SETTINGS));

    group = PROBES;
    section = card();
    heading(s(R.string.diag_battery));
    scan = label("", 14, actionColor, true);
    section.addView(scan);
    diagnosis = label("", 14, DIM, false);
    diagnosis.setPadding(0, dp(9), 0, dp(9));
    diagnosis.setLineSpacing(dp(3), 1);
    section.addView(diagnosis);
    button(s(R.string.system_read), () -> permit(() -> detail(0)));
    button(s(R.string.near), () -> permit(this::nearbyProbe));
    probe = button(s(R.string.recheck), () -> serviceAction("PROBE"));
    systemModes = button(s(R.string.system_mode), this::systemModeMenu);
    group = KEYS;
    section = card();
    heading(s(R.string.keys));
    keyStatus = label("", 14, DIM, false);
    section.addView(keyStatus);
    requestKeys = button(s(R.string.get_keys), () -> serviceAction("KEYS"));
    manualKeys = button(s(R.string.enter_keys), this::enterKeys);

    group = ABOUT;
    section = card();
    heading(s(R.string.app_name));
    note(s(R.string.about_text));
    button(s(R.string.license), this::showProjectLicense);
    button(s(R.string.third_party), this::showLicenses);
    group = READINGS;
    section = card();
    for (int i = 0; i < 3; i++) {
      heading(s(parts[i]));
      details[i] = label("", 14, DIM, false);
      details[i].setPadding(0, 0, 0, dp(16));
      section.addView(details[i]);
    }
    last = label("", 13, actionColor, true);
    section.addView(last);
    button(s(R.string.refresh), () -> permit(this::readBattery));
    divider();
    note(s(R.string.status_lower));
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
    boolean moving = page != n;
    boolean horizontal = isMain(page) && isMain(n);
    if (n == DIAGNOSTICS && (page == RULES || page == DEVICES || isMain(page)))
      diagnosticsOrigin = page;
    if (moving) {
      menuOffsets[page] = scroll.getScrollY();
      main.removeCallbacks(hideMessage);
      Motion.hide(message, false);
    }
    if (n == WIDGETS && page != WIDGETS) widgetViaAppearance = page == APPEARANCE;
    if (n == APPEARANCE && appChoices[0] == null) {
      group = APPEARANCE;
      new StylePicker(this, false).add();
    }
    if (n == WIDGETS && widgetPicker == null) {
      group = WIDGETS;
      widgetPicker = new StylePicker(this, true);
      widgetPicker.add();
    }
    if (!isMain(n) && isMain(page)) parentPage = page;
    page = n;
    if (resumed) {
      Monitor.homeVisible = page == HOME;
      boolean was = Monitor.powerVisible;
      Monitor.powerVisible = showsPower();
      if (was != Monitor.powerVisible && Monitor.visibilityChanged != null)
        Monitor.visibilityChanged.run();
    }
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
      R.string.battery_details,
      R.string.switch_rules,
      R.string.radio_detail,
      R.string.check_power,
      R.string.keys,
      R.string.appearance
    };
    // Only the active title can draw. A vendor text animation must not keep a ghost header.
    title.clearAnimation();
    Motion.reset(title);
    title.setText(titles[n]);
    if (n == WIDGETS) {
      widgetPicker.preview();
      widgetPicker.checkResult();
    } else if (widgetPicker != null) widgetPicker.stop();
    title.setCompoundDrawablesRelativeWithIntrinsicBounds(
        n == HOME && !appearance.simple ? R.drawable.audio_mark : 0, 0, 0, 0);
    title.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(actionColor));
    title.setCompoundDrawablePadding(dp(10));
    boolean narrow = getResources().getConfiguration().screenWidthDp < 350;
    title.setTextSize(isMain(n) ? (narrow ? 22 : 24) : (narrow ? 18 : 20));
    title.setContentDescription(title.getText());
    monitorBadge.setVisibility(page == HOME ? View.VISIBLE : View.GONE);
    nav.setVisibility(isMain(page) ? View.GONE : View.VISIBLE);
    header.invalidate();
    int which = isMain(page) ? page : parentPage;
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
    bottomTabs.select(which, moving, horizontal);
  }

  void showProjectLicense() {
    showNotice(
        s(R.string.license),
        "GPL-3.0.txt",
        s(R.string.app_name)
            + " · 0.8.0\nGPL-3.0-only\n"
            + s(R.string.license_text)
            + "\nPodsLink-0.8.0-source.zip\n\n");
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

  private boolean showsWallpaper() {
    return appearance.glass && prefs.getBoolean("wallpaperGlass", false);
  }

  void updateWallpaper() {
    boolean show = showsWallpaper();
    wallpaper.attach(show ? backdrop : null);
    // Let the same wallpaper layer span the status bar, toolbar and content.
    // Keep the controls fully opaque and soften only the edge of the dark title.
    header.setBackgroundColor(show ? Color.TRANSPARENT : canvasColor);
    title.setShadowLayer(show ? dp(2) : 0, 0, 0, show ? 0xe6ffffff : Color.TRANSPARENT);
  }

  void retintGlass(int opacity, boolean commit) {
    if (!appearance.glass) return;
    // Only repaint visible cards while dragging. Apply to other pages once on release.
    boolean behind = showsWallpaper();
    backdrop.opacity(opacity);
    if (commit) appearance = new Appearance(appearance.style, appearance.seed, opacity);
    for (View v : sections.keySet()) {
      if ((commit || v.getVisibility() == View.VISIBLE)
          && v.getBackground() instanceof GradientDrawable bg)
        Backdrop.tintGlass(bg, opacity, v == hero, false, behind);
    }
    if (bottomTabs.getBackground() instanceof GradientDrawable bar)
      Backdrop.tintGlass(bar, opacity, false, true, behind);
  }

  void applyLook(boolean widget) {
    int y = scroll.getScrollY();
    if (widget || Appearance.follows(prefs)) LocaleRefresh.sync(this, true);
    if (widget && page == WIDGETS) {
      // Keep the surrounding screen and Bluetooth controls alive while trying widget styles.
      for (var it = sections.entrySet().iterator(); it.hasNext(); ) {
        var e = it.next();
        if (e.getValue() == WIDGETS) {
          root.removeView(e.getKey());
          it.remove();
        }
      }
      if (widgetPicker != null) widgetPicker.stop();
      widgetPicker = null;
      showPage(WIDGETS);
    } else buildScreen();
    Motion.enter(scroll, dp(4));
    feedback(s(R.string.look_applied));
    restorePosition(y);
  }

  private void restorePosition(int y) {
    ScrollView target = scroll;
    int destination = page;
    target.post(
        () -> {
          if (scroll == target && page == destination) target.scrollTo(0, y);
        });
  }

  void pick(boolean widget) {
    Appearance selected = Appearance.forDisplay(this, prefs, widget);
    Palette.choose(
        this,
        s(widget ? R.string.widget_color : R.string.interface_color),
        selected.seed,
        color -> {
          var edit = prefs.edit().putInt(selected.style.colorKey(widget), color);
          if (widget)
            edit.putBoolean("followApp", false).putString("widgetStyle", selected.style.name());
          edit.apply();
          applyLook(widget);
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
    // A working earbud channel needs no location prompt or foreground scan.
    if (!prefs.getString("pod", "").isEmpty()) {
      if (waitingForPower && SystemClock.elapsedRealtime() - readStarted < 1800) {
        feedback(s(R.string.read_pending));
        return;
      }
      readStarted = SystemClock.elapsedRealtime();
      waitForPower();
    }
    if (Monitor.connected && Monitor.modeAvailable && !prefs.getString("pod", "").isEmpty()) {
      serviceAction("DIRECT_BATTERY");
      return;
    }
    nearbyProbe();
  }

  void nearbyProbe() {
    if (prefs.getString("pod", "").isEmpty()) {
      choose(false);
      return;
    }
    serviceAction("BATTERY");
    // No settings jump from a battery refresh. Full scan remains an explicit action.
    if (!fullScanAllowed()
        || !getSystemService(android.location.LocationManager.class).isLocationEnabled())
      feedback(s(R.string.scan_path));
  }

  void heading(String text) {
    TextView t = label(text, isMain(group) ? (appearance.simple ? 20 : 18) : 16, INK, true);
    t.setAccessibilityHeading(true);
    t.setPadding(0, 0, 0, dp(appearance.simple ? 7 : 11));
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

  LinearLayout card() {
    LinearLayout c = column();
    boolean main = group == HOME && sections.isEmpty();
    c.setBackground(
        Backdrop.panel(
            appearance, getResources().getDisplayMetrics().density, main, false, showsWallpaper()));
    if (appearance.glass) {
      c.setElevation(dp(2));
      c.setOutlineAmbientShadowColor(0xff657fa4);
      c.setOutlineSpotShadowColor(0xff8b9dcd);
    }
    int pad = dp(getResources().getConfiguration().screenWidthDp < 345 ? 14 : 17);
    int v = dp(group == SETTINGS ? 8 : isMain(group) ? 14 : 12);
    c.setPadding(pad, v, pad, v);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.topMargin = dp(11);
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
    b.setTextColor(actionColor);
    b.setTextSize(15);
    b.setText(s);
    if (group == SETTINGS || !isMain(group)) Motion.touch(this, b);
    else Motion.press(b);
    b.setOnClickListener(v -> action.run());
    parent.addView(b);
    return b;
  }

  Switch makeSwitch(String text, boolean initial) {
    Switch s = new Switch(this);
    s.setText(text);
    s.setTextColor(INK);
    s.setTextSize(15);
    s.setMinHeight(dp(52));
    s.setSwitchPadding(dp(10));
    int[][] states = {{android.R.attr.state_checked}, {}};
    int control = appearance.simple ? Palette.mix(accent, Color.BLACK, .32f) : actionColor;
    s.setThumbTintList(
        new android.content.res.ColorStateList(states, new int[] {control, 0xff777777}));
    s.setTrackTintList(
        new android.content.res.ColorStateList(
            states, new int[] {Palette.mix(control, surface, .42f), 0xffc5c5c5}));
    if (!appearance.simple) {
      GradientDrawable track = rounded(Color.WHITE, 30);
      track.setSize(dp(47), dp(28));
      track.setPadding(dp(3), dp(3), dp(3), dp(3));
      GradientDrawable thumb = rounded(Color.WHITE, 24);
      thumb.setSize(dp(22), dp(22));
      s.setTrackDrawable(track);
      s.setThumbDrawable(new android.graphics.drawable.InsetDrawable(thumb, 0, dp(3), 0, dp(3)));
      s.setSwitchMinWidth(dp(48));
      s.setSplitTrack(false);
      s.setTrackTintList(
          new android.content.res.ColorStateList(
              states, new int[] {actionColor, appearance.dark ? 0xff4d596a : 0xff8593a6}));
      s.setThumbTintList(
          new android.content.res.ColorStateList(
              states,
              new int[] {appearance.dark ? onAccent : Palette.ink(actionColor), Color.WHITE}));
    }
    Motion.touch(this, s);
    s.setChecked(initial);
    section.addView(s, -1, -2);
    return s;
  }

  Switch toggle(String text, String key, boolean initial, boolean restart) {
    Switch s = makeSwitch(text, prefs.getBoolean(key, initial));
    s.setOnCheckedChangeListener(
        (v, checked) -> {
          if (binding) return;
          prefs.edit().putBoolean(key, checked).apply();
          feedback(text + "  ·  " + s(checked ? R.string.option_on : R.string.option_off));
          if (key.equals("statusBattery") && checked) askNotifications();
          if (key.equals("restore") || key.equals("autoBackground")) Presence.configure(this);
          if ((key.equals("wear") || key.equals("quickLink")) && Monitor.visibilityChanged != null)
            Monitor.visibilityChanged.run();
          if (restart && Monitor.active && Store.bluetoothAllowed(this)) startMonitor();
          render();
        });
    return s;
  }

  private String alias(String name) {
    int split = name.lastIndexOf("   ·   ");
    return split > 0 ? name.substring(0, split) : name;
  }

  private int remoteText(int flags, boolean connected) {
    if (flags < 0) return R.string.standby;
    if ((flags & PeerWire.CALL) != 0) return R.string.remote_call;
    if ((flags & PeerWire.BUSY_FLAG) != 0) return R.string.remote_busy;
    if ((flags & PeerWire.CONNECTED) == 0) return R.string.remote_free;
    if (connected) return R.string.link_check;
    return (flags & PeerWire.PLAYING) != 0 ? R.string.remote_playing : R.string.live_remote_idle;
  }

  private String permissions(boolean managed, boolean media) {
    return s(R.string.manage_short)
        + "    "
        + s(managed ? R.string.granted : R.string.denied)
        + "\n"
        + s(R.string.media_control)
        + "    "
        + s(media ? R.string.granted : R.string.denied);
  }

  private void renderRadio(int flags, boolean configured) {
    Routes.Snapshot snapshot =
        Monitor.active && Monitor.radio != null
            ? Monitor.radio.get()
            : new Routes.Snapshot(-1, -1, -1, -1);
    radioSummary.setText(
        s(
            !Monitor.active
                ? R.string.need_monitor
                : Monitor.onCall ? R.string.live_call : snapshot.description()));
    for (int i = 0; i < 4; i++) {
      int label = snapshot.field(i);
      radioValues[i].setText(s(label));
      radioValues[i].setTextColor(
          label == R.string.connected_short || label == R.string.radio_play ? actionColor : DIM);
    }
    radioValues[4].setText(
        s(
            !configured
                ? R.string.off
                : flags >= 0
                    ? R.string.connected_short
                    : Monitor.active ? R.string.radio_park : R.string.radio_unknown));
    radioValues[4].setTextColor(flags >= 0 ? actionColor : DIM);
  }

  void render() {
    if (power == null || platform == null) return;
    boolean active = Monitor.active, connected = Monitor.connected;
    boolean dual = prefs.getBoolean("switch", false),
        hasPeer = !prefs.getString("peer", "").isEmpty();
    boolean chosen = !prefs.getString("pod", "").isEmpty();
    boolean authorized = chosen && managed();
    String peer = alias(prefs.getString("peerName", s(R.string.no_device)));
    int flags = active && dual && hasPeer ? Monitor.peerFlags : -1;
    boolean media = Store.playerAccess(this);
    binding = true;
    homeAuto.setChecked(dual);
    dualAuto.setChecked(dual);
    statusToggle.setChecked(prefs.getBoolean("statusBattery", true));
    binding = false;
    int local =
        !active
            ? R.string.offline
            : Monitor.onCall
                ? R.string.live_call
                : !connected
                    ? R.string.waiting
                    : Monitor.localStream == BluetoothProfile.STATE_CONNECTED
                        ? R.string.live_music
                        : Monitor.localStream == BluetoothProfile.STATE_DISCONNECTED
                            ? R.string.live_idle
                            : R.string.connected;
    String remote =
        s(
            !dual
                ? R.string.dual_off
                : !hasPeer
                    ? R.string.need_paired
                    : !active ? R.string.need_monitor : remoteText(flags, connected));
    boolean requesting = Monitor.transferring && active;
    String action = local(prefs.getString("transferNote", ""));
    resultFeedback(requesting, action);
    monitorBadge.setText(s(active ? R.string.short_monitor : R.string.offline));
    monitorDot.setColor(active ? actionColor : DIM);
    monitorBadge.setTextColor(active ? actionColor : DIM);
    String model = alias(prefs.getString("podName", "AirPods Pro 3"));
    deviceName.setText(model);
    String homeStatus =
        s(
            !active
                ? (chosen ? R.string.earbuds_known : R.string.earbuds_empty)
                : local == R.string.waiting ? R.string.pending_earbuds : local);
    link.setText(
        requesting && !action.isEmpty()
            ? action
            : !connected && flags >= 0 && (flags & PeerWire.CONNECTED) != 0 ? remote : homeStatus);
    main.removeCallbacks(refreshVisible);
    long now = System.currentTimeMillis();
    long nextRender = Long.MAX_VALUE;
    for (int i = 0; i < 3; i++) {
      String key = Store.PARTS[i];
      String level = Store.battery(prefs, key);
      boolean stale = prefs.contains(key) && !Store.live(prefs, key);
      if (!stale && prefs.contains(key))
        nextRender = Math.min(nextRender, prefs.getLong(key + "At", 0) + 90_000);
      boolean charging =
          !stale
              && prefs.getBoolean(key + "ChargeKnown", true)
              && prefs.getBoolean(key + "Charging", false);
      if (!level.contentEquals(levels[i].getText())) {
        levels[i].setText(level);
        if (resumed && page == HOME) Motion.arrive(levels[i], dp(3));
      }
      summaries[i].setVisibility(stale ? View.VISIBLE : View.GONE);
      if (stale) {
        long at = prefs.getLong(key + "At", 0);
        String age =
            at > 0
                ? "  "
                    + android.text.format.DateFormat.format(
                        android.text.format.DateUtils.isToday(at) ? "HH:mm" : "MM/dd", at)
                : "";
        summaries[i].setText(s(R.string.previous) + age);
      }
      levels[i].setContentDescription(level + (charging ? " · " + local("充电中") : ""));
      dials[i].setLevel(prefs.getInt(key, -1), stale, charging);
      details[i].setText(
          (prefs.contains(key) ? level + "  ·  " : "") + local(Store.detail(prefs, key)));
    }
    take.setVisibility(connected && dual && hasPeer ? View.GONE : View.VISIBLE);
    take.setText(
        s(!chosen ? R.string.select_buds : connected ? R.string.connected_short : R.string.take));
    give.setVisibility(connected && dual && hasPeer ? View.VISIBLE : View.GONE);
    if (resumed && nextRender != Long.MAX_VALUE)
      main.postDelayed(refreshVisible, Math.max(1, nextRender - now));
    give.setEnabled(!requesting && !Monitor.onCall);
    take.setEnabled(!chosen || !connected && !requesting && !Monitor.onCall);
    brief.setText(
        !chosen
            ? s(R.string.first_setup)
            : !authorized
                ? s(R.string.need_access)
                : !active
                    ? s(R.string.need_monitor)
                    : !dual
                        ? s(R.string.dual_off)
                        : !hasPeer
                            ? s(R.string.need_paired)
                            : requesting
                                ? action
                                : (peer + "  ·  " + (flags < 0 ? s(R.string.wait_play) : remote)));
    configureDevice.setVisibility(!chosen || !authorized || !active ? View.VISIBLE : View.GONE);
    configureDevice.setText(s(R.string.device_access));
    quickPeer.setVisibility(dual && !hasPeer && chosen ? View.VISIBLE : View.GONE);
    modeStatus.setText(local(connected ? Monitor.modeNote : "连接耳机后可检测听音模式"));
    modeStatus.setVisibility(
        connected && Monitor.confirmedMode != 0 && Monitor.modeNote.startsWith("耳机已回读")
            ? View.GONE
            : View.VISIBLE);
    check.setEnabled(dual && hasPeer && active && !requesting);
    peerHeading.setText(s(R.string.other_phone) + (hasPeer ? "  ·  " + peer : ""));
    peerButton.setText(
        s(hasPeer ? R.string.change_phone : R.string.choose_phone)
            + (hasPeer ? "   ·   " + peer : ""));
    localRoute.setText(s(local));
    remoteRoute.setText(remote);
    highlightDevice(hereDevice, connected);
    highlightDevice(peerDevice, flags >= 0 && (flags & PeerWire.CONNECTED) != 0);
    dualAction.setText(
        s(
            !chosen
                ? R.string.select_buds
                : !hasPeer ? R.string.choose_phone : connected ? R.string.give : R.string.take));
    dualAction.setVisibility(!chosen || !hasPeer || dual ? View.VISIBLE : View.GONE);
    dualAction.setEnabled(!requesting && !Monitor.onCall);
    long stamp = prefs.getLong("transferTime", 0L);
    String state =
        !dual
            ? s(R.string.dual_off)
            : !hasPeer
                ? s(R.string.choose_phone)
                : !active
                    ? s(R.string.need_monitor)
                    : action.isEmpty() || stamp == 0
                        ? s(R.string.wait_play)
                        : requesting
                            ? action
                            : s(R.string.last_event) + "  ·  " + Store.time(stamp) + "\n" + action;
    transfer.setText(state);
    openBluetooth.setVisibility(
        active && prefs.getBoolean("routeHelp", false) && !connected ? View.VISIBLE : View.GONE);
    if (page == WIDGETS && widgetPicker != null) widgetPicker.showPin();
    if (page == SETTINGS) {
      boolean allowed = noticesAllowed();
      notificationButton.setText(s(allowed ? R.string.channel_settings : R.string.status_blocked));
      int hint =
          !allowed
              ? R.string.notice_needed
              : silentIconsHidden() ? R.string.icons_hidden : R.string.status_hint;
      noticeGuide.setText(s(statusToggle.isChecked() ? hint : R.string.status_hint));
    }
    if (page == DIAGNOSTICS) {
      connectionTest.setText(s(local) + "\n" + permissions(authorized, media));
      fallbackHint.setVisibility(media ? View.GONE : View.VISIBLE);
      mediaShortcut.setVisibility(media ? View.GONE : View.VISIBLE);
      remotePermission.setText(
          remote
              + (flags < 0
                  ? ""
                  : "\n"
                      + permissions(
                          (flags & PeerWire.MANAGED) != 0, (flags & PeerWire.MEDIA_ACCESS) != 0)));
      peerStatus.setText(dual && hasPeer && active ? local(Monitor.peerNote) : "");
      peerStatus.setVisibility(dual && hasPeer && active ? View.VISIBLE : View.GONE);
    }
    if (page == RADIO) renderRadio(flags, dual && hasPeer);
    if (page == KEYS) keyStatus.setText(local(keysText()));
    if (page == PROBES) {
      boolean direct = connected && (Store.live(prefs, "left") || Store.live(prefs, "right"));
      scan.setText(
          direct
              ? s(R.string.scan_optional)
              : active
                  ? local(prefs.getString("scanNote", "后台监听中，等待蓝牙或播放事件"))
                  : s(R.string.need_monitor));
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
      boolean modeChanged = b.isSelected() != current;
      b.setSelected(current);
      if (modeChanged && current && page == HOME && resumed) Motion.arrive(b, dp(4));
      int fg = current ? onAccent : connected ? INK : DIM;
      if (!appearance.simple)
        b.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(fg));
      paintButton(
          b,
          current ? accent : appearance.tint,
          fg,
          appearance.simple ? 15 : appearance.dark ? 14 : 20);
    }
    long at = Store.newest(prefs), systemAt = prefs.getLong("systemAt", 0);
    String summary = at == 0 ? s(R.string.no_parts) : s(R.string.last_read) + "  " + Store.time(at);
    if (systemAt > 0)
      summary +=
          "\n"
              + (prefs.getBoolean("systemCached", false) ? local("系统缓存") + " · " : "")
              + s(R.string.total)
              + "  "
              + prefs.getInt("systemLevel", 0)
              + "% · "
              + Store.time(systemAt);
    last.setText(summary);
    podButton.setText(s(R.string.select_buds) + "   " + (chosen ? model : s(R.string.no_device)));
    power.setText(s(active ? R.string.stop : R.string.start));
    accessButton.setText(s(media ? R.string.media_manage : R.string.media_allow));
    platform.setText(s(authorized ? R.string.has_access : R.string.need_access));
    String language = s(R.string.language);
    String choice = Languages.labels(this)[Languages.current(this)];
    String value = language + "    " + choice;
    if (!value.contentEquals(languageButton.getText())) {
      android.text.SpannableString item = new android.text.SpannableString(value);
      item.setSpan(
          new android.text.style.ForegroundColorSpan(DIM),
          language.length(),
          item.length(),
          android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      item.setSpan(
          new android.text.style.RelativeSizeSpan(.9f),
          language.length(),
          item.length(),
          android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      languageButton.setText(item);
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
    if ("TAKE".equals(action) || "GIVE".equals(action) || "CHECK".equals(action))
      feedback(s(R.string.contacting));
    if ("PROBE".equals(action)) feedback(s(R.string.probe_pending));
    if ("KEYS".equals(action)) feedback(s(R.string.keys_pending));
    if ("BATTERY".equals(action) && page == PROBES) feedback(s(R.string.read_pending));
    try {
      startForegroundService(serviceIntent(action));
    } catch (RuntimeException rejected) {
      main.removeCallbacks(readTimeout);
      waitingForPower = false;
      if (!"OPEN".equals(action)) feedback(s(R.string.operation_blocked));
    }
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
    field.setTextColor(INK);
    field.setHintTextColor(DIM);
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
    }
  }

  @Override
  public void onStart() {
    super.onStart();
    openOnResume = !skipOpen && page == HOME && !"WIDGET".equals(getIntent().getAction());
    skipOpen = false;
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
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

  private boolean silentIconsHidden() {
    try {
      NotificationManager manager = getSystemService(NotificationManager.class);
      NotificationChannel channel = manager.getNotificationChannel(Monitor.CHANNEL);
      return (channel == null || channel.getImportance() <= NotificationManager.IMPORTANCE_LOW)
          && manager.shouldHideSilentStatusBarIcons();
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  private boolean noticesAllowed() {
    NotificationManager manager = getSystemService(NotificationManager.class);
    NotificationChannel channel = manager.getNotificationChannel(Monitor.CHANNEL);
    return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == 0
        && manager.areNotificationsEnabled()
        && (channel == null || channel.getImportance() > NotificationManager.IMPORTANCE_MIN);
  }

  private void notificationSettings() {
    if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != 0
        && (!prefs.getBoolean("notified", false)
            || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
      prefs.edit().putBoolean("notified", true).apply();
      requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 10);
      return;
    }
    NotificationManager nm = getSystemService(NotificationManager.class);
    boolean specific =
        nm.areNotificationsEnabled() && nm.getNotificationChannel(Monitor.CHANNEL) != null;
    Intent show =
        new Intent(
                specific
                    ? Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
                    : Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
    if (specific) show.putExtra(Settings.EXTRA_CHANNEL_ID, Monitor.CHANNEL);
    try {
      startActivity(show);
    } catch (ActivityNotFoundException | SecurityException e) {
      startActivity(
          new Intent(
              Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
              android.net.Uri.fromParts("package", getPackageName(), null)));
    }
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
    if (request == 10) {
      render();
      return;
    }
    if (request == 12) {
      if (fullScanAllowed()) nearbyProbe();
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
                      .remove("routeHelp")
                      .remove("transferTime")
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

  private boolean showsPower() {
    return page == HOME || page == READINGS || page == PROBES;
  }

  @Override
  public void onResume() {
    super.onResume();
    resumed = true;
    if (widgetPicker != null) widgetPicker.checkResult();
    LocaleRefresh.sync(this);
    updateWallpaper();
    Monitor.homeVisible = page == HOME;
    Monitor.powerVisible = showsPower();
    Monitor.uiChanged = this::invalidateState;
    latestAction = prefs.getLong("transferTime", 0);
    lastStatus = local(prefs.getString("transferNote", ""));
    if (openOnResume && page == HOME) connectOnOpen();
    openOnResume = false;
    if (Monitor.visibilityChanged != null) Monitor.visibilityChanged.run();
    prefs.registerOnSharedPreferenceChangeListener(changed);
    if (PlayerAccess.changed != null) PlayerAccess.changed.run();
    render();
  }

  @Override
  public void onStop() {
    wallpaper.stop();
    super.onStop();
  }

  @Override
  public void onPause() {
    resumed = false;
    if (widgetPicker != null) widgetPicker.stop();
    Monitor.homeVisible = false;
    Monitor.powerVisible = false;
    Monitor.uiChanged = null;
    if (Monitor.visibilityChanged != null) Monitor.visibilityChanged.run();
    prefs.unregisterOnSharedPreferenceChangeListener(changed);
    main.removeCallbacks(paint);
    main.removeCallbacks(hideMessage);
    main.removeCallbacks(readTimeout);
    waitingForPower = false;
    Motion.hide(message, false);
    bottomTabs.snap();
    for (ChargeDial dial : dials) dial.finish();
    main.removeCallbacks(refreshVisible);
    super.onPause();
  }
}
