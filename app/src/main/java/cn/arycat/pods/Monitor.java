// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.os.*;

public final class Monitor extends Service {
  static final String CHANNEL = "pods_monitor";
  static final int ID = 11;
  static volatile boolean active;
  static volatile boolean connected, transferring, onCall;
  static volatile int localStream = -1;
  private final Handler main = new Handler(Looper.getMainLooper());
  private SharedPreferences prefs;
  private long connectedSince;
  private String displayedNotice;
  private final Runnable updateNotice = this::refreshNotice;
  private final Runnable expireNotice = this::refreshNotice;
  private long nextWidgetExpiry = Long.MAX_VALUE;
  private final Runnable refreshWidgets = this::scheduleParts;

  private void scheduleParts() {
    main.removeCallbacks(refreshWidgets);
    if (!active) return;
    long now = System.currentTimeMillis(), due = Long.MAX_VALUE;
    // The notice can reach the same 90 s boundary a few ms earlier than the widget.
    // Always consume a due refresh before rearming, regardless of which fired first.
    if (now >= nextWidgetExpiry) BatteryWidget.refresh(this);
    for (String part : Store.PARTS) {
      long at = prefs.getLong(part + "At", 0);
      if (prefs.getBoolean(part + "Live", false) && now >= at && now < at + 90000)
        due = Math.min(due, at + 90000);
    }
    nextWidgetExpiry = due;
    if (due != Long.MAX_VALUE) main.postDelayed(refreshWidgets, due - now + 5);
  }

  private final SharedPreferences.OnSharedPreferenceChangeListener noticeChanges =
      (p, key) -> {
        if (active && StatusBattery.relevant(key) && !main.hasCallbacks(updateNotice))
          main.postDelayed(updateNotice, 180);
      };

  private void refreshNotice() {
    if (!active) return;
    scheduleParts();
    String state = connected ? "耳机已连接本机" : "等待耳机连接";
    String previous = displayedNotice;
    Notification n = notice(state);
    if (!displayedNotice.equals(previous))
      getSystemService(NotificationManager.class).notify(ID, n);
  }

  private Players players;
  private PlaybackGate playback;
  private Routes routes;
  private Radar radar;
  private Handoff flow;
  private ModeChannel modes;
  private PowerReader power;
  private final ModeIntent choice = new ModeIntent();
  private boolean releasing;
  private int repairs;
  private final Runnable retryChannel =
      () -> {
        if (connected && !releasing && modes != null && modes.failed) openPort();
      };
  private final Runnable startPort =
      () -> {
        if (connected && !releasing && modes == null) openPort();
      };
  static java.util.function.IntConsumer present;
  private boolean presencePending;
  private long presenceUntil;
  private final Runnable onAppearance = this::attemptPresence;

  private boolean backgroundEnabled() {
    return active
        && prefs.getBoolean("listeningWanted", false)
        && prefs.getBoolean("autoBackground", true);
  }

  private void companionAppeared(int id) {
    if (id >= 0 && id == prefs.getInt("observation", -1)) queuePresence();
    else if (id >= 0
        && id == prefs.getInt("peerObservation", -1)
        && flow != null
        && flow.peer instanceof Peer peer) peer.appeared();
  }

  private void queuePresence() {
    if (!backgroundEnabled()
        || releasing
        || connected
        || routes == null
        || flow == null
        || flow.busy
        || (presencePending && SystemClock.elapsedRealtime() <= presenceUntil)) return;
    main.removeCallbacks(onAppearance);
    presencePending = true;
    presenceUntil = SystemClock.elapsedRealtime() + 12_000;
    // Let Android finish a native connection first. A cold proxy notifies updateConnection.
    main.postDelayed(onAppearance, 650);
  }

  private void attemptPresence() {
    if (!presencePending || routes == null || !routes.available()) return;
    presencePending = false;
    if (!backgroundEnabled()
        || releasing
        || connected
        || flow == null
        || flow.busy
        || SystemClock.elapsedRealtime() > presenceUntil) return;
    if (players != null)
      flow.heardHeadset(prefs.getBoolean("lastOwner", false), players::playingNow);
  }

  private final Runnable reconsider = this::checkPlayback;

