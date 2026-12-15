// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

/** Last tap wins. This object belongs to one physical headset session and never survives detach. */
final class ModeIntent {
  private int target;
  private long until;

  void choose(int mode, long now) {
    if (mode < 2 || mode > 4) throw new IllegalArgumentException();
    target = mode;
    until = now + 14000;
  }

  int pop(long now) {
    int value = now < until ? target : 0;
    clear();
    return value;
  }

  boolean pending() {
    return target != 0;
  }

  void clear() {
    target = 0;
    until = 0;
  }
}
