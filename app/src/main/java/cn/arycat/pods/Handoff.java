// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import java.util.function.*;

final class Handoff {
  interface Status {
    void show(String text, boolean settings);
  }

  interface Route {
    boolean available();

    boolean connected();

    boolean released();

    boolean streaming();

    boolean blockedByCall();

    boolean competingOutput();

    boolean canRequest(boolean connect);

    boolean change(boolean connect);

    String address();
  }

  interface Media {
    boolean pause(boolean resumable);

    boolean pauseObserved();

    void resume();

    void forgetPause();
  }

  interface Link {
    int READY = 1,
        BUSY = 2,
        MANUAL = 3,
        UNAVAILABLE = 4,
        WRONG_DEVICE = 5,
        YIELDED = 6,
        OCCUPIED = 7;
    // Local outcome only. No TAKE was sent and no peer status was received.
    int NO_CONTACT = 8;

    void request(String pod, Consumer<Integer> result);

    default void requestWhile(String pod, BooleanSupplier valid, Consumer<Integer> reply) {
      if (valid.getAsBoolean()) request(pod, reply);
      else reply.accept(BUSY);
    }

    default void requestIdle(String pod, Consumer<Integer> result) {
      result.accept(BUSY);
    }

    default boolean online() {
      return false;
    }

    default void inspect(Consumer<Integer> result) {
      result.accept(UNAVAILABLE);
    }

    default void offer(String pod, Consumer<Integer> result) {
      result.accept(UNAVAILABLE);
    }

    void finish(boolean connected);

    void close();
  }

  interface Delay {
    void postDelayed(Runnable r, long ms);
  }

  final Delay main;
  final LongSupplier now;
  final Route routes;
  final Media players;
  final Status status;
  final BooleanSupplier enabled;
  Link peer;
  BooleanSupplier background = () -> false;
  private long nextPresence, nextBlindAttempt;
  private int misses;

  void arrived() {
    misses = 0;
    nextBlindAttempt = 0;
  }

  // Rapid track changes (e.g. short videos) must not continuously page a closed case.
  private void recordMiss() {
    long delay =
        switch (++misses) {
          case 1 -> 30_000L;
          case 2 -> 90_000L;
          default -> 300_000L;
        };
    // Never impose a long wait on a fresh dual-phone handoff.
    nextBlindAttempt =
        now.getAsLong() + (enabled.getAsBoolean() ? Math.min(delay, 15_000L) : delay);
  }

  private boolean inspecting;
  boolean busy, closed, yielded;
  long passiveUntil, quietUntil, requestedAt = -1;

  Handoff(
      Delay main,
      LongSupplier now,
      Route routes,
      Media players,
      Status status,
      BooleanSupplier enabled) {
    this.now = now;
    this.main = main;
    this.routes = routes;
    this.players = players;
    this.status = status;
    this.enabled = enabled;
  }

  void heardHeadset(boolean lastOwner, BooleanSupplier playing) {
    if (closed || busy || !background.getAsBoolean()) return;
    if (playing.getAsBoolean()) {
      if (now.getAsLong() < nextPresence) return;
      nextBlindAttempt = 0;
      nextPresence = now.getAsLong() + 12_000;
      take(playing);
    } else appeared(lastOwner);
  }

  // With no media, never send IDLE or TAKE. Only the last owner in dual mode may
  // reconnect passively, and only if its peer confirms the headset is not connected.
  void appeared(boolean lastOwner) {
    boolean dual = enabled.getAsBoolean();
    if (!canReconnect()
        || inspecting
        || now.getAsLong() < nextPresence
        || (dual && (!lastOwner || peer == null))) return;
    nextPresence = now.getAsLong() + 30_000;
    if (!dual) {
      direct(true);
      return;
    }
    inspecting = true;
    long sequence = playbackSequence;
    peer.inspect(
        code -> {
          inspecting = false;
          if (sequence == playbackSequence
              && code == Link.READY
              && enabled.getAsBoolean()
              && canReconnect()) direct(true);
        });
  }

  private boolean canReconnect() {
    return !closed
        && !busy
        && !yielded
        && background.getAsBoolean()
        && now.getAsLong() >= Math.max(quietUntil, passiveUntil)
        && routes.available()
        && routes.released()
        && !routes.blockedByCall()
        && !routes.competingOutput()
        && routes.canRequest(true);
  }