  private void checkPlayback() {
    if (active
        && routes != null
        && routes.available()
        && !routes.connected()
        && players != null
        && players.playingNow()
        && flow != null
        && (flow.peer != null || backgroundEnabled())) flow.take(players::playingNow);
  }

  private void syncPeer() {
    if (uiChanged != null) {
      boolean call = routes != null && routes.blockedByCall();
      int stream = routes != null && connected ? routes.streamState() : -1;
      if (stream != localStream || onCall != call) {
        onCall = call;
        localStream = stream;
        redraw();
      }
    }
    if (flow != null && flow.peer instanceof Peer peer) peer.changed();
  }

  private int localState() {
    if (flow == null || routes == null) return PeerWire.BUSY_FLAG;
    boolean here = routes.connected();
    boolean call = routes.blockedByCall();
    boolean busy =
        flow.busy
            || flow.yielded
            || releasing
            || !routes.available()
            || routes.competingOutput()
            || (!here && (!routes.released() || !routes.handsFreeReleased()));
    return (routes.canRequest(true) ? PeerWire.MANAGED : 0)
        | (players != null && players.canControl() ? PeerWire.MEDIA_ACCESS : 0)
        | (here ? PeerWire.CONNECTED : 0)
        | (busy ? PeerWire.BUSY_FLAG : 0)
        | (here && !call && (routes.streaming() || players != null && players.playingNow())
            ? PeerWire.PLAYING
            : 0)
        | (call ? PeerWire.CALL : 0)
        | (prefs.getBoolean("quickLink", true) ? PeerWire.KEEP_READY : 0);
  }

  private void onVisibility() {
    if (uiChanged == null) opening = false;
    scanPolicy();
    syncPeer();
    if (uiChanged != null && powerVisible && power != null) power.foreground();
    if (uiChanged != null && active) refreshNotice();
    if (uiChanged != null && flow != null && flow.peer instanceof Peer peer) peer.appeared();
  }

  static volatile boolean modeAvailable;
  static volatile int confirmedMode;
  static java.util.function.Supplier<Routes.Snapshot> radio;
  static volatile int peerFlags = -1;
  static volatile String peerNote = "对端未启用";
  static volatile String keyNote = "";
  private boolean locationForeground;
  private int directWear = -1;
  private final WearDebounce wearEvents =
      new WearDebounce(
          main::postDelayed,
          count -> {
            int prev = directWear;
            directWear = count;
            scanPolicy();
            if (prev < 0) players.forgetPause();
            else if (count != prev) worn(Integer.compare(count, prev));
          });
  static Runnable visibilityChanged;
  private long wearResumeUntil;
  private final Runnable endWearWindow = this::scanPolicy;

  private void scanPolicy() {
    if (radar == null) return;
    boolean playback =
        connected
            && prefs.getBoolean("wear", true)
            && directWear < 0
            && players != null
            && players.canControl()
            && (players.playingNow() || SystemClock.elapsedRealtime() < wearResumeUntil);
    boolean visibleScan =
        powerVisible
            && uiChanged != null
            && (connected
                ? !modeAvailable || !Store.live(prefs, "box")
                : routes != null && Vault.saved(prefs, routes.address(), 4));
    radar.policy(!releasing && playback, !releasing && visibleScan);
  }

  private long lastManual = -5000;

  private boolean acceptManual() {
    long now = SystemClock.elapsedRealtime();
    if (now - lastManual < 850 || flow != null && flow.busy) return false;
    lastManual = now;
    return true;
  }

  private void give() {
    if (flow != null && connected) flow.offer();
  }

  private final Runnable keyTimeout =
      () -> {
        if (routes != null) {
          boolean both =
              Vault.saved(prefs, routes.address(), 1) && Vault.saved(prefs, routes.address(), 4);
          keyNote = both ? "两项密钥已保存" : "耳机尚未返回全部密钥，可重新读取或手动输入";
          redraw();
        }
      };

  private void resetBroadcastWear() {
    if (directWear < 0 && players != null) players.forgetPause();
  }

  private boolean opening, checkRecoveredPlayback;

  private void opened(int count) {
    if (!active || !opening) return;
    if (routes == null || !routes.available()) {
      if (count < 12) main.postDelayed(() -> opened(count + 1), 350);
      else {
        opening = false;
        transferNote("蓝牙服务未就绪，可在系统设置连接", true);
      }
      return;
    }
    opening = false;
    if (!routes.connected() && flow != null) {
      if (!prefs.getString("peer", "").isEmpty() && !prefs.getBoolean("switch", false)) {
        transferNote("开启双机切换后，可在打开 App 时检查对端是否空闲", false);
      } else {
        flow.opened();
      }
    }
  }

