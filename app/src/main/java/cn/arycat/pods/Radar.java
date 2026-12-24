// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.os.*;
import java.util.*;
import java.util.function.IntConsumer;

final class Radar extends ScanCallback {
  final Context ctx;
  final SharedPreferences prefs;
  final Handler main;
  final BluetoothAdapter adapter;
  final WearEdges wear = new WearEdges();
  final IntConsumer edge;
  final Runnable resetMedia;
  final String selected;

  BluetoothLeScanner scanner;
  boolean legacyOnly, closed, burst, continuous;
  private boolean manualBurst, watchingWear, visible, quiet, screenRequested;
  private final Runnable screenLimit = this::endScreenScan;

  private void endScreenScan() {
    visible = false;
    if (!watchingWear) continuous(false);
    else {
      wearSeenAt = SystemClock.elapsedRealtime();
      main.removeCallbacks(silence);
      main.postDelayed(silence, 30_000);
    }
  }

  private int retries;
  private long wearSeenAt, lastVisibleStart = -15_000;
  private final Runnable silence = this::stopIfSilent;

  private void stopIfSilent() {
    if (closed || !watchingWear || visible || quiet) return;
    long remaining = wearSeenAt + 30_000 - SystemClock.elapsedRealtime();
    if (remaining > 0) main.postDelayed(silence, remaining);
    else {
      quiet = true;
      continuous(false);
      note("未收到佩戴广播，已暂停扫描，下一次播放时重试");
    }
  }

  // A failing fallback must not search all night. Only usable headset frames extend it.
  void policy(boolean wearNeeded, boolean onScreen) {
    if (closed || (wearNeeded == watchingWear && screenRequested == onScreen)) return;
    if (screenRequested != onScreen) {
      screenRequested = onScreen;
      long t = SystemClock.elapsedRealtime();
      visible = onScreen && t - lastVisibleStart >= 12_000;
      main.removeCallbacks(screenLimit);
      if (visible) {
        lastVisibleStart = t;
        main.postDelayed(screenLimit, 12_000);
      }
    }
    watchingWear = wearNeeded;
    quiet = false;
    main.removeCallbacks(silence);
    if (wearNeeded && !visible) {
      wearSeenAt = SystemClock.elapsedRealtime();
      main.postDelayed(silence, 30_000);
    }
    continuous(visible || wearNeeded);
  }

  int appleFrames, matchedFrames, caseFrames, verifiedCases, unknownProximity;
  private int[] lastCase;
  private long lastCaseAt;
  private byte[] pendingCase;
  private long pendingAt;
  private boolean scanFailed;

  private String result(int nearby) {
    String detail =
        "Apple 广播 "
            + appleFrames
            + " 次 · Pro 3 耳机 "
            + matchedFrames
            + " 次"
            + "\n疑似充电盒 "
            + caseFrames
            + " 次 · 已解密 "
            + verifiedCases
            + " 次"
            + "\n其他近距格式 "
            + unknownProximity
            + " 次";
    if (scanFailed) return detail + "\n扫描未完成，请稍后重试";
    if (caseFrames > 0 && verifiedCases == 0)
      detail += enc == null ? "\n尚无 ENC，无法确认充电盒归属" : "\n未能验证充电盒格式或归属";
    if (matchedFrames == 0 && caseFrames == 0) detail += "\n本次未收到可识别的耳机或充电盒广播";
    if (nearby > 1) detail += "\n多组相似广播，未采纳未验证的估值";
    return detail;
  }

  final Set<String> candidates = new HashSet<>();
  private ScanResult tentative;
  long nextBurst;
  final Runnable endBurst = this::finishBurst;