  void opened() {
    if (closed
        || busy
        || now.getAsLong() < Math.max(quietUntil, passiveUntil)
        || routes.connected()
        || !routes.available()
        || routes.blockedByCall()
        || routes.competingOutput()) return;
    if (peer == null || !enabled.getAsBoolean()) {
      if (peer == null && enabled.getAsBoolean()) {
        status.show("请选择对端手机，再自动连接", false);
        return;
      }
      direct();
      return;
    }
    if (!routes.canRequest(true)) {
      status.show("系统需要确认，点「切到本机」", true);
      return;
    }
    busy = true;
    checkingIdle = true;
    status.show("正在确认耳机是否空闲…", false);
    peer.requestIdle(
        routes.address(),
        code -> {
          if (closed) return;
          checkingIdle = false;
          BooleanSupplier playback = pendingPlayback;
          pendingPlayback = null;
          if ((code == Link.OCCUPIED
                  || code == Link.BUSY
                  || code == Link.UNAVAILABLE
                  || code == Link.NO_CONTACT)
              && playback != null
              && playback.getAsBoolean()) {
            busy = false;
            take(playback);
            return;
          }
          if (code != Link.READY && code != Link.YIELDED) {
            done(code == Link.OCCUPIED ? "对端正在播放，保留当前连接" : "对端未确认空闲，可点「切到本机」", false);
            return;
          }
          if (routes.blockedByCall() || routes.competingOutput()) {
            peer.finish(false);
            done("已保留当前输出", false);
            return;
          }
          if (routes.connected()) {
            peer.finish(true);
            done("耳机已连接本机", false);
            return;
          }
          if (!routes.change(true)) {
            peer.finish(false);
            done("系统要求手动确认连接", true);
            return;
          }
          waitFor(
              true,
              now.getAsLong() + 10_000,
              ok -> {
                peer.finish(ok);
                done(ok ? "耳机已连接本机" : "未接入耳机，可点「切到本机」", !ok);
              });
        });
  }

  private long playbackSequence;

  void take(BooleanSupplier stillPlaying) {
    if (closed || !stillPlaying.getAsBoolean()) return;
    long sequence = ++playbackSequence;
    long delay = quietUntil - now.getAsLong();
    if (delay > 0) {
      main.postDelayed(
          () -> {
            if (!closed && sequence == playbackSequence && stillPlaying.getAsBoolean())
              take(stillPlaying);
          },
          delay);
      return;
    }
    if (checkingIdle) {
      pendingPlayback = stillPlaying;
      return;
    }
    if (now.getAsLong() < nextBlindAttempt
        && (!enabled.getAsBoolean() || peer == null || !peer.online())) return;
    if (!enabled.getAsBoolean()) {
      if (!busy
          && background.getAsBoolean()
          && routes.available()
          && routes.released()
          && !routes.blockedByCall()
          && !routes.competingOutput()
          && routes.canRequest(true)) {
        direct(true);
      }
      return;
    }
    take(stillPlaying, false, false);
  }

  void manual() {
    playbackSequence++;
    take(() -> true, true, true);
  }

  // An offer authorizes the other phone to initiate the normal two-phase handoff.
  // The sender keeps its route until it receives the ordinary authenticated TAKE.
  private boolean offering;

  void offer() {
    if (closed
        || busy
        || offering
        || peer == null
        || !enabled.getAsBoolean()
        || !routes.connected()
        || routes.blockedByCall()) return;
    offering = true;
    status.show("正在请另一台手机接管…", false);
    peer.offer(
        routes.address(),
        code -> {
          if (closed) return;
          offering = false;
          if (!busy && routes.connected())
            status.show(code == Link.READY ? "对端已接受，正在交接" : "对端未接受接管，请确认两机均更新、已开启双机监听", false);
        });
  }

  boolean receiveOffer(String address) {
    if (closed
        || !routes.address().equals(address)
        || busy
        || peer == null
        || !enabled.getAsBoolean()
        || !routes.available()
        || routes.connected()
        || !routes.canRequest(true)
        || routes.blockedByCall()
        || routes.competingOutput()) return false;
    // This explicit user action may proceed during the passive anti-bounce window.
    main.postDelayed(
        () -> {
          if (!closed && !routes.competingOutput()) take(() -> true, true, false);
        },
        0);
    return true;
  }

  private boolean checkingIdle;
  private BooleanSupplier pendingPlayback;

  private void direct() {
    direct(false);
  }

  private void direct(boolean automatic) {
    if (!routes.canRequest(true) || !routes.change(true)) {
      if (automatic) recordMiss();
      done("系统要求手动确认，请在蓝牙设置中点选耳机", !automatic);
      return;
    }
    busy = true;
    status.show("正在连接本机…", false);
    waitFor(
        true,
        now.getAsLong() + 10_000,
        ok -> {
          if (ok) arrived();
          else if (automatic) recordMiss();
          done(ok ? "耳机已连接本机" : "连接超时，请在蓝牙设置中点选耳机", !automatic && !ok);
        });
  }

