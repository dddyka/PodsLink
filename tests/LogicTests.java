// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import java.util.*;
import java.util.function.*;

public final class LogicTests {
  static int count;

  static void check(String label, boolean ok) {
    if (!ok) throw new AssertionError(label);
    System.out.println("PASS " + label);
    count++;
  }

  static byte[] frame(String hex) {
    return HexFormat.of().parseHex(hex);
  }

  static class Rig implements Handoff.Route, Handoff.Media, Handoff.Link {
    String address = "11:22:33:44:55:66", note = "";
    boolean connected,
        playing = true,
        call,
        alternate,
        allow = true,
        ready = true,
        manual,
        mediaPaused;
    boolean async, confirmed, ignorePause, dual = true, background;
    int inspections;
    boolean changing, hfpUp, classicUp, online;

    public boolean handsFreeReleased() {
      return !hfpUp;
    }

    public boolean classicLinkUp() {
      return classicUp;
    }

    public boolean online() {
      return online;
    }

    public void inspect(Consumer<Integer> result) {
      inspections++;
      if (async) pending = result;
      else result.accept(reply);
    }

    int changes, asks, reply = READY;
    long now = 20_000;
    Consumer<Integer> pending;
    TreeMap<Long, List<Runnable>> queue = new TreeMap<>();
    Handoff h =
        new Handoff(
            (r, ms) -> queue.computeIfAbsent(now + ms, k -> new ArrayList<>()).add(r),
            () -> now,
            this,
            this,
            (s, f) -> {
              note = s;
              manual = f;
            },
            () -> dual);

    Rig() {
      h.background = () -> background;
      h.peer = this;
    }

    public String address() {
      return address;
    }

    public boolean available() {
      return ready;
    }

    public boolean connected() {
      return connected;
    }

    public boolean released() {
      return !connected && !changing;
    }

    public boolean streaming() {
      return connected && playing;
    }

    public boolean competingOutput() {
      return alternate;
    }

    public boolean blockedByCall() {
      return call;
    }

    public boolean canRequest(boolean on) {
      return allow;
    }

    public boolean change(boolean on) {
      changes++;
      return allow;
    }

    public void request(String mac, Consumer<Integer> done) {
      asks++;
      if (async) pending = done;
      else done.accept(reply);
    }

    int idleRequests;
    int idleReply = YIELDED;

    public void requestIdleWhile(String mac, BooleanSupplier valid, Consumer<Integer> done) {
      idleRequests++;
      if (!valid.getAsBoolean()) done.accept(BUSY);
      else if (async) pending = done;
      else done.accept(idleReply);
    }

    public void finish(boolean ok) {
      confirmed = ok;
    }

    public void close() {}

    public boolean pause(boolean canResume) {
      mediaPaused = true;
      return true;
    }

    public boolean pauseObserved() {
      return mediaPaused && !ignorePause;
    }

    public void resume() {
      mediaPaused = false;
    }

    public void forgetPause() {}

    void advance(long delta) {
      long until = now + delta;
      while (!queue.isEmpty() && queue.firstKey() <= until) {
        Map.Entry<Long, List<Runnable>> batch = queue.pollFirstEntry();
        now = batch.getKey();
        for (Runnable run : batch.getValue()) run.run();
      }
      now = until;
    }

    void take() {
      h.take(() -> playing);
    }
  }

