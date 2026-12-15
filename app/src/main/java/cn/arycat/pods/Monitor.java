// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.os.*;
import android.provider.Settings;

public final class Monitor extends Service {
  static final String CHANNEL = "pods_monitor", HELP = "pods_switch";
  static final int ID = 11;
  static volatile boolean active;
  static volatile boolean connected;
  private final Handler main = new Handler(Looper.getMainLooper());
  private SharedPreferences prefs;
  private Players players;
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

  private void onVisibility() {
    scanPolicy();
    if (uiChanged != null && power != null) power.foreground();
    if (uiChanged != null && flow != null && flow.peer instanceof Peer peer) peer.appeared();
  }

  static volatile boolean modeAvailable;
  static volatile int confirmedMode;
  static volatile String peerNote = "对端未启用";
  static volatile String keyNote = "";
  private boolean locationForeground;
  private int directWear = -1;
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
        uiChanged != null
            && (connected
                ? !modeAvailable || !Store.live(prefs, "box")
                : routes != null && Vault.saved(prefs, routes.address(), 4));
    radar.policy(!releasing && playback, !releasing && visibleScan);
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
      int prev = directWear;
      directWear = count;
      scanPolicy();
      if (prev >= 0 && count != prev) worn(Integer.compare(count, prev));
      else if (prev < 0) players.forgetPause();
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
          .putInt("systemLevel", value)
          .putLong("systemAt", System.currentTimeMillis())
          .apply();
  }

  static volatile String modeNote = "连接耳机后可检测听音模式";
  private PowerManager.WakeLock switchingLock;

  private Runnable incomingWake() {
    PowerManager.WakeLock w =
        getSystemService(PowerManager.class)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PodsLink:incoming");
    w.setReferenceCounted(false);
    w.acquire(13_000);
    return () -> {
      try {
        if (w.isHeld()) w.release();
      } catch (RuntimeException ignored) {
      }
    };
  }

  private void awake() {
    if (switchingLock == null) {
      switchingLock =
          getSystemService(PowerManager.class)
              .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PodsLink:handoff");
      switchingLock.setReferenceCounted(false);
    }
    switchingLock.acquire(22_000);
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
    directWear = -1;
    choice.clear();
    repairs = 0;
    modeNote = "连接耳机后可检测听音模式";
    if (power != null) power.detach();
  }

  private void startHeadset() {
    if (routes == null || !connected || releasing) return;
    if (power != null) power.attach(routes.pod);
    main.removeCallbacks(startPort);
    main.postDelayed(startPort, 350);
  }

  private boolean receiverOn;
  private BluetoothAdapter adapter;
  static Runnable uiChanged;

  static void redraw() {
    if (uiChanged != null) uiChanged.run();
  }

  private void syncAccess() {
    if (players != null) {
      players.enabled(Store.playerAccess(this));
      scanPolicy();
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
                checkRecoveredPlayback = routes == null || !routes.available();
                if (!checkRecoveredPlayback) checkPlayback();
                queuePresence();
              }
            }
          } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(i.getAction())) {
            BluetoothDevice d =
                i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
            if (d != null && routes != null && routes.pod.equals(d)) queuePresence();
            if (d != null
                && flow != null
                && flow.peer instanceof Peer peer
                && peer.other.equals(d.getAddress())) peer.appeared();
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
    nm.createNotificationChannel(
        new NotificationChannel(
            HELP, getString(R.string.help), NotificationManager.IMPORTANCE_DEFAULT));
  }

  @Override
  public void onConfigurationChanged(android.content.res.Configuration config) {
    super.onConfigurationChanged(config);
    if (config.getLocales().toLanguageTags().equals(channelLocales)) return;
    updateChannels();
    LocaleRefresh.sync(this);
    if (active) {
      NotificationManager manager = getSystemService(NotificationManager.class);
      manager.notify(ID, notice(connected ? "耳机已连接本机" : "等待耳机连接"));
      if (prefs.getLong("helpAt", 0) > 0) {
        for (var n : manager.getActiveNotifications())
          if (n.getId() == 12) showHelp(prefs.getString("transferNote", ""));
      }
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
      if (!wasActive && (action == null || "RESTORE".equals(action) || "RELOAD".equals(action))) {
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
    if ("BATTERY".equals(action) && power != null) {
      power.request(true);
      if (modes != null && modes.usable) modes.refreshBattery();
      else if (connected && (modes == null || modes.failed)) modeAction("PROBE", 0);
    }
    if ("CHECK".equals(action) && flow != null && flow.peer instanceof Peer peer) peer.check();
    if ("GIVE".equals(action)) give();
    if ("TAKE".equals(action)) manual(16);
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
              if (flow != null
                  && (flow.peer != null || backgroundEnabled())
                  && !routes.connected()
                  && isPlaying.getAsBoolean()) {
                if (!routes.available()) {
                  checkRecoveredPlayback = true;
                  main.removeCallbacks(reconsider);
                  main.postDelayed(reconsider, 1000);
                } else flow.take(players::playingNow);
              }
            });
    routes = new Routes(this, adapter, pod, this::updateConnection);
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
    players.pauseEvent = flow::pauseEvent;
    players.activityChanged = this::scanPolicy;
    String other = prefs.getString("peer", "");
    if (prefs.getBoolean("switch", false) && BluetoothAdapter.checkBluetoothAddress(other))
      flow.peer =
          new Peer(
              adapter,
              other,
              pod,
              main,
              (addr, idle, answer) -> {
                flow.release(addr, idle, answer);
              },
              flow::receiveOffer,
              this::incomingWake,
              flow::settled,
              () ->
                  (routes.canRequest(true) ? 1 : 0)
                      | (Store.playerAccess(this) ? 2 : 0)
                      | (routes.connected() ? 4 : 0)
                      | (flow.busy || !routes.available() || !routes.released() ? 8 : 0),
              msg -> {
                peerNote = msg;
                redraw();
              });
    if (flow.peer instanceof Peer peer) peer.start();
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
    if (delta > 0 && prefs.getBoolean("resume", true)) {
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
      if (flow != null) flow.arrived();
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
    if (presencePending && !main.hasCallbacks(onAppearance)) attemptPresence();
    if (!changed && routes != null && routes.available()) return;
    redraw();
    getSystemService(NotificationManager.class)
        .notify(ID, notice(connected ? "耳机已连接本机" : "等待耳机连接"));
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
    return new Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.pods_icon)
        .setContentTitle(getString(R.string.brand))
        .setContentText(UiText.local(this, line))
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
    if (flow != null && !flow.busy && routes != null && routes.available()) {
      boolean wasReleasing = releasing;
      boolean actual = routes.connected();
      if (actual != connected) updateConnection(actual);
      releasing = false;
      if (wasReleasing && actual) startHeadset();
    }
    prefs
        .edit()
        .putString("transferNote", line)
        .putLong("helpAt", settings ? SystemClock.elapsedRealtime() : 0)
        .apply();
    if (flow != null && flow.busy) awake();
    else releaseLock();
    redraw();
    if (!settings) {
      getSystemService(NotificationManager.class).cancel(12);
      return;
    }
    showHelp(line);
  }

  private void showHelp(String line) {
    PendingIntent open =
        PendingIntent.getActivity(
            this, 3, new Intent(Settings.ACTION_BLUETOOTH_SETTINGS), PendingIntent.FLAG_IMMUTABLE);
    getSystemService(NotificationManager.class)
        .notify(
            12,
            new Notification.Builder(this, HELP)
                .setSmallIcon(R.drawable.pods_icon)
                .setContentTitle(getString(R.string.help_title))
                .setContentText(UiText.local(this, line))
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .build());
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
    connected = false;
    main.removeCallbacks(endWearWindow);
    wearResumeUntil = 0;
    releaseLock();
    main.removeCallbacks(keyTimeout);

    directWear = -1;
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
    connected = false;
    teardown();
    main.removeCallbacksAndMessages(null);
    try {
      if (switchingLock != null && switchingLock.isHeld()) switchingLock.release();
    } catch (RuntimeException ignored) {
    }
    if (receiverOn) unregisterReceiver(updates);
    stopForeground(STOP_FOREGROUND_REMOVE);
    getSystemService(NotificationManager.class).cancel(12);
    BatteryWidget.refresh(this);
    redraw();
    super.onDestroy();
  }

  @Override
  public IBinder onBind(Intent i) {
    return null;
  }
}