  private void finishBurst() {
    if (closed) return;
    int nearby = candidates.size();
    String tentativeText = "";
    if (manualBurst && tentative != null && nearby == 1 && tentative.getScanRecord() != null) {
      Frame f =
          Frame.read(
              Frame.fromRecord(
                  tentative.getScanRecord().getBytes(),
                  tentative.getDataStatus() == ScanResult.DATA_TRUNCATED));
      if (f != null)
        tentativeText =
            "\n"
                + ctx.getString(R.string.unverified)
                + "  L "
                + estimate(f.left)
                + "  R "
                + estimate(f.right)
                + "  "
                + ctx.getString(R.string.case_short)
                + " "
                + estimate(f.box);
    }
    tentative = null;
    candidates.clear();
    if (manualBurst || !continuous) stopScan();
    burst = false;
    manualBurst = false;
    start();
    if (!continuous) note("待机省电，蓝牙电量扫描已暂停");
    prefs.edit().putString("probeNote", result(nearby) + tentativeText).apply();
  }

  private static String estimate(int n) {
    return n < 0 ? "—" : "≈" + n + "%";
  }

  void probe(boolean manual) {
    long now = SystemClock.elapsedRealtime();
    if (closed || burst && (manualBurst || !manual)) return;
    if (!manual && continuous && scanner != null) return;

    if (now < nextBurst) {
      note("为避免系统限流，约 " + ((nextBurst - now + 999) / 1000) + " 秒后可重新近场检测");
      return;
    }
    // Never cancel a running burst before checking the manual cooldown.
    if (manual && burst) main.removeCallbacks(endBurst);
    main.removeCallbacks(retry);
    stopScan();
    appleFrames = matchedFrames = caseFrames = verifiedCases = unknownProximity = 0;
    scanFailed = false;
    if (!Monitor.connected && !continuous) reloadKeys();
    tentative = null;
    candidates.clear();
    burst = true;
    manualBurst = manual;
    if (manual) {
      nextBurst = now + 45_000;
      previousLeft = -2;
    }
    prefs.edit().putString("probeNote", manual ? "正在近场检测，请贴近并打开充电盒" : "正在低功耗补读电量").apply();
    start();
    main.postDelayed(endBurst, manual ? 12_000 : 8000);
  }

  private void stopScan() {
    if (scanner != null)
      try {
        scanner.stopScan(this);
      } catch (RuntimeException ignored) {
      }
    scanner = null;
  }

  long writeAt, lastGood;
  int previousLeft = -2, previousRight = -2, previousBox = -2, previousCharge = -1;
  String current = "";
  byte[] irk, enc;
  long keyVersion = -1;
  int previousExactMask = -1;

  final Runnable retry = this::start;

  Radar(Context c, Handler h, BluetoothAdapter adapter, IntConsumer edge, Runnable resetMedia) {
    ctx = c;
    main = h;
    prefs = Store.of(c);
    selected = prefs.getString("pod", "");
    this.adapter = adapter;
    this.edge = edge;
    this.resetMedia = resetMedia;
  }

  void pauseForTransfer() {
    main.removeCallbacks(silence);
    main.removeCallbacks(screenLimit);
    manualBurst = watchingWear = visible = screenRequested = quiet = false;
    main.removeCallbacks(endBurst);
    main.removeCallbacks(retry);
    if (burst) prefs.edit().putString("probeNote", "双机交接时已结束本次扫描").apply();
    burst = false;
    continuous = false;
    tentative = null;
    candidates.clear();
    pendingCase = null;
    stopScan();
    wear.reset();
    current = "";

    previousLeft = -2;
    lastCase = null;
    previousCaseData = null;
    lastPayload = null;
  }

  void continuous(boolean wanted) {
    if (continuous == wanted) return;
    continuous = wanted;
    if (burst || closed) return;
    if (wanted) {
      retries = 0;
      start();
    } else {
      main.removeCallbacks(retry);
      stopScan();
      wear.reset();
      note("待机省电，蓝牙电量扫描已暂停");
    }
  }

