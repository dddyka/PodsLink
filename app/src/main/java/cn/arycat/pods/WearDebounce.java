// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import java.util.function.IntConsumer;

/** The control stream is edge driven. Never require a second report to accept a change. */
final class WearDebounce {
  private int stable = -1, candidate = -1;
  private long id;
  private final Handoff.Delay delay;
  private final IntConsumer sink;

  WearDebounce(Handoff.Delay delay, IntConsumer sink) {
    this.delay = delay;
    this.sink = sink;
  }

  void accept(int count) {
    if (count < 0 || count > 2 || count == candidate) return;
    candidate = count;
    long token = ++id;
    if (stable < 0) {
      stable = count;
      sink.accept(count);
      return;
    }
    if (stable == count) return;
    delay.postDelayed(
        () -> {
          if (token != id) return;
          stable = count;
          sink.accept(count);
        },
        count > stable ? 350 : 220);
  }

  void reset() {
    id++;
    stable = candidate = -1;
  }
}