  private void take(BooleanSupplier stillPlaying, boolean manual, boolean allowDirect) {
    if (manual) {
      if (closed || busy || !routes.available()) {
        status.show("蓝牙正忙，请稍后再试", false);
        return;
      }
      if (routes.blockedByCall()) {
        status.show("通话期间暂停切换", false);
        return;
      }
      if (routes.connected()) {
        status.show("耳机已连接本机", false);
        return;
      }
      if (!enabled.getAsBoolean() || peer == null) {
        if (allowDirect) direct();
        return;
      }
    }
    if (closed
        || busy
        || !enabled.getAsBoolean()
        || peer == null
        || !routes.available()
        || routes.connected()
        || routes.blockedByCall()
        || (!manual && routes.competingOutput())
        || (!manual && now.getAsLong() < quietUntil)) return;
    if (!routes.canRequest(true)) {
      status.show("本机需要手动连接耳机，请打开蓝牙设置。", true);
      return;
    }
    yielded = false;
    busy = true;
    requestedAt = now.getAsLong();
    status.show("正在联系另一台手机…", false);
    peer.requestWhile(
        routes.address(),
        () ->
            !closed
                && enabled.getAsBoolean()
                && stillPlaying.getAsBoolean()
                && routes.canRequest(true)
                && !routes.blockedByCall()
                && (manual || !routes.competingOutput()),
        code -> {
          if (closed) return;
          if (!enabled.getAsBoolean()
              || !stillPlaying.getAsBoolean()
              || routes.blockedByCall()
              || (!manual && routes.competingOutput())) {
            peer.finish(false);
            done("已取消本次接入", false);
            return;
          }
          if (code != Link.READY && code != Link.YIELDED) {
            if (!manual
                && code == Link.NO_CONTACT
                && background.getAsBoolean()
                && routes.available()
                && routes.released()
                && routes.canRequest(true)) {
              // Playback still active, no request went over the wire. Never replay a sent claim.
              direct(true);
              return;
            }
            if (allowDirect
                && (code == Link.MANUAL || code == Link.UNAVAILABLE || code == Link.NO_CONTACT)) {
              direct();
              return;
            }
            if (code == Link.WRONG_DEVICE) done("两台手机选择的耳机不同", false);
            else if (code == Link.BUSY) done("对端正在通话或切换，请稍后重试", false);
            else if (code == Link.MANUAL) done("旧手机未能释放耳机，可从蓝牙设置接入", true);
            else done("未联系到对端，请确认两台手机都已开启监听并互选", true);
            return;
          }
          if (routes.connected()) {
            peer.finish(true);
            done("耳机已连接本机", false);
            return;
          }
          if (!routes.change(true)) {
            if (!manual && code == Link.READY) recordMiss();
            peer.finish(false);
            done("系统未接受接入请求，可在蓝牙设置连接耳机", true);
            return;
          }
          // The old phone can drop A2DP before its last hands-free profile has left the ACL.
          // Retry the local route once, never replay TAKE against the other phone.
          if (code == Link.YIELDED) {
            long serial = watcherId + 1;
            main.postDelayed(
                () -> {
                  if (!closed
                      && busy
                      && serial == watcherId
                      && routes.released()
                      && routes.available()
                      && !routes.blockedByCall()
                      && !routes.competingOutput()
                      && stillPlaying.getAsBoolean()
                      && enabled.getAsBoolean()
                      && routes.canRequest(true)) routes.change(true);
                },
                2400);
          }
          status.show("等待耳机连接本机…", false);
          waitFor(
              true,
              now.getAsLong() + 10_000,
              ok -> {
                if (!ok && !manual && code == Link.READY) recordMiss();
                peer.finish(ok);
                done(ok ? "耳机已连接本机" : "耳机接入超时，可在蓝牙设置连接", !ok);
              });
        });
  }

  void release(String address, Consumer<Integer> reply) {
    release(address, false, reply);
  }

