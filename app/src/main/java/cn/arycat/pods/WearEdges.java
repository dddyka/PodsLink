// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

// A new stream establishes a baseline. Two agreeing frames suppress transients.
final class WearEdges {
  private int stable = -1, candidate = -1, count;
  private long last;

  int update(int worn, long now) {
    if (now - last > 12_000) reset();
    last = now;
    if (candidate != worn) {
      candidate = worn;
      count = 1;
      return 0;
    }
    if (++count < 2 || stable == worn) return 0;
    int previous = stable;
    stable = worn;
    return previous < 0 ? 0 : Integer.compare(worn, previous);
  }

  void reset() {
    stable = -1;
    candidate = -1;
    count = 0;
  }
}