  public static void main(String[] args) throws Exception {
    byte[] capture = frame("071901272002F78F03000000000000000000000000000000000000");
    Frame f = Frame.read(capture);
    check(
        "synthetic Pro 3 advertisement maps right=70, left/case absent, one ear worn",
        f.right == 70 && f.left == -1 && f.box == -1 && f.worn == 1);
    capture[5] = 0x2a;
    capture[6] = (byte) 0x83;
    capture[7] = (byte) 0xd4;
    f = Frame.read(capture);
    check(
        "primary-left order, low case nibble, both ears worn",
        f.left == 30 && f.right == 80 && f.box == 40 && f.worn == 2);
    capture[6] = (byte) 0xb0;
    capture[7] = 0;
    f = Frame.read(capture);
    check("zero distinct from reserved values", f.left == 0 && f.right == -1 && f.box == 0);
    capture[5] = 0x0e;
    check("both pods in case overrides transient wear bits", Frame.read(capture).worn == 0);
    capture[3] = 0x24;
    check(
        "rejects Pro 2 USB-C, truncated and missing packets",
        Frame.read(capture) == null && Frame.read(new byte[8]) == null && Frame.read(null) == null);
    WearEdges w = new WearEdges();
    check(
        "startup baseline and one noisy sample",
        w.update(2, 100) == 0
            && w.update(2, 200) == 0
            && w.update(1, 300) == 0
            && w.update(2, 400) == 0);
    check(
        "confirmed removal and reinsertion",
        w.update(1, 500) == 0
            && w.update(1, 600) == -1
            && w.update(2, 700) == 0
            && w.update(2, 800) == 1);
    check(
        "silence rebaselines; no false transport command",
        w.update(0, 14000) == 0 && w.update(0, 14100) == 0);
    Rig r = new Rig();
    r.take();
    r.take();
    check(
        "new playback asks peer only once; no optimistic success",
        r.asks == 1 && r.changes == 1 && r.h.busy);
    r.connected = true;
    r.advance(250);
    check("A2DP connection confirms arrival", !r.h.busy && !r.manual && r.note.contains("已连接"));
    r = new Rig();
    r.connected = true;
    int[] reply = {0};
    r.h.release(r.address, v -> reply[0] = v);
    check(
        "old phone pauses before release and withholds acknowledgment",
        reply[0] == 0 && r.mediaPaused && r.changes == 1);
    r.connected = false;
    r.advance(250);
    check("old phone acknowledges observed disconnect", reply[0] == Handoff.Link.YIELDED);
    r.h.settled(false);
    check("failed arrival requests return to the original phone", r.changes == 2 && r.h.busy);
    r.connected = true;
    r.advance(250);
    check("restore is confirmed by A2DP", !r.h.busy && r.note.contains("回到本机"));
    r = new Rig();
    r.async = true;
    r.take();
    r.h.release(r.address, v -> reply[0] = v);
    check("simultaneous claims report busy", reply[0] == Handoff.Link.BUSY && r.changes == 0);
    r.playing = false;
    r.pending.accept(Handoff.Link.READY);
    check("cancelled source does not take over", r.changes == 0 && !r.h.busy);
    r = new Rig();
    r.take();
    r.advance(11_000);
    check("connect timeout exposes manual fallback", r.manual && !r.h.busy);
    r = new Rig();
    r.allow = false;
    r.take();
    check("ineligible requester never releases peer", r.asks == 0 && r.manual);
    r = new Rig();
    r.reply = Handoff.Link.UNAVAILABLE;
    r.take();
    check("missing peer leaves route untouched", r.changes == 0 && r.manual);
    r = new Rig();
    r.connected = true;
    r.call = true;
    r.h.release(r.address, v -> reply[0] = v);
    check("call on old phone blocks takeover", reply[0] == Handoff.Link.BUSY && r.changes == 0);
    r.h.release("different headset", v -> reply[0] = v);
    check("refuses mismatched headphones", reply[0] == Handoff.Link.WRONG_DEVICE);
    r = new Rig();
    r.alternate = true;
    r.take();
    check("another local output is respected", r.asks == 0);
    r = new Rig();
    r.connected = true;
    r.h.release(r.address, v -> reply[0] = v);
    r.advance(8000);
    check(
        "release failure restores original playback",
        reply[0] == Handoff.Link.MANUAL && !r.mediaPaused);
    r = new Rig();
    r.async = true;
    r.take();
    r.h.close();
    r.pending.accept(Handoff.Link.READY);
    check("callbacks from stopped monitor cannot switch", r.changes == 0);
    capture[3] = 0x27;
    capture[5] = 0;
    capture[7] = 0x54;
    check(
        "right-primary charging bits map to right bud and case",
        Frame.read(capture).chargeMask == 6);
    capture[5] = 0x20;
    check(
        "left-primary charging bits map to left bud and case", Frame.read(capture).chargeMask == 5);
    check(
        "listening mode must be acknowledged by the accessory",
        ListenMode.echo(ListenMode.command(4), 11) == 4
            && ListenMode.echo(ListenMode.SUBSCRIBE, 10) == 0
            && ListenMode.echo(ListenMode.command(2), 7) == 0);
    ResumeGuard g = new ResumeGuard();
    check("manual pause before removal has no resume ticket", !g.consume(true, "song", 100));
    g.arm(100, "song", true);
    check("no automatic replay without a pause acknowledgment", !g.consume(true, "song", 110));
    g.arm(100, "song", true);
    g.observe(true, "song", 110);
    check(
        "confirmed ear pause resumes once",
        g.consume(true, "song", 200) && !g.consume(true, "song", 210));
    g.arm(100, "song", true);
    g.observe(true, "song", 110);
    g.observe(true, "song", 145);
    check("second pause callback cancels replay", !g.consume(true, "song", 180));
    g.arm(100, "song", false);
    g.observe(true, "song", 120);
    check(
        "a handoff pause cannot be resumed by ear insertion",
        !g.consume(true, "song", 150) && g.consume(false, "song", 170));
    g.arm(100, "song", true);
    g.observe(true, "song", 110);
    check("changed track cannot replay", !g.consume(true, "other", 200));
    g.arm(100, "song", true);
    g.observe(true, "song", 110);
    check("expired ticket does not replay", !g.consume(true, "song", 121000));
    r = new Rig();
    r.h.peer = null;
    r.h.manual();
    check("one-tap directly requests the route without a peer", r.changes == 1 && r.asks == 0);
    r = new Rig();
    r.reply = Handoff.Link.UNAVAILABLE;
    r.h.manual();
    check("manual action cannot second-guess a lost reply", r.changes == 0);
    r = new Rig();
    r.reply = Handoff.Link.NO_CONTACT;
    r.h.manual();
    check("manual tap can recover if the peer was never reached", r.changes == 1);
    r = new Rig();
    r.connected = true;
    r.ignorePause = true;
    r.h.release(r.address, v -> reply[0] = v);
    r.advance(2000);
    check(
        "unconfirmed old-player pause never disconnects headphones",
        r.changes == 0 && reply[0] == Handoff.Link.BUSY);
    r = new Rig();
    r.reply = Handoff.Link.OCCUPIED;
    r.h.opened();
    check(
        "opening uses only a read-only inspection",
        r.inspections == 1 && r.asks == 0 && r.changes == 0 && !r.h.busy);
    r = new Rig();
    r.connected = true;
    r.h.release(r.address, true, v -> reply[0] = v);
    check(
        "idle enquiry does not pause an active player",
        reply[0] == Handoff.Link.OCCUPIED && !r.mediaPaused && r.changes == 0);
    r = new Rig();
    r.async = true;
    r.h.opened();
    var staleOpen = r.pending;
    r.take();
    staleOpen.accept(Handoff.Link.READY);
    check(
        "actual new playback while checking idle gets a separate handoff",
        r.asks == 1 && r.inspections == 1 && r.changes == 0);
    r.pending.accept(Handoff.Link.YIELDED);
    r.connected = true;
    r.h.routeEvent();
    r.advance(2000);
    check(
        "A2DP broadcast settles handoff without waiting for another poll",
        r.confirmed && !r.h.busy && r.changes == 1);
    r = new Rig();
    r.h.opened();
    r.connected = true;
    r.h.routeEvent();
    r.connected = false;
    r.h.opened();
    check(
        "opening again during cooldown cannot reclaim the route",
        r.inspections == 1 && r.asks == 0 && r.changes == 1);
    r = new Rig();
    r.h.peer = null;
    r.h.opened();
    check("enabled dual phone setup requires a configured peer for startup", r.changes == 0);
    r = new Rig();
    r.h.quietUntil = r.now + 3500;
    r.take();
    r.take();
    r.advance(3499);
    check("rapid reverse playback waits through cooldown", r.asks == 0);
    r.advance(1);
    check("latest continuing playback makes a single request after cooldown", r.asks == 1);
    r = new Rig();
    r.h.quietUntil = r.now + 3500;
    r.take();
    r.playing = false;
    r.advance(3500);
    check("stopped playback drops the deferred claim", r.asks == 0);
    Rig oldPhone = new Rig(), newPhone = new Rig();
    oldPhone.connected = true;
    newPhone.h.peer =
        new Handoff.Link() {
          public void request(String mac, Consumer<Integer> reply) {
            oldPhone.h.release(mac, reply);
          }

          public void finish(boolean ok) {
            oldPhone.h.settled(ok);
          }

          public void close() {}
        };
    newPhone.take();
    check(
        "paired state machines wait for old route to release",
        oldPhone.mediaPaused && oldPhone.changes == 1 && newPhone.changes == 0);
    oldPhone.connected = false;
    oldPhone.h.routeEvent();
    newPhone.connected = true;
    newPhone.h.routeEvent();
    check(
        "paired state machines finish with one owner",
        !newPhone.h.busy && !oldPhone.h.busy && newPhone.changes == 1 && !oldPhone.h.yielded);

    byte[] rawCapture = frame("071901272002F78F03000000000000000000000000000000000000");
    byte[] compound = new byte[30];
    compound[0] = 16;
    compound[1] = 1;
    compound[2] = 9;
    System.arraycopy(rawCapture, 0, compound, 3, 27);
    check(
        "Apple advertisements may contain another element before proximity",
        Arrays.equals(rawCapture, Frame.proximity(compound)));
    check(
        "truncated compound advertisement is ignored",
        Frame.proximity(Arrays.copyOf(compound, 29)) == null);
    byte[] example = frame("00112233445566778899aabbccddeeff");
    check(
        "manual key accepts hex and base64",
        Arrays.equals(example, PodKeys.parse("00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF"))
            && Arrays.equals(example, PodKeys.parse(Base64.getEncoder().encodeToString(example))));
    boolean rejected = false;
    try {
      PodKeys.parse("AABB");
    } catch (IllegalArgumentException e) {
      rejected = true;
    }
    check("malformed key does not replace stored data", rejected);
    byte[] irk = frame("000102030405060708090a0b0c0d0e0f");
    check(
        "synthetic ah test vector matches only correct private address",
        PodKeys.identifies(irk, "41:23:45:0A:96:C0")
            && !PodKeys.identifies(irk, "41:23:45:0A:96:C1"));
    byte[] plain = new byte[16];
    plain[1] = (byte) 0xc6;
    plain[2] = (byte) 255;
    plain[3] = (byte) 255;
    System.arraycopy(PodKeys.block(example, plain, true), 0, rawCapture, 11, 16);
    int[] exact = PodKeys.exact(example, rawCapture, Frame.read(rawCapture));
    check(
        "encrypted right bud reports 70 and charging while other values are absent",
        exact[1] == 198 && exact[0] == 255 && exact[2] == 255);
    byte[] packet =
        frame(
            "0400040031000201001000001122330400040000112233445566770400100000112233445566778899aabbccddeeff");
    byte[] battery = frame("0400040004000304014e020002013f01000801ff0400");
    byte[] wear = frame("0400040006000001");
    byte[] mode = ListenMode.command(4);
    byte[] wire = new byte[packet.length + battery.length + wear.length + mode.length];
    int offset = 0;
    for (byte[] bytes : List.of(packet, battery, wear, mode)) {
      System.arraycopy(bytes, 0, wire, offset, bytes.length);
      offset += bytes.length;
    }
    boolean correct = true;
    for (int step = 1; step <= wire.length; step++) {
      Packets stream = new Packets();
      List<byte[]> out = new ArrayList<>();
      for (int i = 0; i < wire.length; i += step) {
        byte[] piece = Arrays.copyOfRange(wire, i, Math.min(wire.length, i + step));
        stream.feed(piece, piece.length, out::add);
      }
      correct &=
          out.size() == 4
              && Arrays.equals(out.get(0), packet)
              && Arrays.equals(out.get(1), battery)
              && Arrays.equals(out.get(2), wear)
              && Arrays.equals(out.get(3), mode);
    }
    check("key, battery, wear and mode survive every stream chunk size", correct);
    byte[][] keys = Packets.keys(packet);
    check(
        "distinct IRK and ENC entries survive an embedded frame header",
        Arrays.equals(keys[1], example) && keys[0][4] == 4);
    check(
        "in-ear report distinguishes one bud and invalid state",
        Packets.worn(wear) == 1 && Packets.worn(frame("040004000600ff00")) == -1);
    byte[] record =
        frame("02010605ff4c0010001eff4c00071901272002F78F03000000000000000000000000000000000000");
    byte[] ad = Frame.fromRecord(record);
    check(
        "duplicate Apple manufacturer structures preserve the Pro 3 reading",
        ad != null && Frame.read(ad).right == 70);
    check(
        "incomplete raw advertisement is rejected",
        Frame.fromRecord(Arrays.copyOf(record, record.length - 1)) == null);
    r = new Rig();
    r.connected = true;
    r.ignorePause = true;
    r.h.release(r.address, v -> reply[0] = v);
    r.ignorePause = false;
    r.h.pauseEvent();
    check("media pause callback releases before the timer tick", r.changes == 1);
    r.h.pauseEvent();
    r.advance(150);
    check("late pause callbacks do not issue a second release", r.changes == 1);
    byte[] publicOnly =
        Arrays.copyOf(frame("071901272002F78F03000000000000000000000000000000000000"), 11);
    check(
        "only explicitly truncated advertising reports accept a complete cleartext header",
        Frame.proximity(publicOnly) == null
            && Frame.read(Frame.proximity(publicOnly, true)).right == 70);
    byte[] missing = Arrays.copyOf(publicOnly, 8);
    check("incomplete cleartext is never decoded", Frame.proximity(missing, true) == null);
    byte[] shortAd = new byte[4 + publicOnly.length];
    shortAd[0] = 30;
    shortAd[1] = -1;
    shortAd[2] = 76;
    System.arraycopy(publicOnly, 0, shortAd, 4, publicOnly.length);
    check(
        "Android truncated AD structure still yields complete public fields",
        Frame.read(Frame.fromRecord(shortAd, true)).right == 70
            && Frame.fromRecord(shortAd) == null);
    check(
        "per-component settings labels including zero",
        Arrays.equals(DetailText.levels("左耳 80% 右耳 0％ 充电盒 97%"), new int[] {80, 0, 97, -1}));
    check(
        "aggregate is never attributed to unidentified components",
        Arrays.equals(DetailText.levels("电量 74%"), new int[] {-1, -1, -1, 74}));
    check(
        "English component percent excludes aggregate",
        Arrays.equals(DetailText.levels("Left earbud battery: 91%"), new int[] {91, -1, -1, -1}));
    check(
        "reject ambiguous repeated fields, unrelated and impossible values",
        Arrays.equals(
            DetailText.levels("Ringtone 13% 左耳 105% 右耳 10% 右耳 90%"), new int[] {-1, -1, -1, -1}));
    check(
        "do not actuate similar but distinct controls",
        DetailText.mode("降噪强度") == 0 && DetailText.mode("自适应") == 4);
    Rig recipient = new Rig();
    recipient.call = true;
    check(
        "offered route preserves calls",
        !recipient.h.receiveOffer(recipient.address) && recipient.asks == 0);
    recipient.call = false;
    recipient.alternate = true;
    check(
        "offer does not supersede another active output",
        !recipient.h.receiveOffer(recipient.address));
    recipient.alternate = false;
    check("offer must name the same headset", !recipient.h.receiveOffer("11:22:33:44:55:00"));
    recipient.reply = Handoff.Link.UNAVAILABLE;
    check(
        "authorized offer queued for normal handoff",
        recipient.h.receiveOffer(recipient.address) && recipient.changes == 0);
    recipient.advance(0);
    check(
        "lost return link never pulls headphones directly",
        recipient.asks == 1 && recipient.changes == 0);
    Rig origin = new Rig(), dest = new Rig();
    origin.connected = true;
    origin.h.peer =
        new Rig() {
          public void offer(String address, Consumer<Integer> cb) {
            cb.accept(dest.h.receiveOffer(address) ? READY : BUSY);
          }
        };
    dest.h.peer =
        new Rig() {
          public void request(String address, Consumer<Integer> callback) {
            origin.h.release(address, callback);
          }

          public void finish(boolean ok) {
            origin.h.settled(ok);
          }
        };
    origin.h.offer();
    check(
        "source-initiated offer preserves audio until target requests it",
        origin.connected && origin.changes == 0 && dest.changes == 0);
    dest.advance(0);
    check(
        "background target requests pause and disconnect on source",
        origin.mediaPaused && origin.changes == 1 && dest.changes == 0);
    origin.connected = false;
    origin.h.routeEvent();
    check("background target only connects after release", dest.changes == 1 && dest.h.busy);
    dest.connected = true;
    dest.h.routeEvent();
    check("source-initiated handoff confirmed end to end", !dest.h.busy && !origin.h.yielded);
    byte[] casePlain = frame("2920022ac7ce510b0000000001000000");
    byte[] encrypted = PodKeys.block(example, casePlain, true);
    byte[] casePacket = new byte[19];
    casePacket[0] = 7;
    casePacket[1] = 17;
    casePacket[2] = 6;
    System.arraycopy(encrypted, 0, casePacket, 3, 16);
    check("case advertisement does not masquerade as a pod", Frame.proximity(casePacket) == null);
    check(
        "encrypted case and both charging pods decoded without a pod address",
        Arrays.equals(
            new int[] {199, 206, 42},
            CaseFrame.decode(example, CaseFrame.fromManufacturer(casePacket))));
    check(
        "no key and wrong key never produce levels",
        CaseFrame.decode(null, encrypted) == null
            && CaseFrame.decode(new byte[16], encrypted) == null);
    check(
        "truncated case is rejected",
        CaseFrame.fromManufacturer(Arrays.copyOf(casePacket, 18)) == null);
    byte[] wrapped = new byte[30];
    System.arraycopy(frame("05ff4c00100016ff4c00"), 0, wrapped, 0, 10);
    System.arraycopy(casePacket, 0, wrapped, 10, 19);
    check(
        "second Apple AD entry can hold a case",
        Arrays.equals(encrypted, CaseFrame.fromRecord(wrapped)));
    for (int i = 0; i < 19; i++)
      if (CaseFrame.fromRecord(Arrays.copyOf(wrapped, 10 + i)) != null) throw new AssertionError();
    check("all incomplete case boundaries are ignored", true);
    casePlain[6] = 0x5a;
    casePlain[7] = (byte) 0x86;
    casePlain[15] = (byte) 0xfe;
    casePlain[3] = (byte) 0xbd;
    casePlain[4] = casePlain[5] = (byte) 0xff;
    check(
        "counter rolls over, case charges and both pods are absent",
        Arrays.equals(
            new int[] {255, 255, 189},
            CaseFrame.decode(example, PodKeys.block(example, casePlain, true))));
    casePlain[3] = 101;
    check(
        "impossible case percentage rejected",
        CaseFrame.decode(example, PodKeys.block(example, casePlain, true)) == null);
    casePlain[3] = 60;
    casePlain[6] = 0;
    check(
        "unknown case layout rejected",
        CaseFrame.decode(example, PodKeys.block(example, casePlain, true)) == null);
    ModeIntent selected = new ModeIntent();
    selected.choose(2, 1000);
    selected.choose(4, 1100);
    check(
        "only latest tap survives handshake and is consumed once",
        selected.pop(1500) == 4 && selected.pop(1600) == 0);
    selected.choose(3, 2000);
    check("stale commands cannot run on a late connection", selected.pop(17000) == 0);
    selected.choose(2, 18000);
    selected.clear();
    check("headset detach clears pending mode", selected.pop(18100) == 0);
    var buffer = new java.io.ByteArrayOutputStream();
    PeerWire sender = new PeerWire(java.io.InputStream.nullInputStream(), buffer);
    var messages = new ArrayList<PeerWire.Message>();
    for (int op = 1; op <= 7; op++) {
      PeerWire.Message m =
          new PeerWire.Message(
              op, 1000 + op, "11:22:33:44:55:66", op == 4 ? 6 : op == 5 ? 1 : op == 7 ? 7 : 0);
      messages.add(m);
      sender.send(m);
    }
    check("bounded wire frames contain no audio or keys", buffer.size() == 16 * 7);
    var wireReader =
        new PeerWire(
            new java.io.ByteArrayInputStream(buffer.toByteArray()),
            java.io.OutputStream.nullOutputStream());
    for (var m : messages) if (!wireReader.read().equals(m)) throw new AssertionError(m);
    check("duplex requests, acknowledgements and diagnostics survive framing", true);
    for (int i = 0; i < 16; i++) {
      var partial =
          new PeerWire(
              new java.io.ByteArrayInputStream(buffer.toByteArray(), 0, i),
              java.io.OutputStream.nullOutputStream());
      try {
        partial.read();
        throw new AssertionError("truncation");
      } catch (java.io.EOFException expected) {
      }
    }
    check("broken frames never dispatch a partial handoff", true);
    for (var bad :
        new PeerWire.Message[] {
          new PeerWire.Message(99, 1, r.address, 0),
          new PeerWire.Message(5, 2, r.address, 4),
          new PeerWire.Message(1, 0, r.address, 0),
          new PeerWire.Message(4, 11, r.address, 0)
        }) {
      try {
        sender.send(bad);
        throw new AssertionError("invalid command");
      } catch (java.io.IOException expected) {
      }
    }
    check("unknown opcode, zero id and invalid receipts rejected", true);
    r = new Rig();
    r.reply = Handoff.Link.YIELDED;
    r.take();
    r.advance(2500);
    check("slow old profile release retries the local connect only", r.asks == 1 && r.changes == 2);
    r.connected = true;
    r.h.routeEvent();
    r.advance(11000);
    check(
        "local retry is still confirmed exactly once", r.confirmed && !r.h.busy && r.changes == 2);
    r = new Rig();
    r.reply = Handoff.Link.YIELDED;
    r.take();
    r.playing = false;
    r.advance(2600);
    check("stopped playback cannot retry connection", r.changes == 1);
    r = new Rig();
    r.reply = Handoff.Link.YIELDED;
    r.take();
    r.call = true;
    r.advance(2600);
    check("calls suppress local retries", r.changes == 1);
    r = new Rig();
    r.playing = false;
    r.take();
    check("a stale initial callback cannot start a handoff", r.asks == 0);
    r = new Rig();
    r.dual = false;
    r.h.peer = null;
    r.take();
    r.h.appeared(false);
    check("opt out disables solo playback and presence connection", r.changes == 0);
    r.background = true;
    r.take();
    r.take();
    r.h.appeared(false);
    check(
        "solo media requests exactly one direct connection without opening UI",
        r.changes == 1 && r.asks == 0 && r.h.busy);
    r.connected = true;
    r.h.routeEvent();
    check("single phone verifies actual A2DP connection", !r.h.busy && r.note.contains("已连接"));
    r = new Rig();
    r.dual = false;
    r.background = true;
    r.playing = false;
    r.h.appeared(false);
    r.advance(11000);
    r.h.appeared(false);
    check(
        "single phone presence timeout is quiet and debounced",
        r.changes == 1 && !r.manual && !r.h.busy);
    r.advance(600000);
    check("idle does not retry on a timer", r.changes == 1 && r.queue.isEmpty());
    r.h.appeared(false);
    check("later appearance can reconnect", r.changes == 2);
    r = new Rig();
    r.background = true;
    r.h.appeared(false);
    check("previous non-owner stays passive", r.inspections == 0 && r.asks == 0 && r.changes == 0);
    r.reply = Handoff.Link.OCCUPIED;
    r.h.appeared(true);
    check(
        "passive check cannot evict even an idle connected peer",
        r.inspections == 1 && r.asks == 0 && r.changes == 0);
    r.advance(31000);
    r.reply = Handoff.Link.NO_CONTACT;
    r.h.appeared(true);
    check("offline peer blocks passive claims", r.inspections == 2 && r.changes == 0);
    r.advance(31000);
    r.reply = Handoff.Link.READY;
    r.h.appeared(true);
    check(
        "previous owner may reconnect after a read-only peer check",
        r.inspections == 3 && r.asks == 0 && r.changes == 1);
    for (int state = 0; state < 6; state++) {
      r = new Rig();
      r.dual = false;
      r.background = true;
      r.call = state == 0;
      r.alternate = state == 1;
      r.allow = state != 2;
      r.ready = state != 3;
      r.connected = state == 4;
      r.changing = state == 5;
      r.h.appeared(false);
      r.take();
      check("solo route guard " + state, r.changes == 0 && r.asks == 0);
    }
    r = new Rig();
    r.background = true;
    r.async = true;
    r.h.appeared(true);
    r.call = true;
    r.pending.accept(Handoff.Link.READY);
    check("call during passive status check keeps current output", r.changes == 0);
    r = new Rig();
    r.background = true;
    r.async = true;
    r.h.appeared(true);
    r.h.close();
    r.pending.accept(Handoff.Link.READY);
    check("stop cancels in-flight passive response", r.changes == 0);
    r = new Rig();
    r.background = true;
    r.reply = Handoff.Link.NO_CONTACT;
    r.take();
    check("dual auto playback requires a peer answer", r.changes == 0 && r.asks == 1 && !r.manual);
    r.advance(30000);
    check("no repeated fallback after timeout", r.changes == 0 && !r.h.busy && r.queue.isEmpty());
    for (int refusal :
        new int[] {
          Handoff.Link.UNAVAILABLE,
          Handoff.Link.BUSY,
          Handoff.Link.MANUAL,
          Handoff.Link.WRONG_DEVICE,
          Handoff.Link.OCCUPIED
        }) {
      r = new Rig();
      r.background = true;
      r.reply = refusal;
      r.take();
      check(
          "refusal or sent-but-unknown prevents automatic direct fallback " + refusal,
          r.changes == 0);
    }
    r = new Rig();
    r.background = true;
    r.async = true;
    r.take();
    r.playing = false;
    r.pending.accept(Handoff.Link.NO_CONTACT);
    check("no late offline connection after playback stops", r.changes == 0);
    r = new Rig();
    r.background = true;
    r.async = true;
    r.take();
    r.background = false;
    r.pending.accept(Handoff.Link.NO_CONTACT);
    check("switching off auto-connect cancels direct fallback", r.changes == 0);
    r = new Rig();
    r.background = true;
    r.async = true;
    r.h.appeared(true);
    var earlier = r.pending;
    r.take();
    r.pending.accept(Handoff.Link.BUSY);
    r.advance(5000);
    earlier.accept(Handoff.Link.READY);
    check("stale presence status cannot override a newer media request", r.changes == 0);
    r = new Rig();
    r.background = true;
    r.dual = false;
    // 120 playback starts, e.g. scrolling through 10 min of videos while the case is closed.
    for (int i = 0; i < 120; i++) {
      r.take();
      r.advance(5000);
    }
    check("120 rapid play events with no headset bound the request count", r.changes == 4);
    r.h.heardHeadset(false, () -> true);
    check("fresh headset signal can bypass failed playback backoff", r.changes == 5);
    r.advance(11000);
    r.h.manual();
    check("manual notification action bypasses automatic pacing", r.changes == 6);
    r = new Rig();
    r.background = true;
    r.h.heardHeadset(false, () -> true);
    check(
        "active playback on a non-owner requests a normal handoff",
        r.asks == 1 && r.inspections == 0);
    r = new Rig();
    r.background = true;
    r.connected = true;
    r.playing = false;
    r.h.release(r.address, v -> reply[0] = v);
    r.connected = false;
    r.h.routeEvent();
    r.advance(10000);
    r.h.heardHeadset(true, () -> false);
    check(
        "old phone never reclaims while awaiting a receipt", r.changes == 1 && r.inspections == 0);

    r = new Rig();
    r.connected = true;
    r.ignorePause = true;
    boolean[] live = {true};
    reply[0] = 0;
    r.h.release(r.address, false, () -> live[0], v -> reply[0] = v);
    live[0] = false;
    r.ignorePause = false;
    r.h.pauseEvent();
    check(
        "peer lost during pause keeps both the route and original media",
        !r.mediaPaused && r.changes == 0 && reply[0] == Handoff.Link.BUSY);
    r = new Rig();
    r.connected = true;
    r.h.release(r.address, false, () -> false, v -> reply[0] = v);
    check(
        "queued request from a dead peer cannot release audio",
        !r.mediaPaused && r.changes == 0 && reply[0] == Handoff.Link.BUSY);
    // Regression cases for the API 37 handoff.
    r = new Rig();
    r.connected = r.hfpUp = r.classicUp = true;
    r.playing = false;
    reply[0] = 0;
    r.h.release(r.address, v -> reply[0] = v);
    r.connected = false;
    r.h.routeEvent();
    r.advance(900);
    check("A2DP down alone cannot release a live hands-free route", reply[0] == 0);
    r.hfpUp = false;
    r.h.routeEvent();
    r.advance(60);
    check("profile release waits briefly for the classic transport", reply[0] == 0);
    r.classicUp = false;
    r.h.routeEvent();
    check(
        "ACL down dispatches a single immediate grant",
        reply[0] == Handoff.Link.YIELDED && r.changes == 1);
    r.playing = true;
    r.advance(2000);
    r.take();
    check("old owner cannot reclaim while receipt is outstanding", r.asks == 0);
    r.h.uncertain();
    r.advance(90_000);
    check(
        "lost receipt retires the ticket without taking ownership", !r.h.yielded && r.changes == 1);
    r.take();
    check("new playback can recover after a lost receipt", r.asks == 1);
    r = new Rig();
    r.connected = r.classicUp = true;
    r.playing = false;
    reply[0] = 0;
    r.h.release(r.address, v -> reply[0] = v);
    r.connected = false;
    r.h.routeEvent();
    r.advance(449);
    check("an unrelated ACL gets a bounded grace period", reply[0] == 0);
    r.advance(1);
    check("residual ACL does not stall both phones", reply[0] == Handoff.Link.YIELDED);
    r = new Rig();
    r.connected = r.hfpUp = true;
    r.playing = false;
    reply[0] = 0;
    r.h.release(r.address, v -> reply[0] = v);
    r.connected = false;
    r.advance(9000);
    check(
        "a stuck HFP connection never becomes a successful grant",
        reply[0] == Handoff.Link.MANUAL && !r.h.yielded);
    r = new Rig();
    r.connected = true;
    r.playing = false;
    r.h.allowIdle = () -> false;
    r.h.release(r.address, true, v -> reply[0] = v);
    check(
        "disabled idle transfer keeps a paused owner",
        reply[0] == Handoff.Link.OCCUPIED && r.changes == 0);
    r = new Rig();
    r.changing = true;
    r.take();
    check("no claim while Android is connecting", r.asks == 0);
    r = new Rig();
    r.hfpUp = true;
    r.h.release(r.address, v -> reply[0] = v);
    check("HFP-only owner does not advertise the headset as free", reply[0] == Handoff.Link.BUSY);
    r = new Rig();
    r.connected = true;
    r.alternate = true;
    r.h.release(r.address, v -> reply[0] = v);
    check(
        "other audio outputs cannot be paused by the remote phone",
        r.changes == 0 && !r.mediaPaused);

    for (int code :
        new int[] {Handoff.Link.NO_CONTACT, Handoff.Link.UNAVAILABLE, Handoff.Link.MANUAL}) {
      r = new Rig();
      r.online = true;
      r.background = true;
      r.reply = code;
      for (int i = 0; i < 120; i++) {
        r.take();
        r.advance(5000);
      }
      check(
          "dual backoff even with a live control channel " + code,
          r.asks == 4 && r.changes == 0 && r.queue.isEmpty());
      r.h.remoteState(PeerWire.CONNECTED);
      r.take();
      check("a newly confirmed remote owner lifts failed-attempt backoff " + code, r.asks == 5);
      r.advance(3000);
      r.h.remoteState(PeerWire.CONNECTED | PeerWire.PLAYING);
      r.take();
      check("same owner updates do not reset backoff " + code, r.asks == 5);
    }
    r = new Rig();
    r.reply = Handoff.Link.READY;
    r.online = true;
    for (int i = 0; i < 120; i++) {
      r.take();
      r.advance(5000);
    }
    check(
        "dual mode with both earbuds in the case cannot loop on video changes",
        r.changes == 4 && r.asks == 4);

    idleCases();
    release070();
    final Rig device = new Rig();
    int[] starts = {0};
    PlaybackGate gate = new PlaybackGate(device.h.main, () -> device.playing, () -> starts[0]++);
    gate.start();
    device.advance(200);
    device.playing = false;
    gate.changed();
    device.advance(500);
    check("short media bursts never claim the route", starts[0] == 0);
    device.playing = true;
    gate.start();
    device.advance(150);
    gate.start();
    device.advance(250);
    gate.start();
    device.advance(1500);
    check("session and mixer make one request for continuous media", starts[0] == 1);
    device.playing = false;
    gate.changed();
    device.playing = true;
    gate.start();
    device.advance(340);
    check("a later genuine play event is accepted", starts[0] == 2);
    device.playing = false;
    gate.changed();
    device.playing = true;
    gate.start();
    gate.close();
    device.advance(700);
    check("stopped monitor invalidates a queued media event", starts[0] == 2);

    int warm = PeerWire.KEEP_READY;
    int activeFlags = PeerWire.CONNECTED | PeerWire.PLAYING;
    check(
        "both peers must enable warm standby",
        !PeerWire.warm(activeFlags, warm) && !PeerWire.warm(warm, activeFlags));
    check(
        "unknown peer, silence and calls alone do not keep a link",
        !PeerWire.warm(warm | activeFlags, -1)
            && !PeerWire.warm(warm, warm | PeerWire.CONNECTED)
            && !PeerWire.warm(warm | PeerWire.CALL, warm));
    check(
        "warm link works in either direction",
        PeerWire.warm(warm | activeFlags, warm) && PeerWire.warm(warm, warm | activeFlags));
    var bytes = new java.io.ByteArrayOutputStream();
    new PeerWire(java.io.InputStream.nullInputStream(), bytes)
        .send(new PeerWire.Message(PeerWire.STATE, 1, device.address, PeerWire.FLAGS));
    var state =
        new PeerWire(
                new java.io.ByteArrayInputStream(bytes.toByteArray()),
                java.io.OutputStream.nullOutputStream())
            .read();
    check(
        "16-byte push state conveys flags but no media data",
        bytes.size() == 16 && state.value() == PeerWire.FLAGS && state.type() == PeerWire.STATE);
    for (int flags : new int[] {-1, 128, 255}) {
      try {
        new PeerWire.Message(PeerWire.STATE, 1, device.address, flags).validate();
        throw new AssertionError("unassigned state bit");
      } catch (java.io.IOException expected) {
      }
    }
    check("unassigned route flags rejected", true);

    check(
        "Traditional Chinese detail fields",
        Arrays.equals(DetailText.levels("左耳機電量 0% 右耳機 86% 充電盒 99%"), new int[] {0, 86, 99, -1}));
    check(
        "Japanese detail fields",
        Arrays.equals(
            DetailText.levels("左イヤホン 30％ 右イヤホン 20％ 充電ケース 10％"), new int[] {30, 20, 10, -1}));
    check(
        "Korean detail fields",
        Arrays.equals(
            DetailText.levels("왼쪽 이어버드 12% 오른쪽 이어버드 89% 충전 케이스 100%"),
            new int[] {12, 89, 100, -1}));
    check(
        "Multilingual system listening labels",
        DetailText.mode("主動降噪") == 2
            && DetailText.mode("外部音取り込み") == 3
            && DetailText.mode("적응형 오디오") == 4
            && DetailText.mode("노이즈 캔슬링 강도") == 0);
    System.out.println(count + " checks passed");
  }