  private void onPacket(byte[] frame) {
    if (routes == null || !routes.address().equals(prefs.getString("pod", ""))) return;
    int op = frame[4] & 255;
    if (op == 9) {
      int m = ListenMode.echo(frame, frame.length);
      if (m != 0) {
        confirmedMode = m;
        redraw();
      }
      return;
    }
    if (op == 49) {
      byte[][] pair = Packets.keys(frame);
      if (pair[0] != null || pair[1] != null)
        keyNote = Vault.save(prefs, routes.address(), pair[0], pair[1]) ? "耳机返回的密钥已保存" : "本机密钥存储失败";
      if (radar != null) radar.reloadKeys();
      redraw();
      return;
    }
    if (op == 6) {
      int count = Packets.worn(frame);
      if (count < 0) return;
      wearEvents.accept(count);
      return;
    }
    if (op != 4) return;
    if (power != null) power.direct(frame);
    scanPolicy();
  }

  static int appleHandsfreeLevel(Object raw) {
    if (!(raw instanceof Object[] args)
        || args.length < 3
        || !(args[0] instanceof Integer count)
        || count < 1
        || count > 16
        || args.length != 1 + 2 * count) return -1;
    for (int i = 0; i < count; i++) {
      if (Integer.valueOf(1).equals(args[1 + 2 * i])
          && args[2 + 2 * i] instanceof Integer gauge
          && gauge >= 0
          && gauge <= 9) return (gauge + 1) * 10;
    }
    return -1;
  }

  private void systemLevel(int value) {
    if (value >= 0 && value <= 100)
      prefs
          .edit()
          .putBoolean("systemCached", false)
          .putInt("systemLevel", value)
          .putLong("systemAt", System.currentTimeMillis())
          .apply();
  }

  static volatile String modeNote = "连接耳机后可检测听音模式";
  private PowerManager.WakeLock switchingLock;

  private Runnable incomingWake() {
    // One bounded lease per handoff. Do not stack a second lock if another
    // request is refused while a transfer is already being handled.
    if (switchingLock != null && switchingLock.isHeld()) return () -> {};
    awake();
    return () -> {
      if (flow == null || !flow.busy) releaseLock();
    };
  }

  private void awake() {
    if (switchingLock != null && switchingLock.isHeld()) return;
    if (switchingLock == null) {
      switchingLock =
          getSystemService(PowerManager.class)
              .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PodsLink:handoff");
      switchingLock.setReferenceCounted(false);
    }
    switchingLock.acquire(29_000);
  }

  private void manual(int remaining) {
    if (!active) return;
    if (flow != null && routes.available()) {
      flow.manual();
      return;
    }
    if (remaining > 0) main.postDelayed(() -> manual(remaining - 1), 350);
    else transferNote("蓝牙服务不可用，可打开系统蓝牙设置", true);
  }

  private void modeAction(String action, int mode) {
    if (routes == null || !routes.connected() || releasing) {
      modeNote = releasing ? "正在交出耳机，已取消模式操作" : "耳机未连接本机";
      redraw();
      return;
    }
    if ("MODE".equals(action)) {
      if (mode < 2 || mode > 4) return;
      if (modes != null && modes.usable && modes.waiting == mode) {
        redraw();
        return;
      }
      if (modes != null && modes.usable && modes.waiting == 0 && confirmedMode == mode) {
        modeNote = "耳机已回读 · " + ListenMode.name(mode);
        redraw();
        return;
      }
      if (modes != null && modes.usable && !modes.failed) {
        modes.set(mode);
        return;
      }
      choice.choose(mode, SystemClock.elapsedRealtime());
      if (modes == null || modes.failed) {
        repairs = 0;
        openPort();
      }
      modeNote = "等待耳机直连 · " + ListenMode.name(mode);
      redraw();
      return;
    }
    if ("KEYS".equals(action)) {
      keyNote = "正在向已配对耳机请求密钥";
      main.removeCallbacks(keyTimeout);
      main.postDelayed(keyTimeout, 18000);
      if (modes != null && modes.usable) {
        modes.requestKeys();
        return;
      }
    }
    repairs = 0;
    openPort();
  }

