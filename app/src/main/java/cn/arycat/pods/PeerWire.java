// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import java.io.*;
import java.util.Locale;

/**
 * Fixed-size, full duplex. Each request and its final receipt use the same id on the same stream.
 */
final class PeerWire {
  static final int TAKE = 1, IDLE = 2, OFFER = 3, REPLY = 4, RECEIPT = 5, CHECK = 6, STATUS = 7;
  private static final int MAGIC = 0x504C0501;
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
          || type > STATUS
          || id == 0
          || value < 0
          || value > 255
          || (type == REPLY && (value < Handoff.Link.READY || value > Handoff.Link.OCCUPIED))
          || (type == RECEIPT && value > 1)
          || (type == STATUS && value > 15)
          || (type != REPLY && type != RECEIPT && type != STATUS && value != 0))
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
