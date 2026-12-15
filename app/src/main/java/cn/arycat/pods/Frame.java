// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

final class Frame {
  final int left, right, box, worn, chargeMask;

  private Frame(int left, int right, int box, int worn, int chargeMask) {
    this.chargeMask = chargeMask;
    this.left = left;
    this.right = right;
    this.box = box;
    this.worn = worn;
  }

  static byte[] proximity(byte[] data) {
    return proximity(data, false);
  }

  static byte[] proximity(byte[] data, boolean truncated) {
    if (data == null) return null;
    for (int i = 0; i + 2 <= data.length; ) {
      int len = data[i + 1] & 255, end = i + 2 + len;
      if (end > data.length) {
        if (truncated
            && len == 25
            && data.length - i >= 11
            && data[i] == 7
            && data[i + 2] == 1
            && data[i + 3] == 0x27
            && data[i + 4] == 0x20) return java.util.Arrays.copyOfRange(data, i, i + 11);
        return null;
      }
      if (data[i] == 7
          && len == 25
          && data[i + 2] == 1
          && data[i + 3] == 0x27
          && data[i + 4] == 0x20) return java.util.Arrays.copyOfRange(data, i, end);
      i = end;
    }
    return null;
  }

  static byte[] fromRecord(byte[] raw) {
    return fromRecord(raw, false);
  }

  static byte[] fromRecord(byte[] raw, boolean truncated) {
    if (raw == null) return null;
    for (int i = 0; i < raw.length; ) {
      int n = raw[i] & 255, end = i + 1 + n;
      if (n == 0 || end > raw.length && !truncated) break;
      end = Math.min(end, raw.length);
      if (end - i >= 5 && (raw[i + 1] & 255) == 255 && raw[i + 2] == 76 && raw[i + 3] == 0) {
        byte[] packet = proximity(java.util.Arrays.copyOfRange(raw, i + 4, end), truncated);
        if (packet != null) return packet;
      }
      i = end;
    }
    return null;
  }

  static Frame read(byte[] data) {
    if (data == null
        || (data.length != 11 && data.length < 27)
        || data[2] != 1
        || data[0] != 7
        || data[1] != 25
        || data[3] != 0x27
        || data[4] != 0x20) return null;
    int flags = data[5] & 255;
    int self = percent(data[6] & 15);
    int other = percent((data[6] & 255) >> 4);
    boolean leftPrimary = (flags & 0x20) != 0;
    int worn = (flags & 4) != 0 ? 0 : Integer.bitCount(flags & 0x0a);
    int raw = (data[7] >>> 4) & 7;
    int charge = leftPrimary ? raw : ((raw & 1) << 1) | ((raw & 2) >> 1) | (raw & 4);
    return new Frame(
        leftPrimary ? self : other,
        leftPrimary ? other : self,
        percent(data[7] & 15),
        worn,
        charge);
  }

  private static int percent(int nibble) {
    return nibble <= 10 ? nibble * 10 : -1;
  }
}
