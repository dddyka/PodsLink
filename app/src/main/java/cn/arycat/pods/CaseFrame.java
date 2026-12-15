// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import java.util.Arrays;

/**
 * The Pro 3 case can use a different address and does not announce a clear-text pod model. These
 * packets only affect battery readings, never playback, routing or pairing.
 */
final class CaseFrame {
  static byte[] fromManufacturer(byte[] apple) {
    if (apple == null) return null;
    for (int i = 0; i + 2 <= apple.length; ) {
      int len = apple[i + 1] & 255, end = i + len + 2;
      if (end > apple.length) return null;
      if (apple[i] == 7 && len == 17 && apple[i + 2] == 6)
        return Arrays.copyOfRange(apple, i + 3, end);
      i = end;
    }
    return null;
  }

  static byte[] fromRecord(byte[] record) {
    if (record == null) return null;
    for (int i = 0; i < record.length; ) {
      int len = record[i] & 255, end = i + 1 + len;
      if (len == 0 || end > record.length) break;
      if (len >= 3 && record[i + 1] == -1 && record[i + 2] == 76 && record[i + 3] == 0) {
        byte[] data = fromManufacturer(Arrays.copyOfRange(record, i + 4, end));
        if (data != null) return data;
      }
      i = end;
    }
    return null;
  }

  static int[] decode(byte[] key, byte[] cipher) {
    if (key == null || key.length != 16 || cipher == null || cipher.length != 16) return null;
    byte[] p = PodKeys.block(key, cipher, false);
    if (p[0] != 0x29 || p[1] != 0x20 || (p[2] & 0xf0) != 0 || p[8] != 0 || p[10] != 0 || p[11] != 0)
      return null;
    int variant = ((p[6] & 255) << 8) | (p[7] & 255);
    if (variant != 0x510b && variant != 0x5a86) return null;
    int[] values = {p[4] & 255, p[5] & 255, p[3] & 255};
    for (int value : values) if (value != 255 && (value & 127) > 100) return null;
    return values[2] == 255 ? null : values;
  }
}