  void start() {
    if (closed || scanner != null || !burst && !continuous) return;
    try {
      scanner = adapter.getBluetoothLeScanner();
      if (scanner == null) {
        later("蓝牙未开启");
        return;
      }
      // Limit background callbacks to the Pro 3 and case prefixes. A manual diagnostic
      // may still capture non-leading Apple records and unsupported layouts.
      List<ScanFilter> filters =
          manualBurst
              ? (ctx.getSystemService(PowerManager.class).isInteractive()
                  ? null
                  : List.of(new ScanFilter.Builder().setManufacturerData(76, new byte[0]).build()))
              : List.of(
                  new ScanFilter.Builder()
                      .setManufacturerData(76, new byte[] {7, 25, 1, 0x27, 0x20})
                      .build(),
                  new ScanFilter.Builder().setManufacturerData(76, new byte[] {7, 17, 6}).build());
      scanner.startScan(
          filters,
          new ScanSettings.Builder()
              .setLegacy(legacyOnly || !adapter.isLeExtendedAdvertisingSupported())
              .setScanMode(
                  manualBurst
                      ? ScanSettings.SCAN_MODE_LOW_LATENCY
                      : ScanSettings.SCAN_MODE_LOW_POWER)
              .build(),
          this);
      note("等待耳机广播，可将充电盒靠近手机并开盖");
    } catch (RuntimeException ex) {
      later("无法扫描，请检查附近设备权限和蓝牙");
    }
  }

  private void note(String message) {
    if (!message.equals(prefs.getString("scanNote", "")))
      prefs.edit().putString("scanNote", message).apply();
  }

  private void later(String message) {
    scanner = null;
    if (burst) scanFailed = true;
    note(message);
    main.removeCallbacks(retry);
    if (!closed && continuous && retries++ == 0) main.postDelayed(retry, 15_000);
  }

  @Override
  public void onScanFailed(int code) {
    if (closed) return;
    if (code == SCAN_FAILED_FEATURE_UNSUPPORTED && !legacyOnly) {
      legacyOnly = true;
      stopScan();
      start();
      return;
    }
    later("系统扫描暂不可用（" + code + "），稍后重试");
  }

  @Override
  public void onScanResult(int type, ScanResult result) {
    accept(result);
  }

  private byte[] lastPayload, previousCaseData;
  private String lastAddress = "";
  private long lastPacketAt, lastCasePacketAt;
  private boolean cachedIdentity;

  private void accept(ScanResult result) {
    if (closed || !burst && !continuous || result.getScanRecord() == null) return;
    ScanRecord record = result.getScanRecord();
    byte[] apple = record.getManufacturerSpecificData(76);
    if (burst && apple != null) appleFrames++;
    boolean truncated = result.getDataStatus() == ScanResult.DATA_TRUNCATED;
    byte[] payload = Frame.proximity(apple, truncated);
    if (payload == null) payload = Frame.fromRecord(record.getBytes(), truncated);
    byte[] caseData = CaseFrame.fromManufacturer(apple);
    if (caseData == null) caseData = CaseFrame.fromRecord(record.getBytes());
    if (payload == null && caseData == null) {
      if (burst && apple != null && apple.length > 0 && apple[0] == 7) unknownProximity++;
      return;
    }
    long now = SystemClock.elapsedRealtime();
    String pod = prefs.getString("pod", "");
    if (!selected.equals(pod)) return;
    reloadKeys();
    if (caseData != null) {
      if (burst) caseFrames++;
      if (enc == null) {
        pendingCase = caseData;
        pendingAt = now;
      } else if (manualBurst
          || !Arrays.equals(caseData, previousCaseData)
          || now - lastCasePacketAt >= 60_000) {
        lastCasePacketAt = now;
        previousCaseData = caseData;
        readCase(caseData);
      }
    }
    Frame f = Frame.read(payload);
    if (f == null) return;
    if (burst) matchedFrames++;
    String addr = result.getDevice().getAddress();
    boolean sameAddress = addr.equals(lastAddress);
    if (!burst && sameAddress && now - lastPacketAt < 300 && Arrays.equals(payload, lastPayload))
      return;
    if (!sameAddress) {
      lastAddress = addr;
      cachedIdentity = addr.equalsIgnoreCase(pod) || PodKeys.identifies(irk, addr);
    }
    lastPayload = payload;
    lastPacketAt = now;
    boolean trustworthy = cachedIdentity;
    if (!trustworthy && !Monitor.connected && !burst) return;
    if (irk != null && !trustworthy) {
      note("广播身份未匹配 · 检查 IRK 或打开充电盒");
      return;
    }
    if (burst && !trustworthy && irk == null) {
      if (result.getRssi() >= -84) {
        if (candidates.size() < 4) candidates.add(addr);
        tentative = result;
      }
      return;
    }
    if (burst && trustworthy) {
      tentative = null;
      candidates.add(addr);
    }
    // A nearby advertising address alone is not an identity. Manual diagnostics
    // can show an unverified sample, but it must never drive media or overwrite the pair.
    if (!trustworthy) return;
    if (!current.equals(addr) || now - lastGood > 12_000) {
      current = addr;

      wear.reset();
      resetMedia.run();
    }
    wearSeenAt = now;

    lastGood = now;

    // A model ID is shared by all pairs. Ambiguous advertisers never drive playback.
    note("已识别已配对耳机的广播");
    int[] exact = PodKeys.exact(enc, payload, f);
    int[] values = {f.left, f.right, f.box};
    int mask = f.chargeMask, exactMask = 0;
    if (exact != null)
      for (int i = 0; i < 3; i++)
        if (exact[i] != 255) {
          values[i] = exact[i] & 127;
          exactMask |= 1 << i;
          mask = (mask & ~(1 << i)) | (((exact[i] >>> 7) & 1) << i);
        }
    boolean changed =
        previousExactMask != exactMask
            || previousLeft != values[0]
            || previousRight != values[1]
            || previousBox != values[2]
            || previousCharge != mask;
    if (changed || now - writeAt > 75_000) {
      previousExactMask = exactMask;
      previousLeft = values[0];
      previousRight = values[1];
      previousBox = values[2];
      previousCharge = mask;
      writeAt = now;
      long wall = System.currentTimeMillis();
      SharedPreferences.Editor edit = prefs.edit();
      boolean received = false;
      for (int i = 0; i < 3; i++)
        received |=
            Store.reading(
                prefs,
                edit,
                Store.PARTS[i],
                values[i],
                (mask & (1 << i)) != 0,
                exact != null && exact[i] != 255 ? 2 : 1,
                wall);
      if (received) edit.putLong("readAt", wall);
      edit.apply();
      BatteryWidget.refresh(ctx);
    }

    int delta = wear.update(f.worn, now);
    if (delta != 0) edge.accept(delta);
  }

