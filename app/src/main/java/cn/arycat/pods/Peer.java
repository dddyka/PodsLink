// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import static cn.arycat.pods.PeerWire.*;

import android.bluetooth.*;
import android.os.Handler;
import android.os.SystemClock;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/**
 * Only this class owns the phone-to-phone radio link. All transactions live on the main looper.
 * Blocking Bluetooth I/O never runs on the looper or the headset control executor.
 */
final class Peer implements Handoff.Link {
  interface Offer {
    boolean receive(String address);
  }

  interface Receiver {
    void release(String address, boolean onlyIdle, BooleanSupplier live, Consumer<Integer> reply);
  }

  private static final UUID SERVICE = UUID.fromString("a848672a-5104-4b83-a8a6-9a9d3c84af0e");
  final BluetoothAdapter adapter;
  final String other, pod;
  final Handler main;
  final Receiver receiver;
  final Offer offer;
  final Supplier<Runnable> wake;
  final Consumer<Boolean> settled;
  final Consumer<String> report;
  final IntSupplier local;
  private final ExecutorService io = Executors.newCachedThreadPool();
  private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor();
  private final Set<Closeable> owned = ConcurrentHashMap.newKeySet();
  private final List<Channel> links = new ArrayList<>();
  private volatile boolean closed;
  private boolean dialing, listening;
  private static final long IDLE_MS = 75_000;
  private final Runnable idle = this::park;
  private int responding;
  private long lastUse;
  private boolean inspecting;
  private int remoteFlags = -1;
  private int lastLocal = -1;
  private long nextWarm;
  IntConsumer onState = bits -> {};
  Runnable onUnknown = () -> {};
  private static final long WARM_REST_MS = 90_000;
  private boolean warmDial;
  private final Runnable sendState = this::publish;
  private final Runnable prepare = this::prepareLink;

  // Coalesce profile/session callbacks. Never use an idle timer to initiate a connection.
  void changed() {
    if (!closed && !main.hasCallbacks(sendState)) main.postDelayed(sendState, 100);
  }

  private void publish() {
    if (closed) return;
    int flags = local.getAsInt();
    boolean start = listening(flags) && (flags & KEEP_READY) != 0;
    boolean was = listening(lastLocal) && (lastLocal & KEEP_READY) != 0;
    lastLocal = flags;
    if (online()) {
      boolean reserved =
          awaiting != null
              || issuing != null
              || responding > 0
              || pending != null && pending.type != CHECK;
      for (Channel c : links) {
        // A temporary BUSY is only needed for a socket that actually saw it.
        // Do not generate traffic solely because tickets were issued.
        if (reserved && c.sentFlags >= 0 && (c.sentFlags & BUSY_FLAG) != 0)
          c.publish(flags | BUSY_FLAG);
        else c.publish(flags);
      }
    } else if (start && !was && !main.hasCallbacks(prepare)) {
      main.postDelayed(prepare, 220);
    }
    if (!start) main.removeCallbacks(prepare);
  }

  private void prepareLink() {
    if (closed
        || online()
        || pending != null
        || dialing
        || adapter == null
        || SystemClock.elapsedRealtime() < nextWarm) return;
    int flags = local.getAsInt();
    if (!listening(flags) || (flags & (KEEP_READY | CALL | BUSY_FLAG)) != KEEP_READY) return;
    // One attempt per real playback edge. No idle polling, heartbeats, or release requests.
    nextWarm = SystemClock.elapsedRealtime() + WARM_REST_MS;
    dialOnce(true);
  }

  private void remember(int flags) {
    if (remoteFlags == flags) return;
    remoteFlags = flags;
    onState.accept(flags);
  }

  private void expireTicket() {
    awaiting = null;
    onUnknown.run();
    changed();
  }

  private long serial = 1;
  private Pending pending;
  private Ticket awaiting, issuing;

  private record Ticket(Channel session, long id) {}

  private final class Pending {
    final int type;
    final long id = serial++;
    final Consumer<Integer> result;
    BooleanSupplier valid = () -> true;
    boolean sent, checking, contacted;
    int tries;
    Channel session;

    Pending(int op, Consumer<Integer> cb) {
      type = op;
      result = cb;
    }
  }

