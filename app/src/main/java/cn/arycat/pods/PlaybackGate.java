// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import java.util.function.BooleanSupplier;

// MediaSession and the audio mixer can announce the same start independently.
// Treat a sustained playback interval as one claim, and invalidate delayed work on stop.
final class PlaybackGate {
  static final int STABLE_MS = 340;
  private final Handoff.Delay delay;
  private final BooleanSupplier playing;
  private final Runnable claim;
  private long generation;
  private boolean armed, closed;

  PlaybackGate(Handoff.Delay delay, BooleanSupplier playing, Runnable claim) {
    this.delay = delay;
    this.playing = playing;
    this.claim = claim;
  }

  void start() {
    if (closed || armed || !playing.getAsBoolean()) return;
    armed = true;
    long id = ++generation;
    delay.postDelayed(
        () -> {
          if (closed || id != generation) return;
          if (playing.getAsBoolean()) claim.run();
          else reset();
        },
        STABLE_MS);
  }

  void changed() {
    if (armed && !playing.getAsBoolean()) reset();
  }

  private void reset() {
    generation++;
    armed = false;
  }

  void close() {
    closed = true;
    reset();
  }
}