  static void release070() {
    int owner = PeerWire.CONNECTED | PeerWire.MANAGED;
    Rig tail = new Rig();
    tail.hfpUp = true;
    tail.take();
    check("no page during HFP tail", tail.asks == 0 && tail.changes == 0);
    tail.hfpUp = false;
    tail.h.routeEvent();
    tail.advance(250);
    check(
        "HFP disconnect resumes pending playback exactly once",
        tail.asks == 1 && tail.changes == 1);
    Rig r = new Rig();
    r.h.protectPlayback = () -> true;
    r.h.remoteState(owner | PeerWire.PLAYING);
    r.reply = Handoff.Link.LISTENING;
    r.take();
    check(
        "protected play inspects, never pauses a playing owner",
        r.inspections == 1 && r.asks == 0 && r.changes == 0);
    r.reply = Handoff.Link.IDLE_OWNER;
    r.h.remoteState(owner);
    r.advance(1000);
    check(
        "owner stops, recheck once then use IDLE, never TAKE",
        r.inspections == 2 && r.idleRequests == 1 && r.asks == 0 && r.changes == 1);
    for (int k = 0; k < 5; k++) {
      Rig x = new Rig();
      x.h.protectPlayback = () -> true;
      x.reply = Handoff.Link.LISTENING;
      x.h.remoteState(owner | PeerWire.PLAYING);
      x.take();
      switch (k) {
        case 0 -> x.h.playbackStopped();
        case 1 -> x.advance(21000);
        case 2 -> x.alternate = true;
        case 3 -> x.h.close();
        case 4 -> x.playing = false;
      }
      x.reply = Handoff.Link.IDLE_OWNER;
      x.h.remoteState(owner);
      x.advance(22000);
      check(
          "protected play cancellation " + k, x.changes == 0 && x.idleRequests == 0 && x.asks == 0);
    }
    r = new Rig();
    r.h.protectPlayback = () -> true;
    r.reply = Handoff.Link.IDLE_OWNER;
    r.idleReply = Handoff.Link.OCCUPIED;
    r.take();
    r.advance(23000);
    check(
        "protected automatic rejection never escalates",
        r.asks == 0 && r.idleRequests == 1 && r.changes == 0);
    r.h.manual();
    check("manual claim still explicit with protection enabled", r.asks == 1);
    r = new Rig();
    r.h.protectPlayback = () -> true;
    r.async = true;
    r.take();
    r.take();
    r.h.playbackStopped();
    r.pending.accept(Handoff.Link.READY);
    check("cancelled priority check cannot connect", r.inspections == 1 && r.changes == 0);
    for (int k = 0; k < 5; k++) {
      Rig x = new Rig();
      x.online = true;
      x.h.remoteState(owner | PeerWire.BUSY_FLAG);
      x.reply = Handoff.Link.DEFERRED;
      x.take();
      switch (k) {
        case 1 -> x.h.playbackStopped();
        case 2 -> x.online = false;
        case 3 -> x.h.remoteState(owner | PeerWire.CALL);
        case 4 -> x.h.close();
      }
      x.advance(1349);
      check("no immediate busy loop " + k, x.inspections == 0);
      x.advance(10000);
      check(
          "one live preflight recheck, never replay sent TAKE " + k,
          x.inspections == (k == 0 ? 1 : 0) && x.asks == 1 && x.changes == 0);
    }
    r = new Rig();
    r.reply = Handoff.Link.YIELDED;
    r.take();
    r.classicUp = true;
    r.advance(2600);
    check("classic link in progress suppresses local connect retry", r.changes == 1);
    r = new Rig();
    r.reply = Handoff.Link.YIELDED;
    r.take();
    r.hfpUp = true;
    r.advance(2600);
    check("hands-free in progress suppresses local connect retry", r.changes == 1);
    r = new Rig();
    r.connected = true;
    r.playing = true;
    r.h.mediaActive = () -> true;
    int[] result = {-1};
    r.h.release(r.address, v -> result[0] = v);
    r.advance(2100);
    check(
        "a second active session prevents forced disconnection",
        r.changes == 0 && result[0] == Handoff.Link.BUSY);
    r = new Rig();
    List<Integer> events = new ArrayList<>();
    WearDebounce wear = new WearDebounce(r.h.main, events::add);
    wear.accept(2);
    wear.accept(1);
    r.advance(110);
    wear.accept(2);
    r.advance(500);
    check("direct wear transient rejected", events.equals(List.of(2)));
    wear.accept(1);
    wear.accept(1);
    r.advance(220);
    check("one stable direct removal needs no second packet", events.equals(List.of(2, 1)));
    wear.accept(2);
    r.advance(349);
    check("reinsertion does not resume early", events.size() == 2);
    r.advance(1);
    check("stable direct insertion produces one event", events.equals(List.of(2, 1, 2)));
    wear.accept(0);
    wear.reset();
    r.advance(300);
    check("pending removal cancelled on detach", events.size() == 3);
    wear.accept(-1);
    wear.accept(3);
    check("invalid worn counts ignored", events.size() == 3);
    wear.accept(0);
    check("new session takes a baseline", events.equals(List.of(2, 1, 2, 0)));
  }

