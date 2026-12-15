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
  int page, group, diagnosticParent;
  boolean resumed, backRegistered;
  final Map<View, Integer> sections = new LinkedHashMap<>();
  ScrollView scroll;
  TextView title, diagnosis, handoffNote;
  Button nav;
  final android.window.OnBackInvokedCallback back =
      () -> showPage(page == 2 ? diagnosticParent : 0);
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
    page = state == null ? 0 : state.getInt("page", 0);
    diagnosticParent = state == null ? 0 : state.getInt("diagnosticParent", 0);
    buildScreen();
  }

  @Override
  protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    out.putInt("page", page);
    out.putInt("diagnosticParent", diagnosticParent);
  }

  void buildScreen() {
    accent = prefs.getInt("appColor", Palette.DEFAULT);
    INK = Palette.mix(accent, Color.BLACK, .69f);
    GREEN = Palette.mix(accent, Color.BLACK, .49f);
    DIM = Palette.mix(INK, Color.WHITE, .2f);
    PAPER = Palette.mix(accent, Color.WHITE, .93f);
    surface = Palette.mix(accent, Color.WHITE, .985f);
    MINT = Palette.ink(accent);
    group = 0;
    sections.clear();
    scroll = new ScrollView(this);
    scroll.setBackgroundColor(PAPER);
    scroll.setFillViewport(true);
    root = column();
    scroll.addView(root);
    root.setPadding(dp(20), dp(12), dp(20), dp(28));
    scroll.setOnApplyWindowInsetsListener(
        (v, i) -> {
          android.graphics.Insets bars =
              i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
          return i;
        });
    getWindow().setDecorFitsSystemWindows(false);
    setContentView(scroll);
    LinearLayout header = new LinearLayout(this);
    header.setGravity(Gravity.CENTER_VERTICAL);
    root.addView(header);
    title = label("", 28, INK, true);
    header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
    nav = new Button(this, null, android.R.attr.borderlessButtonStyle);
    nav.setTextColor(GREEN);
    nav.setOnClickListener(
        v -> {
          if (page == 0) showPage(1);
          else back.onBackInvoked();
        });
    header.addView(nav);
    section = card(accent);
    section.addView(label("AirPods Pro 3", 23, MINT, true));
    link = label("", 15, MINT, true);
    section.addView(link);
    LinearLayout battery = new LinearLayout(this);
    battery.setPadding(0, dp(13), 0, dp(9));
    section.addView(battery);
    String[] parts = {"左耳", "右耳", "充电盒"};
    for (int i = 0; i < 3; i++) {
      LinearLayout col = column();
      battery.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
      col.addView(label(parts[i], 13, MINT, false));
      levels[i] = label("—", 28, MINT, true);
      col.addView(levels[i]);
      details[i] = label("", 11, MINT, false);
      col.addView(details[i]);
    }
    last = label("", 12, MINT, false);
    section.addView(last);

    LinearLayout actions = new LinearLayout(this);
    section.addView(actions);
    Button take =
        button(
            actions,
            "切到本机",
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
    take.setTextColor(MINT);
    Button batteryAction = button(actions, "读取电量", () -> permit(this::readBattery));
    batteryAction.setTextColor(MINT);
    for (Button action : new Button[] {take, batteryAction}) {
      action.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
      action.setGravity(Gravity.CENTER);
    }

    section = card(surface);
    heading("听音模式");
    LinearLayout modeRow = new LinearLayout(this);
    section.addView(modeRow);
    for (int mode = 2; mode <= 4; mode++) {
      int selected = mode;
      Button choice = new Button(this);
      choice.setText(ListenMode.name(mode));
      choice.setTextSize(14);
      choice.setMinWidth(0);
      choice.setMinimumWidth(0);
      choice.setPadding(dp(2), 0, dp(2), 0);
      choice.setOnClickListener(
          v ->
              permit(
                  () -> startForegroundService(serviceIntent("MODE").putExtra("mode", selected))));
      modeRow.addView(choice, new LinearLayout.LayoutParams(0, -2, 1));
      modeButtons[mode - 2] = choice;
    }
    modeStatus = label("", 14, DIM, false);
    section.addView(modeStatus);
    systemModes = button("用系统耳机详情切换", this::systemModeMenu);
    button("连接诊断", () -> showPage(2));
    section = card(surface);
    heading("双机切换");
    handoffNote = label("", 15, INK, false);
    section.addView(handoffNote);
    give = button("交给另一台手机", () -> serviceAction("GIVE"));
    button("双机自检", () -> showPage(2));
    group = 1;

    section = card(surface);
    heading("耳机与监听");
    podButton = button("", () -> permit(() -> choose(false)));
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
    scan = label("", 13, DIM, false);
    section.addView(scan);
    scanPermission = button("允许完整蓝牙扫描", this::requestFullScan);
    toggle("系统回收或重启后恢复监听", "restore", true, false);
    button(
        "系统后台设置",
        () ->
            startActivity(
                new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", getPackageName(), null))));
    toggle("打开 App 时连接空闲耳机", "autoOpen", true, false);
    button("打开系统蓝牙设置", () -> openSettings(Settings.ACTION_BLUETOOTH_SETTINGS));

    section = card(surface);
    heading("佩戴与播放");
    toggle("摘下一只耳机时暂停", "wear", true, false);
    toggle("戴回时继续原播放器", "resume", true, false);
    accessButton = button("", () -> openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
    section.addView(label("允许通知使用权后，可控制支持系统媒体会话的播放器。只恢复两分钟内由随听暂停的播放。", 13, DIM, false));

    section = card(surface);
    heading("双机音频切换");
    section.addView(label("两台手机先在系统蓝牙中互相配对，再分别选择同一副耳机和对方手机。", 14, DIM, false));
    peerButton = button("", () -> permit(() -> choose(true)));
    association = button("授权系统管理这副耳机", () -> permit(() -> associate(false)));

    button("授权对端手机出现时恢复监听", () -> permit(() -> associate(true)));
    toggle("另一台开始播放时交出耳机", "switch", false, true);
    peerStatus = label("", 14, DIM, false);
    section.addView(peerStatus);
    platform = label("", 13, DIM, false);
    section.addView(platform);
    transfer = label("", 14, GREEN, true);
    section.addView(transfer);

    section = card(surface);
    heading("外观");
    button("界面颜色", () -> pick(false));
    button("小组件颜色", () -> pick(true));
    section = card(surface);
    button("电量与控制通道诊断", () -> showPage(2));
    section = card(surface);
    heading("关于随听 Pods 17");
    section.addView(
        label(
            "0.5.2 测试版 · 面向 Android 17（API 37）\n"
                + "按用户需求由 AI（ChatGPT / Codex）制作，包含第三方组件。独立项目，未经设备厂商认证。",
            14,
            DIM,
            false));
    button("开源许可与源码 · GPLv3", this::showProjectLicense);
    button("第三方组件与许可", this::showLicenses);
    group = 2;
    section = card(surface);
    heading("双机自检");
    connectionTest = label("", 14, DIM, false);
    section.addView(connectionTest);
    check = button("检查双机连接与授权", () -> permit(() -> serviceAction("CHECK")));
    button("授权本机管理这副耳机", () -> permit(() -> associate(false)));
    section = card(surface);
    heading("电量与听音模式");
    diagnosis = label("", 14, DIM, false);
    section.addView(diagnosis);
    button("从系统耳机详情读取电量", () -> permit(() -> detail(0)));
    button("近场检测 12 秒", () -> permit(this::readBattery));
    probe = button("重新检测控制通道", () -> serviceAction("PROBE"));
    section = card(surface);
    heading("广播密钥");
    keyStatus = label("", 14, DIM, false);
    section.addView(keyStatus);
    requestKeys = button("从已连接的耳机读取密钥", () -> serviceAction("KEYS"));
    manualKeys = button("手动输入 IRK / ENC", this::enterKeys);
    section = card(surface);
    heading("桌面电量小组件");
    section.addView(label("长按桌面空白处 → 小组件（添加工具）→ 随听电量。选好尺寸后，长按边框可调整。", 14, DIM, false));
    showPage(page);
    render();
  }

  void showPage(int n) {
    if (n == 2 && page != 2) diagnosticParent = page;
    page = n;
    for (Map.Entry<View, Integer> e : sections.entrySet())
      e.getKey().setVisibility(e.getValue() == page ? View.VISIBLE : View.GONE);
    title.setText(page == 0 ? "随听 Pods" : page == 1 ? "设置" : "连接诊断");
    nav.setText(page == 0 ? "设置" : "返回");
    if (page != 0 && !backRegistered) {
      getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, back);
      backRegistered = true;
    }
    if (page == 0 && backRegistered) {
      getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
      backRegistered = false;
    }
    scroll.scrollTo(0, 0);
  }

  void showProjectLicense() {
    showNotice(
        "开源许可与源码",
        "GPL-3.0.txt",
        "随听 Pods 17 · 0.5.2\nGPL-3.0-only · 仅限 GNU 通用公共许可证第 3 版。\n"
            + "你可以依照许可使用、修改和再分发本程序。程序按现状提供，在法律允许范围内不附带担保。\n"
            + "对应源码与安装包一同提供，文件名为 PodsLink-0.5.2-source.zip。第三方库保留其原许可。\n\n");
  }

  void showLicenses() {
    showNotice("第三方组件与许可", "THIRD_PARTY_NOTICES.txt", "");
  }

  private void showNotice(String heading, String asset, String preface) {
    String notice;
    try (var stream = getAssets().open(asset)) {
      notice = preface + new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    } catch (java.io.IOException e) {
      notice = preface + "未能读取许可文件，请查看源码中的 LICENSE 和 THIRD_PARTY.md。";
    }
    Palette.tintDialog(
        new AlertDialog.Builder(this)
            .setTitle(heading)
            .setMessage(notice)
            .setPositiveButton("关闭", null)
            .show(),
        accent);
  }

  void pick(boolean widget) {
    String key = widget ? "widgetColor" : "appColor";
    Palette.choose(
        this,
        widget ? "小组件颜色" : "界面颜色",
        prefs.getInt(key, Palette.DEFAULT),
        color -> {
          prefs.edit().putInt(key, color).apply();
          if (widget) BatteryWidget.refresh(this);
          else buildScreen();
        });
  }

  void systemModeMenu() {
    String[] items = {ListenMode.name(2), ListenMode.name(3), ListenMode.name(4)};
    Palette.tintDialog(
        new AlertDialog.Builder(this)
            .setTitle("选择系统详情中的模式")
            .setItems(items, (d, n) -> permit(() -> detail(n + 2)))
            .setNegativeButton("取消", null)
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
              .setTitle("使用系统耳机详情")
              .setMessage("开启「随听 · 系统耳机详情」后，返回随听再点一次。只在你点按后查看所选耳机的系统页面，最多 25 秒。也可以直接打开系统页面手动操作。")
              .setPositiveButton(
                  "去开启辅助", (d, w) -> openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS))
              .setNeutralButton("手动查看", (d, w) -> openHeadset(mac))
              .setNegativeButton("取消", null)
              .show(),
          accent);
      return;
    }
    if (!SystemDetail.begin(mac, mode)) {
      toast("请确认耳机已配对，并已允许附近设备权限");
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
      toast("请点这副耳机旁的设置图标");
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
    s.setMinHeight(dp(48));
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
          if (key.equals("restore")) Presence.configure(this);
          if (restart && Monitor.active && Store.bluetoothAllowed(this)) startMonitor();
          render();
        });
  }

  void render() {
    if (power == null || platform == null) return;
    boolean authorized = managed();
    boolean active = Monitor.active;
    link.setText(Monitor.connected ? "耳机已连接本机" : active ? "监听中 · 耳机未连接本机" : "监听已关闭");
    for (int i = 0; i < 3; i++) {
      String key = Store.PARTS[i];
      levels[i].setText(Store.battery(prefs, key));
      details[i].setText(Store.detail(prefs, key));
    }
    if (modeStatus != null) {
      modeStatus.setText(Monitor.modeNote);
      boolean dual = prefs.getBoolean("switch", false);
      boolean hasPeer = !prefs.getString("peer", "").isEmpty();
      check.setEnabled(dual && hasPeer && active);
      connectionTest.setText(
          "随听 0.5.2 · 双机兼容 0.5.0 至 0.5.2\n本机管理耳机 · "
              + (authorized ? "已授权" : "未授权")
              + "\n媒体控制 · "
              + (Store.playerAccess(this) ? "已授权" : "未授权")
              + "\n"
              + (!dual ? "双机切换未开启" : !hasPeer ? "请先选择对端手机" : !active ? "请先开启监听" : Monitor.peerNote)
              + "\n"
              + prefs.getString("transferNote", "尚未交接"));
      diagnosis.setText(
          Build.MANUFACTURER
              + " "
              + Build.MODEL
              + " · Android "
              + Build.VERSION.RELEASE
              + "\n"
              + "完整扫描权限 · "
              + (fullScanAllowed() ? "已授权" : "未授权")
              + "\n系统定位 · "
              + (getSystemService(android.location.LocationManager.class).isLocationEnabled()
                  ? "开启"
                  : "关闭")
              + "\n"
              + prefs.getString("probeNote", "尚未运行近场检测")
              + "\n"
              + prefs.getString("basNote", "尚无标准电量读数")
              + "\n"
              + prefs.getString("detailNote", "")
              + "\n"
              + Monitor.modeNote
              + "\n"
              + prefs.getString("restoreNote", ""));

      keyStatus.setText(keysText());
      boolean chosen = !prefs.getString("pod", "").isEmpty();
      requestKeys.setEnabled(Monitor.connected);
      manualKeys.setEnabled(chosen);
      peerStatus.setText(Monitor.peerNote);
      scanPermission.setVisibility(fullScanAllowed() ? View.GONE : View.VISIBLE);
      probe.setEnabled(Monitor.connected);
      systemModes.setVisibility(
          Monitor.connected && !Monitor.modeAvailable ? View.VISIBLE : View.GONE);
      for (int i = 0; i < modeButtons.length; i++) {
        Button b = modeButtons[i];
        boolean current = Monitor.connected && Monitor.confirmedMode == i + 2;
        b.setText((current ? "✓ " : "") + ListenMode.name(i + 2));
        b.setContentDescription(ListenMode.name(i + 2) + (current ? "，当前模式" : ""));
        b.setEnabled(Monitor.connected);
        b.setBackgroundTintList(
            android.content.res.ColorStateList.valueOf(current ? accent : PAPER));
        b.setTextColor(current ? MINT : b.isEnabled() ? INK : DIM);
      }
    }
    long at = prefs.getLong("readAt", 0);
    long systemAt = prefs.getLong("systemAt", 0);
    String summary =
        at == 0
            ? (prefs.contains("left") || prefs.contains("right") || prefs.contains("box")
                ? "仅有系统缓存，等待耳机更新"
                : "等待分项电量，可将充电盒靠近并开盖")
            : "最近分项读数  " + Store.time(at);
    if (systemAt > 0)
      summary += "\n系统整体读数  " + prefs.getInt("systemLevel", 0) + "% · " + Store.time(systemAt);
    last.setText(summary);
    podButton.setText("选择耳机   " + prefs.getString("podName", "未选择"));
    peerButton.setText("选择对端手机   " + prefs.getString("peerName", "未选择"));
    give.setVisibility(
        active && Monitor.connected && prefs.getBoolean("switch", false)
            ? View.VISIBLE
            : View.GONE);
    power.setText(active ? "停止后台监听" : "开始后台监听");
    scan.setText(active ? prefs.getString("scanNote", "启动中…") : "先在系统蓝牙中配对耳机，再选择耳机并开始监听。");
    accessButton.setText(Store.playerAccess(this) ? "媒体控制权限已开启 · 管理" : "开启媒体控制权限");
    platform.setText(authorized ? "已授权本机管理耳机" : "请在两台手机分别授权系统管理这副耳机。");
    String state = prefs.getString("transferNote", "");
    if (!prefs.getBoolean("switch", false)) state = "双机切换已关闭";
    else if (prefs.getString("peer", "").isEmpty()) state = "请选择另一台已配对手机";
    else if (!active) state = "请开启后台监听";
    else if (!Store.playerAccess(this) && state.isEmpty()) state = "使用系统音轨检测；可授权媒体控制以便暂停原播放器";
    else if (state.isEmpty()) state = "等待本机或对端开始播放";
    if (!prefs.getBoolean("switch", false) && !prefs.getString("transferNote", "").isEmpty())
      state = prefs.getString("transferNote", "");
    transfer.setText(state);
    handoffNote.setText(state + "\n" + Monitor.peerNote);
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
            .setTitle("完整蓝牙扫描")
            .setMessage("部分系统需要精确位置权限才会交付耳机广播。随听只读取蓝牙广播中的电量和佩戴状态。")
            .setPositiveButton(
                "继续",
                (d, w) ->
                    requestPermissions(
                        new String[] {
                          Manifest.permission.ACCESS_COARSE_LOCATION,
                          Manifest.permission.ACCESS_FINE_LOCATION
                        },
                        12))
            .setNegativeButton("取消", null)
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
    field.setHint("32 位十六进制或 Base64");
    field.setTextSize(15);
    form.addView(field);
    return field;
  }

  private void enterKeys() {
    String mac = prefs.getString("pod", "");
    if (mac.isEmpty()) return;
    LinearLayout form = column();
    form.setPadding(dp(20), dp(12), dp(20), 0);
    EditText irk = keyInput(form, "身份密钥 IRK");
    EditText enc = keyInput(form, "加密密钥 ENC");
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("输入这副耳机的密钥")
            .setView(form)
            .setPositiveButton("保存", null)
            .setNegativeButton("取消", null)
            .setNeutralButton(
                "清除已存密钥",
                (d, w) ->
                    Palette.tintDialog(
                        new AlertDialog.Builder(this)
                            .setMessage("清除本机为这副耳机保存的 IRK 和 ENC？下次连接时会重新向耳机请求。")
                            .setNegativeButton("取消", null)
                            .setPositiveButton(
                                "清除",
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
                          fields[i].setError("请输入 16 字节的密钥");
                          return;
                        }
                      }
                      if (values[0] == null && values[1] == null) {
                        irk.setError("至少输入一项");
                        return;
                      }
                      if (!Vault.save(prefs, mac, values[0], values[1])) {
                        toast("保存失败，请重试");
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
    connectOnOpen();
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
      else if (!fullScanAllowed()) toast("完整扫描需要精确位置权限，仍可使用耳机直读。");
      render();
      return;
    }
    if (request != 9) return;
    Runnable then = afterPermission;
    afterPermission = null;
    if (then != null && Store.bluetoothAllowed(this)) then.run();
    else toast("需要允许附近设备，才能选择和监听耳机。");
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
      toast("请先在系统设置中完成蓝牙配对");
      openSettings(Settings.ACTION_BLUETOOTH_SETTINGS);
      return;
    }
    String[] names = new String[devices.size()];
    for (int i = 0; i < names.length; i++) {
      BluetoothDevice d = devices.get(i);
      names[i] =
          (d.getName() == null ? "蓝牙设备" : d.getName()) + "   ·   " + d.getAddress().substring(12);
    }
    Palette.tintDialog(
        new AlertDialog.Builder(this)
            .setTitle(phone ? "选择另一台手机" : "选择你的 AirPods Pro 3")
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
            .setNegativeButton("取消", null)
            .show(),
        accent);
  }

  void associate(boolean peer) {
    String mac = prefs.getString(peer ? "peer" : "pod", "");
    if (mac.isEmpty()) {
      toast(peer ? "请先选择对端手机" : "请先选择耳机");
      return;
    }
    CompanionDeviceManager m = getSystemService(CompanionDeviceManager.class);
    if (m == null) {
      toast("系统未提供伴生设备管理");
      return;
    }
    if (Presence.association(this, mac) >= 0) {
      toast(peer ? "对端手机已获得系统授权" : "这副耳机已获得系统授权");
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
              toast("无法打开系统授权页");
            }
          }

          @Override
          public void onAssociationCreated(AssociationInfo info) {
            Presence.configure(Home.this);
            render();
            toast(peer ? "对端手机已获得授权" : "耳机已获得授权");
          }

          @Override
          public void onFailure(CharSequence reason) {
            toast(peer ? "请让另一台手机在系统蓝牙页保持可发现，再次授权" : "授权未完成，可将耳机靠近并开盖后重试");
          }
        };
    try {
      m.associate(req, getMainExecutor(), callback);
    } catch (RuntimeException ex) {
      toast("系统未能开始授权，请检查蓝牙设置");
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
