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
    boolean async, confirmed, ignorePause;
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
            () -> true);

    Rig() {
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
      return !connected;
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

    public void requestIdle(String mac, Consumer<Integer> done) {
      request(mac, done);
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
    check("manual attempt can recover when peer unavailable", r.changes == 1);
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
    check("opening the app honours peer playback", r.asks == 1 && r.changes == 0 && !r.h.busy);
    r = new Rig();
    r.connected = true;
    r.h.release(r.address, true, v -> reply[0] = v);
    check(
        "idle enquiry does not pause an active player",
        reply[0] == Handoff.Link.OCCUPIED && !r.mediaPaused && r.changes == 0);
    r = new Rig();
    r.async = true;
    r.h.opened();
    r.take();
    r.pending.accept(Handoff.Link.OCCUPIED);
    check(
        "actual new playback while checking idle gets a separate handoff",
        r.asks == 2 && r.changes == 0);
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
    check("opening again during cooldown cannot reclaim the route", r.asks == 1 && r.changes == 1);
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
    System.out.println(count + " checks passed");
  }
}