  private void openPort() {
    if (routes == null || !routes.connected() || releasing) return;
    main.removeCallbacks(startPort);
    main.removeCallbacks(retryChannel);
    if (modes != null) modes.close();
    wearEvents.reset();
    directWear = -1;
    modeAvailable = false;
    confirmedMode = 0;
    modes =
        new ModeChannel(
            routes.pod,
            main,
            new ModeChannel.Update() {
              public void show(boolean ok, String msg) {
                if (routes == null || !connected || releasing) return;
                modeAvailable = ok;
                modeNote = msg;
                if (!ok) {
                  confirmedMode = 0;
                  if (directWear >= 0) {
                    wearEvents.reset();
                    directWear = -1;
                    players.forgetPause();
                    if (radar != null) radar.wear.reset();
                  }
                  if (modes.failed) {
                    if (modes.retryable && repairs++ < 1) {
                      main.postDelayed(retryChannel, 1100);
                      modeNote = msg + " · 将重试一次";
                    } else {
                      if (choice.pending()) {
                        int selected = choice.pop(SystemClock.elapsedRealtime());
                        modeNote =
                            msg
                                + (selected == 0
                                    ? " · 操作已过期"
                                    : " · 未能发送" + ListenMode.name(selected));
                      }
                    }
                  }
                } else if (choice.pending()) {
                  int target = choice.pop(SystemClock.elapsedRealtime());
                  if (target != 0) modes.set(target);
                  else modeNote = "上次操作已过期，请重新选择模式";
                }
                redraw();
                scanPolicy();
              }

              public void packet(byte[] frame) {
                if (routes != null && routes.connected() && !releasing) onPacket(frame);
              }
            });
    modes.start();
  }

  // Close application-owned ACL users before the system disconnects the audio profiles.
  private void stopHeadset() {
    main.removeCallbacks(startPort);
    main.removeCallbacks(retryChannel);
    main.removeCallbacks(keyTimeout);
    if (modes != null) modes.close();
    modes = null;
    modeAvailable = false;
    confirmedMode = 0;
    wearEvents.reset();
    directWear = -1;
    choice.clear();
    repairs = 0;
    modeNote = "连接耳机后可检测听音模式";
    if (power != null) power.detach();
  }

  private void startHeadset() {
    if (routes == null || !connected || releasing) return;
    if (!routes.paired()) return;
    if (power != null) power.attach(routes.pod);
    main.removeCallbacks(startPort);
    main.postDelayed(startPort, 350);
  }

  private boolean receiverOn;
  private BluetoothAdapter adapter;
  static Runnable uiChanged;
  static boolean homeVisible, powerVisible;

  static void redraw() {
    if (uiChanged != null) uiChanged.run();
  }

  private void syncAccess() {
    if (players != null) {
      players.enabled(Store.playerAccess(this));
      scanPolicy();
      syncPeer();
    }
  }

  private void releaseLock() {
    try {
      if (switchingLock != null && switchingLock.isHeld()) switchingLock.release();
    } catch (RuntimeException ignored) {
    }
  }

