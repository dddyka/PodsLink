// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.accessibilityservice.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.os.*;
import android.view.accessibility.*;
import android.widget.Toast;
import java.util.*;

/** A user-initiated, time-limited action on one paired device's system settings page. */
public final class SystemDetail extends AccessibilityService {
  static final String[] HOSTS = {"com.android.settings", "com.xiaomi.bluetooth"};
  static SystemDetail bound;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Set<String> names = new HashSet<>();
  private String address;
  private int mode;
  private boolean clicked, identified, ambiguous;
  private long expires;
  private final Runnable inspect = this::inspectPage;
  private final Runnable timeout =
      () ->
          finish(
              !identified
                  ? "未识别这副耳机的系统详情页"
                  : mode == 0 ? "系统详情没有可识别的电量" : clicked ? "已点按系统选项，页面未确认模式" : "系统详情没有可操作的对应模式");

  @Override
  protected void onServiceConnected() {
    bound = this;
    events(false);
  }

  private void events(boolean on) {
    AccessibilityServiceInfo info = getServiceInfo();
    if (info == null) return;
    info.eventTypes =
        on
            ? AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            : 0;
    info.packageNames = HOSTS.clone();
    setServiceInfo(info);
  }

  static boolean begin(String mac, int requested) {
    SystemDetail s = bound;
    if (s == null
        || !BluetoothAdapter.checkBluetoothAddress(mac)
        || (requested != 0 && (requested < 2 || requested > 4))) return false;
    s.reset();
    try {
      BluetoothAdapter a = s.getSystemService(BluetoothManager.class).getAdapter();
      BluetoothDevice device = a.getRemoteDevice(mac);
      if (device.getBondState() != BluetoothDevice.BOND_BONDED) return false;
      s.addName(device.getAlias());
      s.addName(device.getName());
      for (BluetoothDevice d : a.getBondedDevices())
        if (!mac.equalsIgnoreCase(d.getAddress())
            && (s.names.contains(d.getName()) || s.names.contains(d.getAlias())))
          s.ambiguous = true;
    } catch (RuntimeException e) {
      return false;
    }
    s.address = mac;
    s.mode = requested;
    s.expires = SystemClock.elapsedRealtime() + 25_000;
    s.events(true);
    s.main.postDelayed(s.timeout, 25_000);
    return true;
  }

  private void addName(String n) {
    if (n != null && !n.isBlank()) names.add(n.strip());
  }

