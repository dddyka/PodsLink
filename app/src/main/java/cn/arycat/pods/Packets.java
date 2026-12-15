// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import java.util.Arrays;
import java.util.function.Consumer;

final class Packets {
  static final byte[] REQUEST_KEYS = {4, 0, 4, 0, 48, 0, 5, 0};
  private byte[] pending = new byte[0];

  private static boolean prefix(byte[] b, int i) {
    return b[i] == 4 && b[i + 1] == 0 && b[i + 2] == 4 && b[i + 3] == 0;
  }

  // Known messages have intrinsic lengths. Never search for a header inside key material.
  void feed(byte[] chunk, int length, Consumer<byte[]> accept) {
    if (length < 1 || length > chunk.length) return;
    if (pending.length + length > 8192) pending = new byte[0];
    byte[] data = Arrays.copyOf(pending, pending.length + length);
    System.arraycopy(chunk, 0, data, pending.length, length);
    int i = 0;
    while (data.length - i >= 6) {
      if (!prefix(data, i)) {
        i++;
        continue;
      }
      int op = data[i + 4] & 255;
      if (data[i + 5] != 0) {
        i++;
        continue;
      }
      int size;
      if (op == 9) size = 11;
      else if (op == 4) {
        if (data.length - i < 7) break;
        int count = data[i + 6] & 255;
        if (count > 8) {
          i++;
          continue;
        }
        size = 7 + count * 5;
      } else if (op == 6) size = 8;
      else if (op == 49) {
        if (data.length - i < 7) break;
        int count = data[i + 6] & 255;
        if (count > 8) {
          i++;
          continue;
        }
        int j = i + 7;
        boolean more = false, bad = false;
        for (int k = 0; k < count; k++) {
          if (j + 4 > data.length) {
            more = true;
            break;
          }
          int n = (data[j + 2] & 255) | ((data[j + 3] & 255) << 8);
          if (n > 128) {
            bad = true;
            break;
          }
          j += 4 + n;
          if (j > data.length) {
            more = true;
            break;
          }
        }
        if (bad) {
          i++;
          continue;
        }
        if (more) break;
        size = j - i;
      } else {
        i++;
        continue;
      }
      if (data.length - i < size) break;
      accept.accept(Arrays.copyOfRange(data, i, i + size));
      i += size;
    }
    pending = Arrays.copyOfRange(data, i, data.length);
  }

  static int worn(byte[] packet) {
    if (packet.length != 8 || packet[4] != 6) return -1;
    int a = packet[6] & 255, b = packet[7] & 255;
    if (a > 3 || b > 3) return -1;
    return (a == 0 ? 1 : 0) + (b == 0 ? 1 : 0);
  }

  static byte[][] keys(byte[] packet) {
    byte[][] result = new byte[2][];
    int j = 7;
    for (int i = 0; i < (packet[6] & 255); i++) {
      int type = (packet[j] & 255) | ((packet[j + 1] & 255) << 8);
      int n = (packet[j + 2] & 255) | ((packet[j + 3] & 255) << 8);
      if (n == 16 && (type == 1 || type == 4))
        result[type == 1 ? 0 : 1] = Arrays.copyOfRange(packet, j + 4, j + 20);
      j += 4 + n;
    }
    return result;
  }
}
