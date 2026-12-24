// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import java.io.*;
import java.util.Locale;

/**
 * Fixed-size, full duplex. Each request and its final receipt use the same id on the same stream.
 */
final class PeerWire {
  static final int TAKE = 1,
      IDLE = 2,
      OFFER = 3,
      REPLY = 4,
      RECEIPT = 5,
      CHECK = 6,
      STATUS = 7,
      STATE = 8;
  // The phone-to-phone state frame carries flags only. It can never authorize a release.
  static final int MANAGED = 1,
      MEDIA_ACCESS = 2,
      CONNECTED = 4,
      BUSY_FLAG = 8,
      PLAYING = 16,
      CALL = 32,
      KEEP_READY = 64;
  static final int FLAGS =
      MANAGED | MEDIA_ACCESS | CONNECTED | BUSY_FLAG | PLAYING | CALL | KEEP_READY;

  static int inspection(int mask) {
    if (mask < 0 || (mask & ~FLAGS) != 0) return Handoff.Link.UNAVAILABLE;
    if ((mask & CALL) != 0) return Handoff.Link.IN_CALL;
    if ((mask & BUSY_FLAG) != 0) return Handoff.Link.BUSY;
    if ((mask & PLAYING) != 0) return Handoff.Link.LISTENING;
    if ((mask & CONNECTED) == 0) return Handoff.Link.READY;
    return (mask & MANAGED) == 0 ? Handoff.Link.OCCUPIED : Handoff.Link.IDLE_OWNER;
  }

  static boolean listening(int mask) {
    return mask >= 0 && (mask & (CONNECTED | PLAYING)) == (CONNECTED | PLAYING);
  }

  static boolean warm(int local, int remote) {
    return local >= 0
        && remote >= 0
        && (local & remote & KEEP_READY) != 0
        && (listening(local) || listening(remote));
  }

  private static final int MAGIC = 0x504C0600;
  final DataInputStream in;
  final DataOutputStream out;

  PeerWire(InputStream input, OutputStream output) {
    in = new DataInputStream(input);
    out = new DataOutputStream(output);
  }

  // Each endpoint independently picks the same winner when both phones dial at once.
  long hello(boolean dialed, long id) throws IOException {
    out.writeInt(MAGIC);
    out.writeLong(dialed ? id : 0);
    out.flush();
    if (in.readInt() != MAGIC) throw new IOException("protocol");
    long other = in.readLong();
    if (dialed ? other != 0 || id == 0 : other == 0) throw new IOException("direction");
    return dialed ? id : other;
  }

  record Message(int type, long id, String address, int value) {
    void validate() throws IOException {
      if (type < TAKE
          || type > STATE
          || id <= 0
          || value < 0
          || value > 255
          || (type == REPLY && (value < Handoff.Link.READY || value > Handoff.Link.OCCUPIED))
          || (type == RECEIPT && value > 1)
          || ((type == STATUS || type == STATE) && (value & ~FLAGS) != 0)
          || (type != REPLY && type != RECEIPT && type != STATUS && type != STATE && value != 0))
        throw new IOException("invalid frame");
    }
  }

  synchronized void send(Message m) throws IOException {
    m.validate();
    if (!m.address.matches("(?i)([a-f0-9]{2}:){5}[a-f0-9]{2}")) throw new IOException("address");
    out.writeByte(m.type);
    out.writeLong(m.id);
    for (String part : m.address.split(":")) out.writeByte(Integer.parseInt(part, 16));
    out.writeByte(m.value);
    out.flush();
  }

  Message read() throws IOException {
    int type = in.readUnsignedByte();
    long id = in.readLong();
    StringBuilder mac = new StringBuilder();
    for (int i = 0; i < 6; i++) {
      if (i != 0) mac.append(':');
      mac.append(String.format(Locale.ROOT, "%02X", in.readUnsignedByte()));
    }
    Message m = new Message(type, id, mac.toString(), in.readUnsignedByte());
    m.validate();
    return m;
  }
}
