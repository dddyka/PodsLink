// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Resolution-independent battery arc. Text alongside the drawing is accessible separately. */
final class ChargeDial extends View {
  private final int part, ink, base;
  private final MeterArt art;
  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path();
  private int level = -1;
  private boolean stale, charging;

  ChargeDial(Context c, int part, Appearance look) {
    super(c);
    this.part = part;
    ink = look.heroText;
    base = look.primary;
    art = look.simple ? null : new MeterArt(look, part);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    p.setStrokeCap(Paint.Cap.ROUND);
    p.setStrokeJoin(Paint.Join.ROUND);
    if (part < 2) {
      path.moveTo(36, 24);
      path.cubicTo(27, 20, 19, 27, 23, 35);
      path.cubicTo(25, 39, 30, 40, 34, 39);
      path.lineTo(34, 50);
      path.cubicTo(34, 54, 41, 54, 41, 50);
      path.lineTo(41, 32);
      path.quadTo(41, 26, 36, 24);
      path.close();
      path.moveTo(24, 27);
      path.lineTo(29, 37);
      path.moveTo(34, 29);
      path.lineTo(36, 30);
    } else {
      path.addRoundRect(17, 24, 51, 48, 8, 8, Path.Direction.CW);
      path.moveTo(17, 33);
      path.lineTo(51, 33);
      path.moveTo(33, 38);
      path.lineTo(35, 38);
    }
  }

  void setLevel(int n, boolean old, boolean charge) {
    if (n == level && stale == old && charging == charge) return;
    level = n;
    stale = old;
    charging = charge;
    invalidate();
  }

  @Override
  protected void onDraw(Canvas c) {
    float side = Math.min(getWidth(), getHeight());
    c.save();
    c.translate((getWidth() - side) / 2, (getHeight() - side) / 2);
    if (art != null) {
      art.draw(c, side, level, stale, charging);
      c.restore();
      return;
    }
    c.scale(side / 68f, side / 68f);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(4);
    p.setColor(Palette.mix(base, ink, .22f));
    c.drawCircle(34, 34, 30, p);
    p.setColor(stale ? Palette.mix(base, ink, .68f) : ink);
    if (level > 0) c.drawArc(4, 4, 64, 64, -90, Math.min(100, level) * 3.6f, false, p);
    c.save();
    if (part == 1) c.scale(-1, 1, 34, 34);
    p.setStrokeWidth(2.5f);
    c.drawPath(path, p);
    c.restore();
    if (charging) {
      p.setStyle(Paint.Style.FILL);
      p.setColor(ink);
      c.drawCircle(56, 54, 8, p);
      p.setColor(base);
      p.setStyle(Paint.Style.STROKE);
      p.setStrokeWidth(1.8f);
      c.drawLine(57, 49, 54, 54, p);
      c.drawLine(54, 54, 58, 54, p);
      c.drawLine(58, 54, 55, 59, p);
    }
    c.restore();
  }
}