  private final class Channel {
    final BluetoothSocket socket;
    final PeerWire wire;
    final long rank;
    long seen = SystemClock.elapsedRealtime();
    int writes;
    long lastRequest, lastState;
    int sentFlags = -1, receivedFlags = -1;

    void publish(int flags) {
      if (flags != sentFlags && !dead) {
        sentFlags = flags;
        send(STATE, serial++, flags);
      }
    }

    volatile boolean dead, disconnected;

    Channel(BluetoothSocket s, boolean dialed) throws IOException {
      socket = s;
      wire = new PeerWire(s.getInputStream(), s.getOutputStream());
      rank = wire.hello(dialed, ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE));
    }

    void send(int op, long id, int value) {
      if (dead || closed) return;
      writes++;
      touch();
      Message msg = new Message(op, id, pod, value);
      // Only writes are serialized. Reading must continue during playback, release and
      // confirmation.
      try {
        writer.execute(
            () -> {
              try {
                ScheduledFuture<?> expiry = limit(socket, 4000);
                try {
                  wire.send(msg);
                } finally {
                  expiry.cancel(false);
                }
              } catch (Exception ex) {
                drop(socket);
              } finally {
                main.post(
                    () -> {
                      writes--;
                      prune();
                    });
              }
            });
      } catch (RejectedExecutionException e) {
        drop(socket);
      }
    }
  }

  private final ExecutorService writer = Executors.newSingleThreadExecutor();

  Peer(
      BluetoothAdapter adapter,
      String other,
      String pod,
      Handler main,
      Receiver receiver,
      Offer offer,
      Supplier<Runnable> wake,
      Consumer<Boolean> settled,
      IntSupplier local,
      Consumer<String> report) {
    this.adapter = adapter;
    this.other = other;
    this.pod = pod;
    this.main = main;
    this.receiver = receiver;
    this.offer = offer;
    this.wake = wake;
    this.settled = settled;
    this.report = report;
    this.local = local;
  }

  public boolean online() {
    return !links.isEmpty();
  }

  void start() {
    if (closed || listening) return;
    listening = true;
    io.execute(this::listen);
    status("双机待机 · 播放或自检时连接");
  }

  private void touch() {
    lastUse = SystemClock.elapsedRealtime();
    if (!closed && !main.hasCallbacks(idle)) main.postDelayed(idle, IDLE_MS);
  }

  private void park() {
    if (closed || links.isEmpty()) return;
    long left = IDLE_MS - (SystemClock.elapsedRealtime() - lastUse);
    if (left > 0) {
      main.postDelayed(idle, left);
      return;
    }
    if (warm(local.getAsInt(), remoteFlags)) return;
    if (pending != null
        || issuing != null
        || awaiting != null
        || responding > 0
        || links.stream().anyMatch(c -> c.writes != 0)) {
      touch();
      return;
    }
    for (Channel c : links) {
      c.dead = true;
      io.execute(() -> drop(c.socket));
    }
    links.clear();
    remember(-1);
    status("双机待机 · 播放或自检时连接");
  }

  private void status(String s) {
    if (!closed) report.accept(s);
  }

  private <T extends Closeable> T own(T s) throws IOException {
    owned.add(s);
    if (closed) {
      drop(s);
      throw new IOException();
    }
    return s;
  }

  private void drop(Closeable s) {
    if (s == null || !owned.remove(s)) return;
    try {
      s.close();
    } catch (Exception ignored) {
    }
  }

  private ScheduledFuture<?> limit(Closeable s, int ms) {
    return clock.schedule(() -> drop(s), ms, TimeUnit.MILLISECONDS);
  }

  private void listen() {
    int delay = 2;
    while (!closed) {
      BluetoothServerSocket server = null;
      try {
        server = own(adapter.listenUsingRfcommWithServiceRecord("PodsLink 6", SERVICE));
        while (!closed) {
          BluetoothSocket s = own(server.accept());
          if (!trusted(s.getRemoteDevice()) || owned.size() > 5) {
            drop(s);
            continue;
          }
          delay = 2;
          io.execute(() -> runSocket(s, false));
        }
      } catch (Exception e) {
        if (delay > 120) {
          main.post(
              () -> {
                listening = false;
                status("双机监听暂不可用，设备出现或返回应用时重试");
              });
          return;
        }
        if (!closed)
          try {
            Thread.sleep(1000L * delay);
            delay *= 3;
          } catch (InterruptedException stop) {
            return;
          }
      } finally {
        drop(server);
      }
    }
  }

  private boolean trusted(BluetoothDevice d) {
    try {
      return d != null
          && other.equals(d.getAddress())
          && d.getBondState() == BluetoothDevice.BOND_BONDED;
    } catch (RuntimeException e) {
      return false;
    }
  }

  private final Runnable dial = this::connect;

  private void connect() {
    if (closed
        || dialing
        || !links.isEmpty()
        || pending == null
        || pending.sent
        || pending.tries >= 2) return;
    if (!pending.valid.getAsBoolean()) {
      complete(BUSY);
      return;
    }
    pending.tries++;
    dialOnce(false);
  }

  private void dialOnce(boolean warm) {
    warmDial = warm;
    dialing = true;
    main.removeCallbacks(dial);
    io.execute(
        () -> {
          BluetoothSocket s;
          try {
            BluetoothDevice d = adapter.getRemoteDevice(other);
            if (!trusted(d)) throw new IOException();
            s = own(d.createRfcommSocketToServiceRecord(SERVICE));
          } catch (Exception e) {
            main.post(this::dialFailed);
            return;
          }
          runSocket(s, true);
        });
  }

  void runSocket(BluetoothSocket s, boolean outbound) {
    Channel ch = null;
    try {
      ScheduledFuture<?> deadline = limit(s, 6500);
      try {
        if (outbound) s.connect();
        if (!trusted(s.getRemoteDevice())) throw new IOException();
        ch = new Channel(s, outbound);
      } finally {
        deadline.cancel(false);
      }
      Channel live = ch;
      main.post(() -> joined(live, outbound));
      while (!closed) {
        Message msg = live.wire.read();
        main.post(() -> receive(live, msg));
      }
    } catch (Exception ignored) {
    } finally {
      if (ch != null) ch.disconnected = true;
      drop(s);
      Channel ended = ch;
      if (ended != null) main.post(() -> lost(ended));
      else if (outbound) main.post(this::dialFailed);
    }
  }

  private void dialFailed() {
    dialing = false;
    if (closed || !links.isEmpty()) return;
    if (warmDial && pending == null) {
      status("双机待机 · 播放或自检时连接");
      return;
    }
    status("未连到对端 · 确认两机均已更新并开启监听");
    retry();
  }

  private void retry() {
    if (closed || dialing || !links.isEmpty()) return;
    main.removeCallbacks(dial);
    if (pending == null || pending.sent) return;
    if (pending.tries < 2) main.postDelayed(dial, 700);
    else complete(pending.contacted ? UNAVAILABLE : NO_CONTACT);
  }

  void appeared() {
    if (closed) return;
    if (!listening && adapter != null) start();
    if (pending != null) pump();
  }

  private void joined(Channel c, boolean outbound) {
    if (closed) return;
    if (outbound) dialing = false;
    touch();
    main.removeCallbacks(dial);
    links.add(c);
    links.sort((a, b) -> Long.compare(b.rank, a.rank));
    status("对端就绪 · 蓝牙双向连接");
    if (links.get(0) == c) remember(-1);
    c.publish(local.getAsInt());
    pump();
    main.postDelayed(this::prune, 1800);
  }

  private void prune() {
    if (closed || links.size() < 2 || pending != null || issuing != null || awaiting != null)
      return;
    long t = SystemClock.elapsedRealtime();
    for (int i = links.size() - 1; i >= 1; i--) {
      Channel c = links.get(i);
      if (c.writes == 0 && t - c.seen >= 1500 && t - links.get(0).seen >= 1500) {
        links.remove(i);
        c.dead = true;
        io.execute(() -> drop(c.socket));
      } else {
        main.postDelayed(this::prune, 1800);
        return;
      }
    }
  }

  private void lost(Channel c) {
    if (closed || c.dead) return;
    c.dead = true;
    links.remove(c);
    remember(links.isEmpty() ? -1 : links.get(0).receivedFlags);
    if (awaiting != null && awaiting.session == c) {
      expireTicket();
      status("回执链路断开 · 未确认接入，不主动抢回");
    }
    if (issuing != null && issuing.session == c) issuing = null;
    if (pending != null && pending.session == c) {
      if (pending.sent) complete(UNAVAILABLE);
      else {
        pending.session = null;
        pending.checking = false;
      }
    }
    if (links.isEmpty()) {
      status(pending == null ? "双机待机 · 播放或自检时连接" : "正在重新联系对端");
      retry();
    } else pump();
  }

  public void inspect(Consumer<Integer> result) {
    if (closed || pending != null) {
      result.accept(BUSY);
      return;
    }
    inspecting = true;
    request(
        pod,
        CHECK,
        code -> {
          inspecting = false;
          result.accept(code == READY ? inspection(remoteFlags) : code);
        });
  }

  void check() {
    if (closed) return;
    if (pending != null) {
      if (pending.type != CHECK) status("正在交接，请稍后再检查双机连接");
      return;
    }
    status("正在核对两机耳机选择与权限…");
    request(
        pod,
        CHECK,
        code -> {
          if (code == WRONG_DEVICE) status("两机选择的耳机不同");
          else if (code != READY) status("对端未应答 · 检查版本、配对和监听");
        });
  }

  public void request(String mac, Consumer<Integer> cb) {
    request(mac, TAKE, cb);
  }

  public void requestIdleWhile(String mac, BooleanSupplier valid, Consumer<Integer> cb) {
    if (!online() || inspection(remoteFlags) != IDLE_OWNER) {
      cb.accept(OCCUPIED);
      return;
    }
    request(mac, IDLE, valid, cb);
  }

  public void offer(String mac, Consumer<Integer> cb) {
    request(mac, OFFER, cb);
  }

  public void requestWhile(String mac, BooleanSupplier valid, Consumer<Integer> cb) {
    request(mac, TAKE, valid, cb);
  }

  private void request(String mac, int op, Consumer<Integer> cb) {
    request(mac, op, () -> true, cb);
  }

  private void request(String mac, int op, BooleanSupplier valid, Consumer<Integer> cb) {
    if (!pod.equals(mac)) {
      cb.accept(WRONG_DEVICE);
      return;
    }
    if (pending != null && pending.type == CHECK && op != CHECK) complete(BUSY);
    if (closed || pending != null) {
      cb.accept(BUSY);
      return;
    }
    Pending p = pending = new Pending(op, cb);
    p.valid = valid;
    main.postDelayed(
        () -> {
          if (!closed && pending == p && !p.sent) complete(p.contacted ? UNAVAILABLE : NO_CONTACT);
        },
        op == TAKE ? 7200 : inspecting ? 4500 : 8500);
    pump();
  }

  private void pump() {
    Pending p = pending;
    if (closed || p == null || p.sent || p.checking) return;
    if (!p.valid.getAsBoolean()) {
      complete(BUSY);
      return;
    }
    if (links.isEmpty()) {
      connect();
      return;
    }
    Channel c = p.session = links.get(0);
    p.contacted = true;
    // A cold or long-idle connection needs a fresh identity and route check.
    // A state push is never treated as an answer to a pending request.
    if (p.type == CHECK
        || c.receivedFlags < 0
        || (p.type == TAKE && (c.receivedFlags & (CALL | BUSY_FLAG)) != 0)
        || SystemClock.elapsedRealtime() - c.seen >= 60000) {
      p.checking = true;
      c.send(CHECK, p.id, 0);
      main.postDelayed(
          () -> {
            if (!closed && p == pending && p.checking && p.session == c) {
              lost(c);
              io.execute(() -> drop(c.socket));
            }
          },
          2600);
    } else transmit(p);
  }

  private void transmit(Pending p) {
    if (!p.valid.getAsBoolean()) {
      complete(BUSY);
      return;
    }
    if (p.type == IDLE && inspection(p.session.receivedFlags) != IDLE_OWNER) {
      complete(OCCUPIED);
      return;
    }
    p.sent = true;
    p.session.send(p.type, p.id, 0);
    main.postDelayed(
        () -> {
          if (!closed && p == pending) {
            complete(UNAVAILABLE);
            status("对端未完成交接 · 已停止重复请求");
          }
        },
        11000);
  }

  private void complete(int code) {
    Pending p = pending;
    pending = null;
    main.removeCallbacks(dial);
    p.result.accept(code);
    changed();
    if (!closed && links.size() > 1) main.postDelayed(this::prune, 1800);
  }

  private void receive(Channel c, Message m) {
    if (closed || c.dead) return;
    touch();
    c.seen = SystemClock.elapsedRealtime();
    boolean same = pod.equals(m.address());
    if (m.type() == STATE) {
      if (!same) {
        c.receivedFlags = -1;
        if (!links.isEmpty() && links.get(0) == c) {
          remember(-1);
          status("两机选择的耳机不同");
        }
        return;
      }
      if (m.id() <= c.lastState) return;
      c.lastState = m.id();
      c.receivedFlags = m.value();
      if (!links.isEmpty() && links.get(0) == c) remember(m.value());
      return;
    }
    if (m.type() == CHECK) {
      // Read-only inspections on both phones can coexist. A transient BUSY
      // returned by STATUS must be cleared even when the physical route is unchanged.
      boolean transaction =
          pending != null && pending.type != CHECK
              || awaiting != null
              || issuing != null
              || responding > 0;
      int snapshot = same ? local.getAsInt() | (transaction ? BUSY_FLAG : 0) : 0;
      if (same) c.sentFlags = snapshot;
      c.send(STATUS, m.id(), snapshot);
      return;
    }
    if (m.type() == STATUS || m.type() == REPLY) {
      Pending p = pending;
      if (p == null || p.id != m.id() || p.session != c) return;
      if (!same) {
        c.receivedFlags = -1;
        remember(-1);
        status("两机选择的耳机不同");
        complete(WRONG_DEVICE);
        return;
      }
      if (m.type() == STATUS && p.checking) {
        p.checking = false;
        c.receivedFlags = m.value();
        remember(m.value());
        // The label describes identity only. The UI reads live flags for route and permissions.
        status("对端在线 · 同一副耳机");
        if (p.type == CHECK) complete(READY);
        else if (p.type == TAKE && (m.value() & (CALL | BUSY_FLAG)) != 0) complete(DEFERRED);
        else transmit(p);
      } else if (m.type() == REPLY && p.sent) {
        if (m.value() == YIELDED) issuing = new Ticket(c, m.id());
        complete(m.value());
      }
      return;
    }
    if (m.type() == RECEIPT) {
      if (same && awaiting != null && awaiting.session == c && awaiting.id == m.id()) {
        awaiting = null;
        settled.accept(m.value() == 1);
        changed();
        main.postDelayed(this::prune, 1800);
      }
      return;
    }
    if (!same) {
      c.send(REPLY, m.id(), WRONG_DEVICE);
      return;
    }
    if (m.id() <= c.lastRequest) {
      c.send(REPLY, m.id(), BUSY);
      return;
    }
    c.lastRequest = m.id();
    if (awaiting != null || issuing != null || responding > 0) {
      c.send(REPLY, m.id(), BUSY);
      return;
    }
    responding++;
    Runnable release = wake.get();
    Consumer<Integer> respond =
        code -> {
          try {
            if (closed) return;
            if (c.dead) {
              if (code == YIELDED) onUnknown.run();
              return;
            }
            if (code == YIELDED) {
              Ticket ticket = awaiting = new Ticket(c, m.id());
              main.postDelayed(
                  () -> {
                    if (!closed && awaiting == ticket) {
                      expireTicket();
                      status("未收到接入确认 · 等待下次播放");
                      prune();
                    }
                  },
                  15000);
            }
            c.send(REPLY, m.id(), code);
          } finally {
            responding--;
            changed();
            release.run();
          }
        };
    if (m.type() == OFFER) respond.accept(offer.receive(pod) ? READY : BUSY);
    else
      receiver.release(pod, m.type() == IDLE, () -> !closed && !c.dead && !c.disconnected, respond);
  }

  public void finish(boolean ok) {
    Ticket t = issuing;
    issuing = null;
    changed();
    if (!closed && t != null) t.session.send(RECEIPT, t.id, ok ? 1 : 0);
    if (!closed && links.size() > 1) main.postDelayed(this::prune, 1800);
  }

  public void close() {
    closed = true;
    main.removeCallbacks(idle);
    main.removeCallbacks(dial);
    main.removeCallbacks(sendState);
    main.removeCallbacks(prepare);
    for (Closeable c : owned) drop(c);
    clock.shutdownNow();
    writer.shutdownNow();
    io.shutdownNow();
  }
}
