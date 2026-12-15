// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

// A media command must be acknowledged by its original session. Any later pause event
// (including a duplicate from a manual control) consumes the automatic-resume ticket.
final class ResumeGuard {
  private long issued;
  private boolean armed, confirmed, wear;
  private String item;

  void arm(long now, String item, boolean wear) {
    armed = true;
    confirmed = false;
    issued = now;
    this.item = item;
    this.wear = wear;
  }

  void observe(boolean paused, String current, long now) {
    if (!armed) return;
    if (!paused || confirmed || now - issued > 4000 || !item.equals(current)) clear();
    else confirmed = true;
  }

  boolean consume(boolean fromWear, String current, long now) {
    if (!armed || wear != fromWear) return false;
    boolean ok = confirmed && now - issued <= 120_000 && item.equals(current);
    clear();
    return ok;
  }

  void clear() {
    armed = false;
    confirmed = false;
  }
}