  void reloadKeys() {
    if (closed || !selected.equals(prefs.getString("pod", ""))) return;
    long version = prefs.getLong("keysChanged", 0);
    if (keyVersion == version) return;
    irk = Vault.load(prefs, selected, 1);
    enc = Vault.load(prefs, selected, 4);
    keyVersion = version;
    lastAddress = "";
    previousCaseData = null;
    if (enc != null && pendingCase != null && SystemClock.elapsedRealtime() - pendingAt < 15000)
      readCase(pendingCase);
    pendingCase = null;
  }

  private void readCase(byte[] data) {
    int[] values = CaseFrame.decode(enc, data);
    if (values == null) return;
    if (burst) verifiedCases++;
    long now = SystemClock.elapsedRealtime();
    if (Arrays.equals(values, lastCase) && now - lastCaseAt < 60000) return;
    lastCase = values;
    lastCaseAt = now;
    long wall = System.currentTimeMillis();
    SharedPreferences.Editor edit = prefs.edit();
    boolean received = false;
    for (int i = 0; i < 3; i++) {
      if (values[i] == 255) continue;
      received |=
          Store.reading(
              prefs, edit, Store.PARTS[i], values[i] & 127, (values[i] & 128) != 0, 2, wall);
    }
    if (received) edit.putLong("readAt", wall);
    edit.apply();
    note("已解密充电盒电量");
    BatteryWidget.refresh(ctx);
  }

  @Override
  public void onBatchScanResults(List<ScanResult> results) {
    for (ScanResult result : results) onScanResult(0, result);
  }

  void close() {
    closed = true;
    main.removeCallbacks(screenLimit);
    main.removeCallbacks(silence);
    pendingCase = null;
    irk = null;
    enc = null;
    main.removeCallbacks(endBurst);
    main.removeCallbacks(retry);
    if (scanner != null)
      try {
        scanner.stopScan(this);
      } catch (RuntimeException ignored) {
      }
    scanner = null;
  }
}