  private final BroadcastReceiver updates =
      new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
          if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(i.getAction())) {
            int state = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1);
            if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_ON) {
              configure();
              if (state == BluetoothAdapter.STATE_ON) {
                if (prefs.getBoolean("switch", false)) return;
                checkRecoveredPlayback = routes == null || !routes.available();
                if (!checkRecoveredPlayback) checkPlayback();
                queuePresence();
              }
            }
          } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(i.getAction())) {
            BluetoothDevice d =
                i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
            if (d != null && routes != null && routes.pod.equals(d)) {
              queuePresence();
              redraw();
            }
            if (d != null
                && flow != null
                && flow.peer instanceof Peer peer
                && peer.other.equals(d.getAddress())) peer.appeared();
          } else if (BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED.equals(i.getAction())
              || BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(i.getAction())
              || BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED.equals(i.getAction())
              || BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED.equals(i.getAction())) {
            BluetoothDevice d =
                i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
            if (routes != null && routes.pod.equals(d)) {
              if (flow != null) flow.routeEvent();
              syncPeer();
              redraw();
            }
          } else if (BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT.equals(i.getAction())) {
            BluetoothDevice d =
                i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
            if (routes != null
                && routes.pod.equals(d)
                && "+IPHONEACCEV"
                    .equals(
                        i.getStringExtra(
                            BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_CMD))) {
              Bundle extras = i.getExtras();
              if (extras != null)
                systemLevel(
                    appleHandsfreeLevel(
                        extras.get(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_ARGS)));
            }
          } else if ("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
              .equals(i.getAction())) {
            BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (routes != null && routes.pod.equals(d))
              systemLevel(i.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1));
          } else if (routes != null
              && BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(i.getAction())) {
            BluetoothDevice d =
                i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
            if (d == null || !routes.pod.equals(d)) return;
            updateConnection(routes.connected());
          }
        }
      };

  @Override
  public void onCreate() {
    super.onCreate();
    prefs = Store.of(this);
    prefs.registerOnSharedPreferenceChangeListener(noticeChanges);
    PlayerAccess.changed = this::syncAccess;
    visibilityChanged = this::onVisibility;
    present = this::companionAppeared;
    updateChannels();
  }

  private String channelLocales;

  private void updateChannels() {
    channelLocales = getResources().getConfiguration().getLocales().toLanguageTags();
    NotificationManager nm = getSystemService(NotificationManager.class);
    nm.createNotificationChannel(
        new NotificationChannel(
            CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW));
    // Retire the old failure notification. Only the foreground listener remains.
    nm.cancel(12);
    if (nm.getNotificationChannel("pods_switch") != null)
      nm.deleteNotificationChannel("pods_switch");
    if (prefs.contains("helpAt")) prefs.edit().remove("helpAt").apply();
  }

  @Override
  public void onConfigurationChanged(android.content.res.Configuration config) {
    super.onConfigurationChanged(config);
    if (Appearance.auto(prefs) && Appearance.follows(prefs)) LocaleRefresh.sync(this);
    if (config.getLocales().toLanguageTags().equals(channelLocales)) return;
    updateChannels();
    LocaleRefresh.sync(this);
    if (active) {
      NotificationManager manager = getSystemService(NotificationManager.class);
      manager.notify(ID, notice(connected ? "耳机已连接本机" : "等待耳机连接"));
    }
  }

  static void markStopped(Context context) {
    Store.of(context)
        .edit()
        .putBoolean("listeningWanted", false)
        .putBoolean("explicitStop", true)
        .apply();
    Presence.configure(context);
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int id) {
    String action = intent == null ? null : intent.getAction();
    if ("STOP".equals(action)) {
      markStopped(this);
      stopSelf();
      return START_NOT_STICKY;
    }
    if (((intent == null || "RESTORE".equals(action)) && !Restore.wanted(prefs))
        || !Store.bluetoothAllowed(this)) {
      stopSelf();
      return START_NOT_STICKY;
    }
    boolean wasActive = active;
    if (!wasActive)
      prefs.edit().remove("routeHelp").remove("transferNote").remove("transferTime").apply();
    Notification notification = notice(wasActive && connected ? "耳机已连接本机" : "耳机监听中");
    int serviceType = android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
    boolean hasLocation =
        checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == 0;
    if (hasLocation
        && (locationForeground || intent != null && intent.getBooleanExtra("fullScan", false))) {
      try {
        startForeground(
            ID,
            notification,
            serviceType | android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        locationForeground = true;
      } catch (SecurityException ex) {
        locationForeground = false;
        startForeground(ID, notification, serviceType);
      }
    } else {
      locationForeground = false;
      startForeground(ID, notification, serviceType);
    }
    if (prefs.getString("pod", "").isEmpty()) {
      stopSelf();
      return START_NOT_STICKY;
    }
    active = true;
    prefs.edit().putBoolean("listeningWanted", true).putBoolean("explicitStop", false).apply();
    if (intent == null || "RESTORE".equals(action))
      prefs
          .edit()
          .putString("restoreNote", "已自动恢复 · " + Store.time(System.currentTimeMillis()))
          .apply();
    if (!receiverOn) {
      IntentFilter f = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
      f.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
      f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
      f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
      f.addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED);
      f.addAction(BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED);
      f.addAction(BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED);
      f.addAction("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED");
      registerReceiver(updates, f, Context.RECEIVER_EXPORTED);
      IntentFilter vendor = new IntentFilter(BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT);
      vendor.addCategory(
          BluetoothHeadset.VENDOR_SPECIFIC_HEADSET_EVENT_COMPANY_ID_CATEGORY + ".76");
      registerReceiver(updates, vendor, Context.RECEIVER_EXPORTED);
      receiverOn = true;
    }
    if (!wasActive || action == null || "RELOAD".equals(action)) {
      Presence.configure(this);
      configure();
      if (!wasActive
          && !prefs.getBoolean("switch", false)
          && (action == null || "RESTORE".equals(action) || "RELOAD".equals(action))) {
        checkRecoveredPlayback = routes == null || !routes.available();
        if (!checkRecoveredPlayback) checkPlayback();
      }
    }
    if ("RESTORE".equals(action)) companionAppeared(intent.getIntExtra("appearance", -1));
    if ("OPEN".equals(action)) {
      onVisibility();
      opening = true;
      opened(0);
    }
    if ("DIRECT_BATTERY".equals(action) && connected && !releasing && power != null) {
      power.directRequest();
      if (modes != null && modes.usable) modes.refreshBattery();
      else if (modes == null || modes.failed) modeAction("PROBE", 0);
    }
    if ("BATTERY".equals(action) && power != null) {
      power.request(true);
      if (modes != null && modes.usable) modes.refreshBattery();
      else if (connected && (modes == null || modes.failed)) modeAction("PROBE", 0);
    }
    if ("CHECK".equals(action) && flow != null && flow.peer instanceof Peer peer) peer.check();
    if ("GIVE".equals(action) && acceptManual()) give();
    if ("TAKE".equals(action) && acceptManual()) manual(16);
    else if ("PROBE".equals(action) || "KEYS".equals(action) || "MODE".equals(action))
      modeAction(action, intent.getIntExtra("mode", 0));
    redraw();
    return prefs.getBoolean("restore", true) ? START_STICKY : START_NOT_STICKY;
  }

  private void configure() {
    teardown();
    if (!Store.bluetoothAllowed(this)) {
      stopSelf();
      return;
    }
    BluetoothManager bm = getSystemService(BluetoothManager.class);
    adapter = bm == null ? null : bm.getAdapter();
    if (adapter == null || !adapter.isEnabled()) {
      prefs.edit().putString("scanNote", "蓝牙未开启").apply();
      updateConnection(false);
      return;
    }
    String pod = prefs.getString("pod", "");
    if (!BluetoothAdapter.checkBluetoothAddress(pod)) {
      stopSelf();
      return;
    }
    players =
        new Players(
            this,
            main,
            isPlaying -> {
              if (playback != null && isPlaying.getAsBoolean()) playback.start();
            });
    playback =
        new PlaybackGate(
            main::postDelayed,
            players::playingNow,
            () -> {
              if (flow == null || routes == null || routes.connected() || releasing) return;
              if (!routes.available()) {
                checkRecoveredPlayback = true;
                main.removeCallbacks(reconsider);
                main.postDelayed(reconsider, 1000);
              } else checkPlayback();
            });
    routes = new Routes(this, adapter, pod, this::updateConnection);
    radio = routes::snapshot;
    routes.contextChanged =
        () -> {
          if (flow != null) flow.conditionsChanged();
          syncPeer();
          redraw();
        };
    routes.beforeRelease =
        () -> {
          releasing = true;
          if (radar != null) radar.pauseForTransfer();
          stopHeadset();
          scanPolicy();
        };
    flow =
        new Handoff(
            main::postDelayed,
            SystemClock::elapsedRealtime,
            routes,
            players,
            this::transferNote,
            () -> prefs.getBoolean("switch", false));
    flow.background = this::backgroundEnabled;
    flow.stateChanged = this::syncPeer;
    flow.protectPlayback = () -> prefs.getBoolean("protectPlayback", false);
    flow.inForeground =
        () -> homeVisible && uiChanged != null && prefs.getBoolean("autoOpen", true);
    flow.allowIdle = () -> prefs.getBoolean("idleOpen", true);
    flow.mediaActive = () -> players == null || players.playingNow();
    players.pauseEvent = flow::pauseEvent;
    players.activityChanged =
        () -> {
          if (playback != null) playback.changed();
          if (flow != null) flow.pauseEvent();
          if (flow != null) {
            if (players == null || !players.playingNow()) flow.playbackStopped();
            flow.conditionsChanged();
          }
          scanPolicy();
          syncPeer();
        };
    String other = prefs.getString("peer", "");
    if (prefs.getBoolean("switch", false) && BluetoothAdapter.checkBluetoothAddress(other))
      flow.peer =
          new Peer(
              adapter,
              other,
              pod,
              main,
              flow::release,
              flow::receiveOffer,
              this::incomingWake,
              success -> {
                flow.settled(success);
                syncPeer();
              },
              this::localState,
              msg -> {
                peerNote = msg;
                redraw();
              });
    if (flow.peer instanceof Peer peer) {
      peer.onState =
          flags -> {
            peerFlags = flags;
            flow.remoteState(flags);
            redraw();
          };
      peer.onUnknown =
          () -> {
            flow.uncertain();
            syncPeer();
          };
      peer.start();
    }
    radar =
        new Radar(
            this,
            main,
            adapter,
            delta -> {
              if (directWear < 0) worn(delta);
            },
            this::resetBroadcastWear);
    power =
        new PowerReader(
            this,
            main,
            radar,
            () -> {
              if (modes != null && modes.usable && !releasing) modes.refreshBattery();
            });
    syncAccess();
    routes.start();
    if (!routes.available()) updateConnection(false);
  }

  private void worn(int delta) {
    if (!prefs.getBoolean("wear", true)
        || !routes.connected()
        || routes.blockedByCall()
        || routes.competingOutput()
        || flow.busy) {
      players.forgetPause();
      return;
    }
    if (delta < 0 && routes.streaming() && players.pauseWear()) {
      if (!prefs.getBoolean("resume", true)) {
        players.forgetPause();
        return;
      }
      wearResumeUntil = SystemClock.elapsedRealtime() + 120_000;
      main.removeCallbacks(endWearWindow);
      main.postDelayed(endWearWindow, 120_000);
    }
    if (delta > 0
        && prefs.getBoolean("resume", true)
        && wearResumeUntil > 0
        && SystemClock.elapsedRealtime() <= wearResumeUntil) {
      players.resumeWear();
      wearResumeUntil = 0;
      main.removeCallbacks(endWearWindow);
    }
  }

  private void updateConnection(boolean isConnected) {
    if (connected != isConnected && players != null) {
      players.forgetPause();
      if (flow != null && flow.peer instanceof Peer peer) peer.appeared();
    }
    boolean changed = isConnected != connected;
    boolean newly = isConnected && !connected;
    if (newly) {
      connectedSince = System.currentTimeMillis();
      if (flow != null) {
        flow.arrived();
        flow.playbackStopped();
      }
      if (flow == null || !flow.busy)
        prefs.edit().remove("transferNote").remove("transferTime").remove("routeHelp").apply();
      prefs.edit().putBoolean("lastOwner", true).apply();
      presencePending = false;
      main.removeCallbacks(onAppearance);
    } else if (changed) {
      if (releasing) prefs.edit().putBoolean("lastOwner", false).apply();
      wearResumeUntil = 0;
      main.removeCallbacks(endWearWindow);
      if (radar != null) radar.pauseForTransfer();
    }
    if (!isConnected) {
      connectedSince = 0;
      releasing = false;
      stopHeadset();
    }
    connected = isConnected;
    if (checkRecoveredPlayback
        && flow != null
        && routes != null
        && routes.available()
        && players != null) {
      checkRecoveredPlayback = false;
      if (!isConnected) checkPlayback();
    }
    scanPolicy();
    if (newly) startHeadset();
    if (flow != null) flow.routeEvent();
    syncPeer();
    if (presencePending && !main.hasCallbacks(onAppearance)) attemptPresence();
    redraw();
    refreshNotice();
  }

  private Notification notice(String line) {
    PendingIntent home =
        PendingIntent.getActivity(
            this, 1, new Intent(this, Home.class), PendingIntent.FLAG_IMMUTABLE);
    PendingIntent stop =
        PendingIntent.getService(
            this,
            2,
            new Intent(this, Monitor.class).setAction("STOP"),
            PendingIntent.FLAG_IMMUTABLE);
    boolean handOver =
        connected && prefs.getBoolean("switch", false) && !prefs.getString("peer", "").isEmpty();
    PendingIntent take =
        PendingIntent.getForegroundService(
            this,
            4,
            new Intent(this, Monitor.class).setAction(handOver ? "GIVE" : "TAKE"),
            PendingIntent.FLAG_IMMUTABLE);
    long now = System.currentTimeMillis();
    StatusBattery charge =
        connected
                && !releasing
                && routes != null
                && routes.address().equals(prefs.getString("pod", ""))
            ? StatusBattery.read(this, prefs, connectedSince, now)
            : StatusBattery.EMPTY;
    main.removeCallbacks(expireNotice);
    if (charge.nextChange() != Long.MAX_VALUE)
      main.postDelayed(expireNotice, Math.max(1, charge.nextChange() - now));
    String label = UiText.local(this, line);
    String text = charge.text().isEmpty() ? label : charge.text();
    displayedNotice = text + "|" + charge.number() + "|" + handOver + "|" + connected;
    return new Notification.Builder(this, CHANNEL)
        .setSmallIcon(charge.icon(this))
        .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        .setShowWhen(false)
        .setContentTitle(getString(R.string.brand))
        .setContentText(text)
        .setStyle(
            new Notification.BigTextStyle()
                .bigText(charge.text().isEmpty() ? label : text + "\n" + label))
        .setContentIntent(home)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .addAction(
            new Notification.Action.Builder(
                    null, handOver ? getString(R.string.give) : getString(R.string.take), take)
                .build())
        .addAction(
            new Notification.Action.Builder(null, getString(R.string.stop_short), stop).build())
        .build();
  }

  private void transferNote(String line, boolean settings) {
    transferring = flow != null && flow.needsCpu();
    if (flow != null && !flow.needsCpu() && routes != null && routes.available()) {
      boolean wasReleasing = releasing;
      boolean actual = routes.connected();
      if (actual != connected) updateConnection(actual);
      releasing = false;
      if (wasReleasing && actual) startHeadset();
    }
    prefs
        .edit()
        .putString("transferNote", line)
        .putBoolean("routeHelp", settings)
        .putLong("transferTime", System.currentTimeMillis())
        .apply();
    if (flow != null && flow.needsCpu()) awake();
    else releaseLock();
    redraw();
    syncPeer();
  }

  private void teardown() {
    main.removeCallbacks(reconsider);
    main.removeCallbacks(onAppearance);
    presencePending = false;
    checkRecoveredPlayback = false;
    releasing = false;
    stopHeadset();
    if (power != null) power.close();
    power = null;
    connectedSince = 0;
    main.removeCallbacks(refreshWidgets);
    nextWidgetExpiry = Long.MAX_VALUE;
    main.removeCallbacks(expireNotice);
    connected = false;
    main.removeCallbacks(endWearWindow);
    wearResumeUntil = 0;
    releaseLock();
    main.removeCallbacks(keyTimeout);

    directWear = -1;
    radio = null;
    peerFlags = -1;
    localStream = -1;
    transferring = onCall = false;
    peerNote = "对端未启用";
    confirmedMode = 0;
    keyNote = "";
    if (radar != null) {
      radar.close();
      SharedPreferences.Editor e = prefs.edit();
      for (String k : Store.PARTS) e.putBoolean(k + "Live", false);
      e.apply();
      BatteryWidget.refresh(this);
    }
    if (playback != null) playback.close();
    playback = null;
    if (flow != null) flow.close();
    if (players != null) players.close();
    if (routes != null) routes.close();
    radar = null;
    flow = null;
    players = null;
    routes = null;
  }

  @Override
  public void onDestroy() {
    present = null;
    visibilityChanged = null;
    PlayerAccess.changed = null;
    active = false;
    prefs.unregisterOnSharedPreferenceChangeListener(noticeChanges);
    connected = false;
    teardown();
    main.removeCallbacksAndMessages(null);
    try {
      if (switchingLock != null && switchingLock.isHeld()) switchingLock.release();
    } catch (RuntimeException ignored) {
    }
    if (receiverOn) unregisterReceiver(updates);
    stopForeground(STOP_FOREGROUND_REMOVE);
    BatteryWidget.refresh(this);
    redraw();
    super.onDestroy();
  }

  @Override
  public IBinder onBind(Intent i) {
    return null;
  }
}