  private boolean systemHost(String pkg) {
    if (!Arrays.asList(HOSTS).contains(pkg)) return false;
    try {
      return (getPackageManager().getApplicationInfo(pkg, 0).flags
              & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))
          != 0;
    } catch (Exception e) {
      return false;
    }
  }

  @Override
  public void onAccessibilityEvent(AccessibilityEvent e) {
    if (address == null
        || e == null
        || e.getPackageName() == null
        || !Arrays.asList(HOSTS).contains(e.getPackageName().toString())) return;
    if (!main.hasCallbacks(inspect)) main.postDelayed(inspect, 100);
  }

  static String text(AccessibilityNodeInfo n) {
    CharSequence t = n.getText();
    if (t == null || t.length() == 0) t = n.getContentDescription();
    return t == null ? "" : t.toString().strip();
  }

  private static List<AccessibilityNodeInfo> nodes(AccessibilityNodeInfo root) {
    List<AccessibilityNodeInfo> list = new ArrayList<>();
    list.add(root);
    for (int i = 0; i < list.size() && list.size() < 320; i++) {
      AccessibilityNodeInfo n = list.get(i);
      for (int j = 0; j < n.getChildCount() && list.size() < 320; j++) {
        AccessibilityNodeInfo child = n.getChild(j);
        if (child != null && child.isVisibleToUser()) list.add(child);
      }
    }
    return list;
  }

  private static boolean detailMarker(String t) {
    return Set.of(
            "取消配对",
            "解除配对",
            "解除配對",
            "中斷連線",
            "媒體音訊",
            "ペア設定を解除",
            "接続を解除",
            "メディアの音声",
            "등록 해제",
            "연결 해제",
            "미디어 오디오",
            "忽略设备",
            "断开连接",
            "媒体音频",
            "重命名",
            "取消配對",
            "unpair",
            "forget",
            "forget device",
            "disconnect",
            "media audio",
            "rename")
        .contains(t.toLowerCase(Locale.ROOT));
  }

  static boolean selectedPage(
      boolean list,
      boolean hasDetail,
      boolean addressShown,
      boolean uniqueName,
      boolean namedHeader,
      boolean namedText,
      int detailControls) {
    return !list
        && hasDetail
        && (addressShown || uniqueName && (namedHeader || namedText && detailControls >= 2));
  }

  private void inspectPage() {
    if (address == null) return;
    if (SystemClock.elapsedRealtime() >= expires) {
      timeout.run();
      return;
    }
    if (!address.equals(Store.of(this).getString("pod", ""))) {
      finish("耳机选择已更改");
      return;
    }
    AccessibilityNodeInfo root = getRootInActiveWindow();
    if (root == null
        || root.getPackageName() == null
        || !systemHost(root.getPackageName().toString())) return;
    List<AccessibilityNodeInfo> list = nodes(root);
    boolean named = false, mac = false, details = false, deviceList = false;
    Set<String> markers = new HashSet<>();
    boolean exactName = false;
    for (AccessibilityNodeInfo n : list) {
      String t = text(n), id = n.getViewIdResourceName();
      if ((n.isHeading()
              || id != null
                  && (id.contains("toolbar")
                      || id.endsWith("/entity_header_title")
                      || id.endsWith("/action_bar_title")
                      || id.endsWith("/collapsing_title")))
          && names.contains(t)) named = true;
      if (t.equalsIgnoreCase(address)) mac = true;
      if (names.contains(t)) exactName = true;
      if (detailMarker(t)) {
        details = true;
        markers.add(t.toLowerCase(Locale.ROOT));
      }
      if (Set.of(
              "配对新设备",
              "與新裝置配對",
              "可用的裝置",
              "新しいデバイスとペア設定",
              "使用可能なデバイス",
              "새 기기와 페어링",
              "사용 가능한 기기",
              "可用设备",
              "pair new device",
              "available devices",
              "已配对的设备",
              "可用的设备")
          .contains(t.toLowerCase(Locale.ROOT))) deviceList = true;
    }
    if (!selectedPage(deviceList, details, mac, !ambiguous, named, exactName, markers.size()))
      return;
    identified = true;
    if (mode == 0) {
      readLevels(list);
      return;
    }
    for (AccessibilityNodeInfo n : list) {
      if (DetailText.mode(text(n)) != mode) continue;
      AccessibilityNodeInfo target = n;
      for (int i = 0; i < 2 && !target.isClickable() && !target.isCheckable(); i++) {
        AccessibilityNodeInfo parent = target.getParent();
        if (parent == null || parent.getChildCount() > 3) break;
        // Never actuate a group containing several mode options.
        if (nodes(parent).stream()
            .anyMatch(v -> DetailText.mode(text(v)) != 0 && DetailText.mode(text(v)) != mode))
          break;
        target = parent;
      }
      if (n.isChecked() || n.isSelected() || target.isChecked() || target.isSelected()) {
        finish("系统详情已确认 · " + ListenMode.name(mode));
        return;
      }
      if (!clicked && target.isEnabled() && target.isClickable()) {
        clicked = target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        if (clicked) main.postDelayed(inspect, 350);
      }
      return;
    }
  }

  private void readLevels(List<AccessibilityNodeInfo> list) {
    int[] values = {-1, -1, -1, -1};
    for (AccessibilityNodeInfo n : list) {
      String t = text(n);
      if (t.length() > 220) continue;
      int[] one = DetailText.levels(t);
      for (int i = 0; i < 4; i++) if (one[i] >= 0) values[i] = one[i];
      if (n.getChildCount() != 2) continue;
      AccessibilityNodeInfo a = n.getChild(0), b = n.getChild(1);
      if (a == null || b == null) continue;
      String label = text(a), number = text(b);
      if (label.length() > 24 || !number.matches("[0-9]{1,3}\\s*[%％]")) continue;
      one = DetailText.levels(label + " " + number);
      for (int i = 0; i < 4; i++) if (one[i] >= 0) values[i] = one[i];
    }
    android.content.SharedPreferences p = Store.of(this);
    android.content.SharedPreferences.Editor edit = p.edit();
    long now = System.currentTimeMillis();
    boolean parts = false;
    for (int i = 0; i < 3; i++)
      if (values[i] >= 0) {
        Store.reading(p, edit, Store.PARTS[i], values[i], null, 4, now);
        parts = true;
      }
    if (!parts && values[3] < 0) return;
    if (parts) edit.putLong("readAt", now);
    if (values[3] >= 0)
      edit.putBoolean("systemCached", false)
          .putInt("systemLevel", values[3])
          .putLong("systemAt", now);
    edit.apply();
    BatteryWidget.refresh(this);
    finish(parts ? "已读取系统详情中的分项电量" : "已读取系统详情中的整体电量");
  }

  private void finish(String message) {
    if (address == null) return;
    Store.of(this).edit().putString("detailNote", message).apply();
    Toast.makeText(this, UiText.local(this, message), Toast.LENGTH_SHORT).show();
    reset();
  }

  private void reset() {
    address = null;
    names.clear();
    mode = 0;
    clicked = false;
    identified = false;
    ambiguous = false;
    main.removeCallbacksAndMessages(null);
    events(false);
  }

  @Override
  public void onInterrupt() {
    reset();
  }

  @Override
  public boolean onUnbind(Intent i) {
    if (bound == this) bound = null;
    reset();
    return super.onUnbind(i);
  }

  @Override
  public void onDestroy() {
    if (bound == this) bound = null;
    reset();
    super.onDestroy();
  }
}
