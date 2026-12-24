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

    default boolean handsFreeReleased() {
      return true;
    }

    default boolean classicLinkUp() {
      return false;
    }

    boolean streaming();

    default boolean positivelyIdle() {
      return connected() && !streaming();
    }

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
    // These classifications stay local. Never extend the 0.6 wire reply range.
    int IDLE_OWNER = 9, IN_CALL = 10, LISTENING = 11, DEFERRED = 12;

    void request(String pod, Consumer<Integer> result);

    default void requestWhile(String pod, BooleanSupplier valid, Consumer<Integer> reply) {
      if (valid.getAsBoolean()) request(pod, reply);
      else reply.accept(BUSY);
    }

    default void requestIdleWhile(String pod, BooleanSupplier valid, Consumer<Integer> result) {
      result.accept(OCCUPIED);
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
  BooleanSupplier allowIdle = () -> true;
  // User policy on the requesting phone. Explicit actions keep the ordinary TAKE path.
  BooleanSupplier protectPlayback = () -> false;
  Runnable stateChanged = () -> {};
  private boolean screening;
  private long screenId;

  boolean needsCpu() {
    return busy || screening || offering;
  }

  private void cancelScreen() {
    boolean cancel = screening;
    screening = false;
    if (cancel && !closed && !busy) status.show("已保留当前输出", false);
    screenId++;
  }

  BooleanSupplier inForeground = () -> true;
  BooleanSupplier mediaActive = () -> false;
  private int remote = -1;
  private long idleEpoch;
  private boolean checkingSilence;
  private long nextOpen, protectOwnerUntil;

  // Only a previously witnessed playback edge can arm this short-lived retry.
  // A peer state push cannot create a new claim or replay a TAKE that went on air.
  private BooleanSupplier deferred;
  private long deferUntil, deferSerial;
  private boolean retried, deferredLocal, openingIdle;

  private boolean peerReady() {
    if (remote < 0) return deferredLocal;
    if (protectPlayback.getAsBoolean() && (remote & PeerWire.PLAYING) != 0) return false;
    return (remote & (PeerWire.CALL | PeerWire.BUSY_FLAG)) == 0;
  }

  private boolean localBusy() {
    return !routes.available()
        || !routes.released()
        || !routes.handsFreeReleased()
        || routes.blockedByCall()
        || routes.competingOutput();
  }

  private void waitForChange(BooleanSupplier stillPlaying, boolean local) {
    if (retried || !stillPlaying.getAsBoolean()) return;
    deferred = stillPlaying;
    // A CHECK may have observed a transient busy bit, with no subsequent change in
    // the owner's audio flags. On a live link ask once, only before a TAKE was sent.
    if (!local
        && peer != null
        && peer.online()
        && remote >= 0
        && (remote & (PeerWire.CALL | PeerWire.BUSY_FLAG)) == PeerWire.BUSY_FLAG) {
      long edge = playbackSequence;
      main.postDelayed(
          () -> {
            if (closed
                || busy
                || yielded
                || edge != playbackSequence
                || deferred != stillPlaying
                || now.getAsLong() >= deferUntil
                || !peer.online()
                || !enabled.getAsBoolean()
                || !stillPlaying.getAsBoolean()
                || remote < 0
                || (remote & (PeerWire.CALL | PeerWire.BUSY_FLAG)) != PeerWire.BUSY_FLAG) return;
            peer.inspect(
                code -> {
                  if (edge != playbackSequence || deferred != stillPlaying || closed) return;
                  if (code == Link.WRONG_DEVICE || code == Link.UNAVAILABLE) playbackStopped();
                  else conditionsChanged();
                });
          },
          1350);
    }
    deferredLocal = local;
    deferUntil = now.getAsLong() + 20_000;
    long marker = ++deferSerial;
    main.postDelayed(
        () -> {
          if (marker == deferSerial) deferred = null;
        },
        20_000);
  }

  void conditionsChanged() {
    if (closed) return;
    if (checkingSilence && !idleSafe()) idleEpoch++;
    if (deferred == null
        || busy
        || yielded
        || now.getAsLong() >= deferUntil
        || !peerReady()
        || localBusy()) return;
    long marker = ++deferSerial;
    long wait = Math.max(200, quietUntil - now.getAsLong());
    main.postDelayed(
        () -> {
          if (closed
              || marker != deferSerial
              || deferred == null
              || busy
              || yielded
              || now.getAsLong() >= deferUntil
              || localBusy()
              || !peerReady()) return;
          BooleanSupplier playing = deferred;
          deferred = null;
          if (!playing.getAsBoolean() || !enabled.getAsBoolean() || !routes.canRequest(true))
            return;
          retried = true;
          playbackClaim(playing);
        },
        wait);
  }

  void playbackStopped() {
    cancelScreen();
    deferred = null;
    deferSerial++;
  }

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
    nextBlindAttempt = now.getAsLong() + delay;
  }

  private boolean inspecting;
  private boolean remoteConnected;

  void remoteState(int flags) {
    boolean there = flags >= 0 && (flags & PeerWire.CONNECTED) != 0;
    if (there && !remoteConnected) arrived();
    remoteConnected = there;
    remote = flags;
    conditionsChanged();
  }

  // A lost receipt ends bookkeeping only. Reclaiming here would race the new owner.
  void uncertain() {
    if (closed || !yielded) return;
    yielded = false;
    passiveUntil = now.getAsLong() + 30_000;
    status.show("未收到接入确认，等待下次播放", false);
  }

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
    if (closed || screening || busy || yielded || !background.getAsBoolean()) return;
    if (playing.getAsBoolean()) {
      if (now.getAsLong() < nextPresence) return;
      nextBlindAttempt = 0;
      nextPresence = now.getAsLong() + 12_000;
      take(playing);
    } else appeared(lastOwner);
  }

  // Passive presence (including a case opening) never sends IDLE or TAKE.
  // In dual mode, only the last owner may reconnect after a read-only check.
  void appeared(boolean lastOwner) {
    boolean dual = enabled.getAsBoolean();
    if (!canReconnect()
        || screening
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
        || screening
        || yielded
        || inspecting
        || !inForeground.getAsBoolean()
        || now.getAsLong()
            < Math.max(nextOpen, Math.max(nextBlindAttempt, Math.max(quietUntil, passiveUntil)))
        || localBusy()) return;
    if (!enabled.getAsBoolean()) {
      if (now.getAsLong() >= nextPresence) direct(true);
      return;
    }
    if (peer == null) {
      status.show("请选择对端手机，再自动连接", false);
      return;
    }
    if (!routes.canRequest(true)) {
      status.show("系统需要确认，点「切到本机」", true);
      return;
    }
    nextOpen = now.getAsLong() + 6000;
    nextPresence = Math.max(nextPresence, now.getAsLong() + 6000);
    status.show("正在确认耳机是否空闲…", false);
    inspectOnOpen(playbackSequence, true);
  }

  private boolean openValid(long sequence) {
    return !closed
        && !busy
        && !yielded
        && sequence == playbackSequence
        && enabled.getAsBoolean()
        && inForeground.getAsBoolean()
        && !localBusy()
        && routes.canRequest(true)
        && now.getAsLong() >= Math.max(quietUntil, passiveUntil);
  }

  private void inspectOnOpen(long sequence, boolean retry) {
    inspecting = true;
    peer.inspect(
        code -> {
          inspecting = false;
          if (!openValid(sequence)) {
            if (!closed && !busy && sequence == playbackSequence) status.show("已保留当前输出", false);
            return;
          }
          if (code == Link.READY) {
            direct(true);
          } else if (code == Link.IDLE_OWNER && allowIdle.getAsBoolean()) {
            // IDLE can never fall through to TAKE or an unconfirmed local connection.
            take(() -> inForeground.getAsBoolean() && allowIdle.getAsBoolean(), false, false, true);
          } else if (code == Link.BUSY && retry) {
            // One more *read-only* snapshot covers cold A2DP/HFP proxies.
            status.show("对端状态变化中，稍后复查", false);
            main.postDelayed(
                () -> {
                  if (!inspecting && openValid(sequence)) inspectOnOpen(sequence, false);
                  else if (!closed && !busy && sequence == playbackSequence)
                    status.show("已保留当前输出", false);
                },
                950);
          } else {
            status.show(
                switch (code) {
                  case Link.NO_CONTACT -> "对端离线，已暂停自动接管";
                  case Link.WRONG_DEVICE -> "两台手机选择的耳机不同";
                  case Link.IN_CALL -> "对端正在通话";
                  case Link.LISTENING -> "对端正在播放，已保留连接";
                  case Link.IDLE_OWNER, Link.OCCUPIED -> "耳机仍在对端，本机播放时可切换";
                  case Link.BUSY -> "对端正在切换或暂不可用";
                  default -> "对端未应答 · 检查版本、配对和监听";
                },
                false);
          }
        });
  }

  private long playbackSequence;

  void take(BooleanSupplier stillPlaying) {
    if (closed || screening || !stillPlaying.getAsBoolean()) return;
    playbackStopped();
    retried = false;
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
    if (busy && openingIdle && !protectPlayback.getAsBoolean()) {
      // A genuine play edge can arrive during a foreground-only IDLE. If the latter
      // is declined, reconsider this playback once after the transaction is over.
      waitForChange(stillPlaying, false);
      return;
    }
    if (busy || yielded || now.getAsLong() < nextBlindAttempt) return;
    if (enabled.getAsBoolean()
        && peer != null
        && routes.available()
        && routes.released()
        && !routes.handsFreeReleased()
        && !routes.blockedByCall()
        && !routes.competingOutput()) {
      waitForChange(stillPlaying, true);
      status.show("蓝牙正忙，请稍后再试", false);
      return;
    }
    if (enabled.getAsBoolean() && routes.blockedByCall() && peer != null) {
      waitForChange(stillPlaying, true);
      status.show("通话期间暂停切换", false);
      return;
    }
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
    playbackClaim(stillPlaying);
  }

  private void playbackClaim(BooleanSupplier playing) {
    if (!protectPlayback.getAsBoolean()) {
      take(playing, false, false, false);
      return;
    }
    if (closed
        || busy
        || yielded
        || screening
        || peer == null
        || localBusy()
        || !routes.canRequest(true)) return;
    long id = ++screenId;
    screening = true;
    status.show("正在确认耳机是否空闲…", false);
    peer.inspect(
        code -> {
          if (closed || id != screenId) return;
          screening = false;
          if (!playing.getAsBoolean()
              || !enabled.getAsBoolean()
              || localBusy()
              || busy
              || yielded
              || !protectPlayback.getAsBoolean()) {
            status.show("已保留当前输出", false);
            return;
          }
          if (code == Link.READY) direct(true);
          else if (code == Link.IDLE_OWNER) {
            // The owner must still be silent at release. Never upgrade to TAKE.
            take(
                () -> playing.getAsBoolean() && protectPlayback.getAsBoolean(), false, false, true);
          } else {
            status.show(
                switch (code) {
                  case Link.LISTENING -> "对端正在播放，已保留连接";
                  case Link.IN_CALL -> "对端正在通话";
                  case Link.WRONG_DEVICE -> "两台手机选择的耳机不同";
                  case Link.NO_CONTACT -> "对端离线，已暂停自动接管";
                  default -> "已保留当前输出";
                },
                false);
            if (code == Link.BUSY || code == Link.IN_CALL || code == Link.LISTENING)
              waitForChange(playing, false);
            else if (code == Link.NO_CONTACT || code == Link.UNAVAILABLE) recordMiss();
          }
        });
  }

  void manual() {
    playbackStopped();
    playbackSequence++;
    take(() -> true, true, true, false);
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
          if (!busy && !routes.connected()) status.show("已保留当前输出", false);
          if (!busy && routes.connected())
            status.show(code == Link.READY ? "对端已接受，正在交接" : "对端未接受接管，请确认两机均更新、已开启双机监听", false);
        });
  }

  boolean receiveOffer(String address) {
    if (closed
        || !routes.address().equals(address)
        || busy
        || yielded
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
          if (!closed && !routes.competingOutput()) {
            playbackStopped();
            take(() -> true, true, false, false);
          }
        },
        0);
    return true;
  }

  private void direct() {
    direct(false);
  }

  private void direct(boolean automatic) {
    if (closed
        || yielded
        || !routes.available()
        || !routes.released()
        || !routes.handsFreeReleased()
        || routes.blockedByCall()
        || (automatic && routes.competingOutput())) {
      done("已保留当前输出", false);
      return;
    }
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

  private void take(
      BooleanSupplier stillPlaying, boolean manual, boolean allowDirect, boolean idleOnly) {
    if (closed) return;
    if (manual) {
      if (busy || yielded || !routes.available()) {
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
      if (!routes.released() || !routes.handsFreeReleased()) {
        status.show("蓝牙正忙，请稍后再试", false);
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
        || !routes.released()
        || !routes.handsFreeReleased()
        || routes.blockedByCall()
        || (!manual && routes.competingOutput())
        || (!manual && now.getAsLong() < quietUntil)) return;
    if (!routes.canRequest(true)) {
      if (!manual) recordMiss();
      status.show("本机需要手动连接耳机，请打开蓝牙设置。", true);
      return;
    }
    yielded = false;
    busy = true;
    openingIdle = idleOnly;
    requestedAt = now.getAsLong();
    status.show(idleOnly ? "正在复核对端是否持续空闲…" : "正在联系另一台手机…", false);
    BooleanSupplier valid =
        () ->
            !closed
                && enabled.getAsBoolean()
                && stillPlaying.getAsBoolean()
                && routes.canRequest(true)
                && routes.released()
                && routes.handsFreeReleased()
                && !routes.blockedByCall()
                && (manual || !routes.competingOutput());
    Consumer<Integer> grant =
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
            // A manual takeover may page the headset when no phone was reached. Never
            // infer permission from silence, an explicit refusal or a missing receipt.
            if (allowDirect && code == Link.NO_CONTACT) {
              direct();
              return;
            }
            if (idleOnly) {
              boolean mediaEdge = code == Link.OCCUPIED && deferred != null;
              if (mediaEdge) openingIdle = false;
              done(
                  switch (code) {
                    case Link.MANUAL -> "旧手机未能释放耳机，可从蓝牙设置接入";
                    case Link.WRONG_DEVICE -> "两台手机选择的耳机不同";
                    case Link.NO_CONTACT, Link.UNAVAILABLE -> "对端未应答 · 检查版本、配对和监听";
                    case Link.IN_CALL -> "对端正在通话";
                    case Link.LISTENING -> "对端正在播放，已保留连接";
                    default -> "耳机仍在对端，本机播放时可切换";
                  },
                  code == Link.MANUAL);
              if (mediaEdge) conditionsChanged();
              return;
            }
            if (code == Link.DEFERRED) {
              done(remote >= 0 && (remote & PeerWire.CALL) != 0 ? "对端正在通话" : "对端正在切换或暂不可用", false);
              if (!manual) waitForChange(stillPlaying, false);
              return;
            }
            if (!manual) {
              if (code == Link.BUSY || code == Link.OCCUPIED)
                nextBlindAttempt = now.getAsLong() + 2500;
              else recordMiss();
            }
            if (code == Link.NO_CONTACT) done("对端离线，已暂停自动接管", false);
            else if (code == Link.WRONG_DEVICE) done("两台手机选择的耳机不同", false);
            else if (code == Link.BUSY || code == Link.OCCUPIED) done("对端正在通话或切换，请稍后重试", false);
            else if (code == Link.MANUAL) done("旧手机未能释放耳机，可从蓝牙设置接入", true);
            else done("未联系到对端，请确认两台手机都已开启监听并互选", true);
            return;
          }
          if (routes.connected()) {
            peer.finish(true);
            done("耳机已连接本机", false);
            return;
          }
          if (!routes.released()
              || !routes.handsFreeReleased()
              || !routes.canRequest(true)
              || !routes.change(true)) {
            if (!manual) recordMiss();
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
                      && routes.handsFreeReleased()
                      && !routes.classicLinkUp()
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
                if (!ok && !manual) recordMiss();
                if (ok) arrived();
                peer.finish(ok);
                if (ok) protectOwnerUntil = now.getAsLong() + 15_000;
                done(ok ? "耳机已连接本机" : "耳机接入超时，可在蓝牙设置连接", !ok);
              });
        };
    if (idleOnly) peer.requestIdleWhile(routes.address(), valid, grant);
    else peer.requestWhile(routes.address(), valid, grant);
  }

  void release(String address, Consumer<Integer> reply) {
    release(address, false, reply);
  }

  void release(String address, boolean onlyIdle, Consumer<Integer> reply) {
    release(address, onlyIdle, () -> true, reply);
  }

  void release(String address, boolean onlyIdle, BooleanSupplier live, Consumer<Integer> reply) {
    if (!routes.address().equals(address)) {
      reply.accept(Link.WRONG_DEVICE);
      return;
    }
    if (closed
        || !live.getAsBoolean()
        || !enabled.getAsBoolean()
        || busy
        || yielded
        || routes.blockedByCall()
        || !routes.available()) {
      reply.accept(Link.BUSY);
      return;
    }
    if (!routes.connected()) {
      reply.accept(routes.released() && routes.handsFreeReleased() ? Link.READY : Link.BUSY);
      return;
    }
    if (routes.competingOutput() || (onlyIdle && !idleSafe())) {
      reply.accept(Link.OCCUPIED);
      return;
    }
    if (!routes.canRequest(false)) {
      reply.accept(Link.MANUAL);
      return;
    }
    playbackStopped();
    if (onlyIdle) {
      checkingSilence = true;
      busy = true;
      long epoch = ++idleEpoch;
      status.show("正在检查耳机是否持续空闲…", false);
      main.postDelayed(
          () -> {
            if (closed) return;
            checkingSilence = false;
            if (epoch != idleEpoch || !live.getAsBoolean() || !idleSafe()) {
              done("已保留当前输出", false);
              reply.accept(Link.OCCUPIED);
              return;
            }
            // The peer must still have the same socket. Never issue a media pause for IDLE.
            players.forgetPause();
            disconnect(false, reply);
          },
          1200);
      return;
    }
    busy = true;
    status.show("正在准备交出耳机…", false);
    players.forgetPause();
    boolean hadAudio = routes.streaming();
    if (!hadAudio && mediaActive.getAsBoolean()) {
      done("已保留当前输出", false);
      reply.accept(Link.OCCUPIED);
      return;
    }
    if (hadAudio && !players.pause(true)) {
      done("当前播放器未允许暂停，已保留本机连接", false);
      reply.accept(Link.BUSY);
      return;
    }
    if (hadAudio) {
      long limit = now.getAsLong() + 1800;
      pauseCheck = () -> awaitPause(limit, live, reply);
      pollPause(pauseCheck);
    } else disconnect(false, reply);
  }

  private boolean idleSafe() {
    return enabled.getAsBoolean()
        && allowIdle.getAsBoolean()
        && now.getAsLong() >= Math.max(protectOwnerUntil, passiveUntil)
        && routes.available()
        && routes.canRequest(false)
        && !routes.blockedByCall()
        && !routes.competingOutput()
        && !mediaActive.getAsBoolean()
        && routes.positivelyIdle();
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

  private void awaitPause(long deadline, BooleanSupplier live, Consumer<Integer> reply) {
    if (closed) return;
    if (!live.getAsBoolean()) {
      pauseCheck = null;
      if (routes.connected()
          && !routes.blockedByCall()
          && !routes.competingOutput()
          && players.pauseObserved()) players.resume();
      players.forgetPause();
      done("本次交接已取消", false);
      reply.accept(Link.BUSY);
      return;
    }
    if (routes.blockedByCall() || routes.competingOutput() || !enabled.getAsBoolean()) {
      pauseCheck = null;
      players.forgetPause();
      done("本次交接已取消", false);
      reply.accept(Link.BUSY);
      return;
    }
    if ((players.pauseObserved() || !routes.streaming()) && !mediaActive.getAsBoolean()) {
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
    if (routes.blockedByCall()
        || routes.competingOutput()
        || !routes.canRequest(false)
        || !routes.change(false)) {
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
          stateChanged.run();
          reply.accept(ok ? Link.YIELDED : Link.MANUAL);
        });
  }

  void settled(boolean success) {
    if (!yielded || closed) return;
    yielded = false;
    if (success) passiveUntil = now.getAsLong() + 15_000;
    if (success
        || busy
        || !enabled.getAsBoolean()
        || routes.connected()
        || !routes.available()
        || routes.blockedByCall()
        || routes.competingOutput()) return;
    if (!routes.released()
        || !routes.handsFreeReleased()
        || !routes.canRequest(true)
        || !routes.change(true)) {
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
    conditionsChanged();
    if (routeCheck != null) routeCheck.run();
  }

  private void waitFor(boolean target, long limit, Consumer<Boolean> finish) {
    long id = ++watcherId;
    long[] profilesDownAt = {-1};
    routeCheck =
        () -> {
          if (closed || id != watcherId) return;
          boolean ready =
              routes.available()
                  && (target
                      ? routes.connected()
                      : routes.released() && routes.handsFreeReleased());
          if (!target && !ready) profilesDownAt[0] = -1;
          if (!target && ready && routes.classicLinkUp()) {
            // Wait briefly for the BR/EDR disconnect broadcast. A non-audio channel can
            // keep the ACL up, so do not block the entire transfer on that signal.
            long time = now.getAsLong();
            if (profilesDownAt[0] < 0) {
              profilesDownAt[0] = time;
              main.postDelayed(
                  () -> {
                    if (!closed && watcherId == id && routeCheck != null) routeCheck.run();
                  },
                  450);
            }
            ready = time - profilesDownAt[0] >= 450 || time >= limit;
          }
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
    if (openingIdle) playbackStopped();
    openingIdle = false;
    busy = false;
    quietUntil = now.getAsLong() + 800;
    passiveUntil = Math.max(passiveUntil, now.getAsLong() + 3500);
    status.show(text, fallback);
  }

  void close() {
    closed = true;
    playbackStopped();
    if (peer != null) peer.close();
  }
}
