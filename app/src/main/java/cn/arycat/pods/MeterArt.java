// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import static cn.arycat.pods.Appearance.alpha;
import static cn.arycat.pods.Palette.mix;

import android.graphics.*;

/** Shares the same geometry across the app, its picker and Android's launcher process. */
final class MeterArt {
  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path pod = new Path();
  private final Appearance look;
  private final int part;
  private final Shader shell, rim;

  MeterArt(Appearance look, int part) {
    this.look = look;
    this.part = part;
    p.setStrokeJoin(Paint.Join.ROUND);
    p.setStrokeCap(Paint.Cap.ROUND);
    pod.moveTo(49, 24);
    pod.cubicTo(40, 24, 34, 29, 34, 39);
    pod.cubicTo(34, 49, 40, 54, 49, 54);
    pod.lineTo(49, 68);
    pod.cubicTo(49, 75, 61, 75, 61, 68);
    pod.lineTo(61, 40);
    pod.cubicTo(61, 30, 57, 24, 49, 24);
    pod.close();
    if (!look.peach) {
      shell = rim = null;
      return;
    }
    int hue = look.dialAccent(part);
    int pearl = 0xfff4ae81;
    shell =
        new LinearGradient(
            34,
            24,
            62,
            57,
            new int[] {0xffffffff, 0xfffcfdff, mix(0xffffffff, pearl, .32f), pearl, 0xfff8fbff},
            new float[] {0, .32f, .66f, .9f, 1},
            Shader.TileMode.CLAMP);
    rim = new LinearGradient(17, 85, 75, 6, hue, mix(hue, 0xffe98748, .6f), Shader.TileMode.CLAMP);
  }

  private void fill(int color) {
    p.setStyle(Paint.Style.FILL);
    p.setShader(null);
    p.setColor(color);
  }

  private void stroke(float w, int rgb) {
    fill(rgb);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(w);
  }

  private void earbuds(Canvas c) {
    int edge = look.peach ? 0xff994727 : 0xff385476;
    c.save();
    if (part == 1) c.scale(-1, 1, 48, 48);
    c.rotate(-13, 48, 48);
    fill(alpha(edge, 42));
    c.save();
    c.translate(.3f, 2.1f);
    c.drawPath(pod, p);
    c.restore();
    fill(Color.WHITE);
    if (look.peach) p.setShader(shell);
    c.drawOval(25, 31, 42, 50, p);
    stroke(1.35f, edge);
    c.drawOval(25, 31, 42, 50, p);
    fill(edge);
    c.drawOval(25.4f, 35.8f, 29.3f, 45.1f, p);
    fill(Color.WHITE);
    if (look.peach) p.setShader(shell);
    c.drawPath(pod, p);
    stroke(1.45f, edge);
    c.drawPath(pod, p);
    stroke(1.1f, alpha(edge, 148));
    c.drawLine(49.4f, 67, 60.3f, 67, p);
    fill(0xff23334a);
    c.save();
    c.rotate(-19, 44, 32);
    c.drawRoundRect(39, 30, 49, 34, 2, 2, p);
    c.restore();
    c.drawOval(53.3f, 39, 57.9f, 45.3f, p);
    stroke(2.0f, 0xeeffffff);
    c.drawLine(52.4f, 54, 52.4f, 64, p);
    c.restore();
  }

  private void caseArt(Canvas c) {
    int edge = look.peach ? 0xff994727 : 0xff385476;
    fill(alpha(edge, 42));
    c.drawRoundRect(22, 33, 74, 70, 12, 12, p);
    fill(Color.WHITE);
    if (look.peach) p.setShader(shell);
    c.drawRoundRect(22, 30, 74, 67, 12, 12, p);
    stroke(1.5f, edge);
    c.drawRoundRect(22, 30, 74, 67, 12, 12, p);
    stroke(1.3f, edge);
    c.drawLine(22.5f, 43, 73.5f, 43, p);
    stroke(2.5f, alpha(edge, 168));
    c.drawLine(40, 44, 56, 44, p);
    stroke(1.7f, 0xeeffffff);
    c.drawLine(34, 33, 61, 33, p);
    fill(0xff2865d9);
    c.drawCircle(48, 51, 1.9f, p);
  }

  void draw(Canvas c, float side, float level, boolean old, boolean charging) {
    c.save();
    c.scale(side / 96f, side / 96f);
    float progress = Math.max(0, Math.min(level, 100)) * .01f;
    int hue = look.dialAccent(part);
    if (old) hue = mix(hue, look.secondary, .62f);
    int track = alpha(look.dark ? Color.WHITE : hue, look.dark ? 42 : 48);
    if (look.peach) {
      fill(0x9dfffbf1);
      c.drawRoundRect(5, 5, 91, 91, 29, 29, p);
      stroke(1.25f, alpha(hue, 98));
      c.drawRoundRect(5, 5, 91, 91, 29, 29, p);
      stroke(5.3f, track);
      c.drawArc(10, 10, 86, 86, 135, 270, false, p);
      stroke(5.3f, hue);
      if (!old) p.setShader(rim);
      if (progress > 0) c.drawArc(10, 10, 86, 86, 135, 270 * progress, false, p);
      fill(hue);
      for (int i = 0; i < 3; i++) c.drawCircle(41 + i * 7, 81, i == 1 ? 2.35f : 1.4f, p);
    } else {
      fill(alpha(hue, look.dark ? 18 : 10));
      c.drawCircle(48, 48, 36, p);
      stroke(6.2f, track);
      c.drawCircle(48, 48, 42, p);
      stroke(6.2f, hue);
      if (progress > 0) c.drawArc(6, 6, 90, 90, -90, 360 * progress, false, p);
    }
    if (part == 2) caseArt(c);
    else earbuds(c);
    if (charging) {
      fill(look.dark ? 0xff171e29 : Color.WHITE);
      c.drawCircle(79, 78, 13, p);
      fill(look.primary);
      c.drawCircle(79, 78, 11, p);
      stroke(2.5f, look.onPrimary);
      c.drawLine(80.8f, 71.5f, 76.2f, 78.5f, p);
      c.drawLine(76.2f, 78.5f, 81.9f, 78.2f, p);
      c.drawLine(81.9f, 78.2f, 77.6f, 84.8f, p);
    }
    c.restore();
  }

  Bitmap bitmap(int level, boolean old, boolean charging) {
    Bitmap bitmap = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888);
    draw(new Canvas(bitmap), 144, level, old, charging);
    return bitmap;
  }

  static Bitmap rail(Appearance a, int i, int level, boolean old) {
    Bitmap b = Bitmap.createBitmap(160, 10, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    int color = old ? a.widgetSecondary : a.dialAccent(i);
    if (a.glass) color = mix(color, a.widgetFg, .2f);
    paint.setColor(alpha(color, 52));
    c.drawRoundRect(0, 0, 160, 10, 5, 5, paint);
    if (level > 0) {
      paint.setColor(color);
      c.drawRoundRect(0, 0, Math.max(5, Math.min(level, 100) * 1.6f), 10, 5, 5, paint);
    }
    if (a.dark) {
      paint.setColor(a.widgetBg);
      for (int x = 16; x < 160; x += 16) c.drawRect(x - 1.5f, 0, x + 1.5f, 10, paint);
    }
    return b;
  }
}