  void release(String address, boolean onlyIdle, Consumer<Integer> reply) {
    if (!routes.address().equals(address)) {
      reply.accept(Link.WRONG_DEVICE);
      return;
    }
    if (closed
        || !enabled.getAsBoolean()
        || busy
        || routes.blockedByCall()
        || !routes.available()) {
      reply.accept(Link.BUSY);
      return;
    }
    if (!routes.connected()) {
      reply.accept(routes.released() ? Link.READY : Link.BUSY);
      return;
    }
    if (onlyIdle && (routes.streaming() || now.getAsLong() < Math.max(quietUntil, passiveUntil))) {
      reply.accept(Link.OCCUPIED);
      return;
    }
    if (!routes.canRequest(false)) {
      reply.accept(Link.MANUAL);
      return;
    }
    busy = true;
    status.show("正在准备交出耳机…", false);
    players.forgetPause();
    boolean hadAudio = routes.streaming();
    if (hadAudio && !players.pause(true)) {
      done("当前播放器未允许暂停，已保留本机连接", false);
      reply.accept(Link.BUSY);
      return;
    }
    if (hadAudio) {
      long limit = now.getAsLong() + 1800;
      pauseCheck = () -> awaitPause(limit, reply);
      pollPause(pauseCheck);
    } else disconnect(false, reply);
  }

  private Runnable pauseCheck;

  void pauseEvent() {
    if (!closed && pauseCheck != null) pauseCheck.run();
  }

  private void pollPause(Runnable check) {
    if (closed || pauseCheck != check) return;
    check.run();
    if (pauseCheck == check) main.postDelayed(() -> pollPause(check), 150);
  }

  private void awaitPause(long deadline, Consumer<Integer> reply) {
    if (closed) return;
    if (routes.blockedByCall() || !enabled.getAsBoolean()) {
      pauseCheck = null;
      players.forgetPause();
      done("本次交接已取消", false);
      reply.accept(Link.BUSY);
      return;
    }
    if (players.pauseObserved() || !routes.streaming()) {
      pauseCheck = null;
      disconnect(true, reply);
      return;
    }
    if (now.getAsLong() >= deadline) {
      pauseCheck = null;
      players.forgetPause();
      done("播放器未确认暂停，已保留本机连接", false);
      reply.accept(Link.BUSY);
      return;
    }
  }

  private void disconnect(boolean hadAudio, Consumer<Integer> reply) {
    if (!routes.change(false)) {
      if (hadAudio)
        main.postDelayed(
            () -> {
              if (!closed && routes.connected() && !routes.blockedByCall()) players.resume();
            },
            400);
      done("系统未允许自动释放耳机", true);
      reply.accept(Link.MANUAL);
      return;
    }
    waitFor(
        false,
        now.getAsLong() + 7_000,
        ok -> {
          if (!ok && hadAudio && routes.connected() && !routes.blockedByCall()) players.resume();
          players.forgetPause();
          done(ok ? "耳机已从本机释放" : "等待耳机断开超时", !ok);
          yielded = ok;
          reply.accept(ok ? Link.YIELDED : Link.MANUAL);
        });
  }

  void settled(boolean success) {
    if (!yielded || closed) return;
    yielded = false;
    if (success
        || busy
        || !enabled.getAsBoolean()
        || routes.connected()
        || !routes.available()
        || routes.blockedByCall()
        || routes.competingOutput()) return;
    if (!routes.change(true)) {
      done("对端接入失败，可在蓝牙设置取回耳机", true);
      return;
    }
    busy = true;
    status.show("正在取回耳机…", false);
    waitFor(
        true,
        now.getAsLong() + 10_000,
        ok -> done(ok ? "对端接入失败，耳机已回到本机" : "未能自动取回耳机，可打开蓝牙设置", !ok));
  }

  private Runnable routeCheck;
  private long watcherId;

  void routeEvent() {
    if (routeCheck != null) routeCheck.run();
  }

  private void waitFor(boolean target, long limit, Consumer<Boolean> finish) {
    long id = ++watcherId;
    routeCheck =
        () -> {
          if (closed || id != watcherId) return;
          boolean ready = routes.available() && (target ? routes.connected() : routes.released());
          if (ready || now.getAsLong() >= limit) {
            routeCheck = null;
            watcherId++;
            finish.accept(ready);
          }
        };
    poll(id, true);
  }

  private void poll(long id, boolean first) {
    if (closed || id != watcherId || routeCheck == null) return;
    routeCheck.run();
    // Route broadcasts resolve immediately. Sparse fallback checks cover dropped broadcasts.
    if (id == watcherId) main.postDelayed(() -> poll(id, false), first ? 250 : 750);
  }

  private void done(String text, boolean fallback) {
    if (requestedAt >= 0 && text.equals("耳机已连接本机"))
      text += " · " + (now.getAsLong() - requestedAt) + " ms";
    requestedAt = -1;
    busy = false;
    quietUntil = now.getAsLong() + 800;
    passiveUntil = now.getAsLong() + 3500;
    status.show(text, fallback);
  }

  void close() {
    closed = true;
    if (peer != null) peer.close();
  }
}