  static void idleCases() {
    int owner = PeerWire.MANAGED | PeerWire.CONNECTED;
    check(
        "idle with audio fallback and no listener permission",
        PeerWire.inspection(owner) == Handoff.Link.IDLE_OWNER);
    check(
        "idle with listener permission",
        PeerWire.inspection(owner | PeerWire.MEDIA_ACCESS) == Handoff.Link.IDLE_OWNER);
    check(
        "a call outranks playback",
        PeerWire.inspection(owner | PeerWire.CALL | PeerWire.PLAYING) == Handoff.Link.IN_CALL);
    check(
        "playing cannot be classified idle",
        PeerWire.inspection(owner | PeerWire.PLAYING) == Handoff.Link.LISTENING);
    check(
        "unmanaged connected owner never idle",
        PeerWire.inspection(PeerWire.CONNECTED) == Handoff.Link.OCCUPIED);
    check("unknown is never free", PeerWire.inspection(-1) == Handoff.Link.UNAVAILABLE);
    check("HFP transition is busy", PeerWire.inspection(PeerWire.BUSY_FLAG) == Handoff.Link.BUSY);
    check("unattached known route", PeerWire.inspection(PeerWire.MANAGED) == Handoff.Link.READY);
    for (int code :
        new int[] {
          Handoff.Link.IN_CALL,
          Handoff.Link.LISTENING,
          Handoff.Link.UNAVAILABLE,
          Handoff.Link.OCCUPIED,
          Handoff.Link.NO_CONTACT,
          Handoff.Link.WRONG_DEVICE
        }) {
      Rig x = new Rig();
      x.reply = code;
      x.h.opened();
      x.advance(12000);
      check(
          "non-idle snapshots preserve the other phone " + code,
          x.asks == 0 && x.idleRequests == 0 && x.changes == 0 && !x.note.contains("未确认空闲"));
    }
    Rig r = new Rig();
    r.reply = Handoff.Link.IDLE_OWNER;
    r.h.opened();
    check(
        "foreground open requests only IDLE", r.idleRequests == 1 && r.asks == 0 && r.changes == 1);
    r.connected = true;
    r.h.routeEvent();
    check("IDLE uses the normal receipt", r.confirmed && !r.h.busy);
    r = new Rig();
    r.reply = Handoff.Link.IDLE_OWNER;
    r.h.allowIdle = () -> false;
    r.h.opened();
    check("requester can opt out", r.idleRequests == 0 && r.changes == 0);
    r = new Rig();
    r.reply = Handoff.Link.IDLE_OWNER;
    r.idleReply = Handoff.Link.OCCUPIED;
    r.h.opened();
    check(
        "legacy refusal never downgrades to a forced TAKE",
        r.asks == 0 && r.changes == 0 && !r.h.busy);
    r = new Rig();
    r.reply = Handoff.Link.BUSY;
    r.h.opened();
    r.advance(949);
    check("cold proxy gets one delayed read", r.inspections == 1 && r.asks == 0);
    r.advance(30000);
    check(
        "busy proxy cannot make a poll loop",
        r.inspections == 2 && r.changes == 0 && r.queue.isEmpty());
    r = new Rig();
    r.reply = Handoff.Link.BUSY;
    r.h.opened();
    r.reply = Handoff.Link.READY;
    r.advance(960);
    check("transient busy followed by confirmed free", r.changes == 1 && r.inspections == 2);
    r = new Rig();
    r.reply = Handoff.Link.BUSY;
    r.h.opened();
    r.h.inForeground = () -> false;
    r.advance(2000);
    check("leaving the screen cancels deferred check", r.inspections == 1 && r.changes == 0);
    r = new Rig();
    r.async = true;
    r.h.opened();
    r.pending.accept(Handoff.Link.IDLE_OWNER);
    r.h.inForeground = () -> false;
    r.pending.accept(Handoff.Link.YIELDED);
    check(
        "background requester returns negative receipt after a grant",
        !r.confirmed && r.changes == 0 && !r.h.busy);
    for (int i = 0; i < 9; i++) {
      Rig o = new Rig();
      o.connected = true;
      o.playing = false;
      int[] answer = {0};
      boolean[] live = {true};
      o.h.release(o.address, true, () -> live[0], v -> answer[0] = v);
      o.advance(1199);
      check(
          "silence interval blocks early release " + i,
          answer[0] == 0 && o.changes == 0 && !o.mediaPaused);
      switch (i) {
        case 0 -> o.playing = true;
        case 1 -> o.call = true;
        case 2 -> live[0] = false;
        case 3 -> o.alternate = true;
        case 4 -> o.dual = false;
        case 5 -> o.allow = false;
        case 6 -> o.h.mediaActive = () -> true;
        case 7 -> {
          o.playing = true;
          o.h.conditionsChanged();
          o.playing = false;
        }
        case 8 -> o.h.allowIdle = () -> false;
      }
      o.advance(501);
      check(
          "silence invalidated safely " + i,
          answer[0] == Handoff.Link.OCCUPIED && o.changes == 0 && !o.mediaPaused && !o.h.busy);
    }
    Rig old = new Rig();
    old.connected = old.hfpUp = true;
    old.playing = false;
    int[] answer = {0};
    old.h.release(old.address, true, v -> answer[0] = v);
    old.advance(1200);
    check(
        "stable owner disconnects without a media key",
        old.changes == 1 && !old.mediaPaused && answer[0] == 0);
    old.connected = false;
    old.h.routeEvent();
    check("IDLE waits for HFP", answer[0] == 0);
    old.hfpUp = false;
    old.h.routeEvent();
    check(
        "owner acknowledges after profiles clear",
        answer[0] == Handoff.Link.YIELDED && old.h.yielded);
    old.h.settled(true);
    old.advance(4000);
    old.h.opened();
    check("no reverse passive transfer shortly after handoff", old.inspections == 0);
    for (int i = 0; i < 4; i++) {
      Rig x = new Rig();
      x.h.remoteState(PeerWire.CALL | owner);
      x.reply = Handoff.Link.DEFERRED;
      x.take();
      if (i == 1) x.playing = false;
      if (i == 2) x.advance(21_000);
      if (i == 3) x.h.playbackStopped();
      x.reply = Handoff.Link.YIELDED;
      x.h.remoteState(owner);
      x.h.remoteState(owner | PeerWire.KEEP_READY);
      x.advance(1000);
      check(
          "preflight retry remains scoped to current playback " + i,
          x.asks == (i == 0 ? 2 : 1) && x.changes == (i == 0 ? 1 : 0));
    }
    Rig during = new Rig();
    during.async = true;
    during.h.remoteState(owner);
    during.h.opened();
    during.pending.accept(Handoff.Link.IDLE_OWNER);
    during.take();
    during.pending.accept(Handoff.Link.OCCUPIED);
    during.advance(805);
    check(
        "a new play during a declined idle check gets its own claim",
        during.asks == 1 && during.idleRequests == 1);
    Rig localCall = new Rig();
    localCall.call = true;
    localCall.take();
    localCall.call = false;
    localCall.h.conditionsChanged();
    localCall.advance(250);
    check(
        "local call ending starts a single handshake even with a sleeping channel",
        localCall.asks == 1);
    Rig p = new Rig();
    p.reply = Handoff.Link.BUSY;
    p.take();
    p.h.remoteState(owner);
    p.advance(5000);
    check("actual BUSY reply does not replay TAKE", p.asks == 1 && p.changes == 0);
  }
}
