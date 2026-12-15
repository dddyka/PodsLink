// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

final class ListenMode {
  static final byte[] HELLO = {0, 0, 4, 0, 1, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0};
  static final byte[] FEATURES = {4, 0, 4, 0, 0x4d, 0, (byte) 0xff, 0, 0, 0, 0, 0, 0, 0};
  static final byte[] HOST = {4, 0, 4, 0, 0x29, 0, -1, -1, -1, -1, -1, -1, -1, -1};
  static final byte[] SUBSCRIBE = {4, 0, 4, 0, 15, 0, -1, -1, -1, -1};

  static byte[] command(int mode) {
    if (mode < 2 || mode > 4) throw new IllegalArgumentException("mode");
    return new byte[] {4, 0, 4, 0, 9, 0, 13, (byte) mode, 0, 0, 0};
  }

  static int echo(byte[] b, int n) {
    if (n < 11
        || n > b.length
        || b[0] != 4
        || b[1] != 0
        || b[2] != 4
        || b[3] != 0
        || b[4] != 9
        || b[5] != 0
        || b[6] != 13) return 0;
    return b[7] >= 1 && b[7] <= 4 ? b[7] : 0;
  }

  static String name(int mode) {
    return mode == 2 ? "降噪" : mode == 3 ? "通透" : mode == 4 ? "自适应" : mode == 1 ? "关闭" : "未知";
  }
}
