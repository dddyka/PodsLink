// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import static cn.arycat.pods.Appearance.alpha;
import static cn.arycat.pods.Palette.mix;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;

/** Flat vector sky. Paths are built once per size. No bitmaps, timers or animation frames. */
final class Backdrop extends Drawable {
  private final Appearance a;
  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path far = new Path(), near = new Path(), wisps = new Path(), stars = new Path();
  private Shader sky;
  private boolean wallpaper, blurred;
  private int opacity;

  Backdrop(Appearance a) {
    this.a = a;
    opacity = a.opacity;
  }

  void wallpaper(boolean on) {
    wallpaper(on, true);
  }

  void wallpaper(boolean on, boolean blur) {
    if (wallpaper == on && blurred == blur) return;
    wallpaper = on;
    blurred = blur;
    onBoundsChange(getBounds());
    invalidateSelf();
  }

  void opacity(int value) {
    if (opacity == value) return;
    opacity = value;
    if (!wallpaper) return;
    onBoundsChange(getBounds());
    invalidateSelf();
  }

  // Small, deliberately flat cloud silhouette.
  static void cloud(Path path, float x, float y, float u) {
    path.moveTo(x + 9 * u, y);
    path.cubicTo(x - 3 * u, y, x - 3 * u, y - 16 * u, x + 9 * u, y - 16 * u);
    path.cubicTo(x + 11 * u, y - 31 * u, x + 33 * u, y - 32 * u, x + 37 * u, y - 16 * u);
    path.cubicTo(x + 50 * u, y - 18 * u, x + 52 * u, y, x + 40 * u, y);
    path.close();
  }

  private static void star(Path path, float x, float y, float u) {
    path.moveTo(x, y - u);
    path.quadTo(x, y, x + u * .8f, y);
    path.quadTo(x, y, x, y + u);
    path.quadTo(x, y, x - u * .8f, y);
    path.quadTo(x, y, x, y - u);
    path.close();
  }

  @Override
  protected void onBoundsChange(Rect b) {
    float w = b.width(), h = b.height();
    if (w <= 0 || h <= 0) return;
    if (!a.glass && !a.dark) return;
    if (wallpaper) {
      // Keep system icons readable. Do not paint sky artwork on top of the wallpaper.
      int veil = Math.round(opacity * .85f) + (blurred ? 2 : 25);
      sky =
          new LinearGradient(
              0,
              0,
              0,
              h,
              new int[] {
                0xe6ecf5ff,
                alpha(0xfff6faff, veil),
                alpha(0xfff6faff, veil),
                alpha(0xfff6faff, veil + 28)
              },
              new float[] {0, .10f, .90f, 1},
              Shader.TileMode.CLAMP);
      return;
    }
    int middle = a.dark ? 0xff162e53 : 0xffaed6ff;
    int lower = a.dark ? 0xff183963 : 0xffc5e5ff;
    sky =
        new LinearGradient(
            0,
            0,
            0,
            h,
            new int[] {a.canvas, a.canvas, middle, lower, a.dark ? 0xff102749 : 0xffdcefff},
            new float[] {0, .14f, .43f, .73f, 1},
            Shader.TileMode.CLAMP);
    far.reset();
    near.reset();
    wisps.reset();
    stars.reset();
    float u = Math.min(w, h * .77f) / 400;
    // Two interlocking banks, with space between the controls and the horizon.
    float base = h * .85f;
    far.moveTo(0, h);
    far.lineTo(0, base - 37 * u);
    far.cubicTo(.055f * w, base - 73 * u, .16f * w, base - 69 * u, .19f * w, base - 28 * u);
    far.cubicTo(.26f * w, base - 41 * u, .31f * w, base - 24 * u, .34f * w, base - 6 * u);
    far.cubicTo(.39f * w, base - 18 * u, .45f * w, base - 12 * u, .48f * w, base);
    far.cubicTo(.50f * w, base - 31 * u, .58f * w, base - 51 * u, .64f * w, base - 44 * u);
    far.cubicTo(.64f * w, base - 88 * u, .76f * w, base - 111 * u, .84f * w, base - 87 * u);
    far.cubicTo(.87f * w, base - 126 * u, .94f * w, base - 138 * u, w, base - 134 * u);
    far.lineTo(w, h);
    far.close();
    base = h * .94f;
    near.moveTo(0, h);
    near.lineTo(0, base - 95 * u);
    near.cubicTo(.07f * w, base - 99 * u, .17f * w, base - 84 * u, .2f * w, base - 50 * u);
    near.cubicTo(.26f * w, base - 60 * u, .32f * w, base - 49 * u, .35f * w, base - 27 * u);
    near.cubicTo(.43f * w, base - 48 * u, .56f * w, base - 47 * u, .61f * w, base - 10 * u);
    near.cubicTo(.65f * w, base - 25 * u, .71f * w, base - 29 * u, .76f * w, base - 22 * u);
    near.cubicTo(.79f * w, base - 65 * u, .93f * w, base - 88 * u, w, base - 61 * u);
    near.lineTo(w, h);
    near.close();
    cloud(wisps, .12f * w, h * .694f, .82f * u);
    cloud(wisps, .87f * w, h * .50f, 1.35f * u);
    cloud(wisps, -.055f * w, h * .318f, 1.3f * u);
    star(stars, .307f * w, h * .665f, 5 * u);
    star(stars, .64f * w, h * .692f, 6 * u);
    star(stars, .565f * w, h * .727f, 3 * u);
    star(stars, .1f * w, h * .416f, 4.5f * u);
    star(stars, .81f * w, h * .19f, 4 * u);
  }

  @Override
  public void draw(Canvas c) {
    Rect b = getBounds();
    if (b.isEmpty()) return;
    c.save();
    c.translate(b.left, b.top);
    c.clipRect(0, 0, b.width(), b.height());
    p.setColor(Color.WHITE);
    if (a.glass || a.dark) {
      // SRC replaces a dirty region, including its alpha, instead of blending over old glyphs.
      p.setBlendMode(BlendMode.SRC);
      p.setShader(sky);
      c.drawRect(0, 0, b.width(), b.height(), p);
      p.setBlendMode(BlendMode.SRC_OVER);
      p.setShader(null);
      if (wallpaper) {
        c.restore();
        return;
      }
      p.setColor(a.dark ? 0xff224571 : 0x94ecf7ff);
      c.drawPath(far, p);
      p.setColor(a.dark ? 0xff193459 : 0xdaf7fbff);
      c.drawPath(near, p);
      p.setColor(a.dark ? 0x403f6998 : 0x80ffffff);
      c.drawPath(wisps, p);
      p.setColor(a.dark ? 0xd7c2ddff : 0xefffffff);
      c.drawPath(stars, p);
    } else {
      p.setColor(a.canvas);
      c.drawRect(0, 0, b.width(), b.height(), p);
    }
    c.restore();
  }

  @Override
  public void setAlpha(int alpha) {}

  @Override
  public void setColorFilter(ColorFilter filter) {}

  @Override
  public int getOpacity() {
    return wallpaper ? PixelFormat.TRANSLUCENT : PixelFormat.OPAQUE;
  }

  static void tintGlass(
      GradientDrawable g, int opacity, boolean hero, boolean nav, boolean wallpaper) {
    // Leave a little more white under navigation labels, without fading any text or icons.
    int amount = Math.round(opacity * 2.55f);
    // Keep a white backing under labels even on a very dark or patterned wallpaper.
    if (wallpaper) amount += Math.round((255 - amount) * .41f);
    if (nav) amount += Math.round((255 - amount) * .28f);
    int light = Math.min(255, amount + (hero ? 42 : 30));
    g.setColors(new int[] {alpha(Color.WHITE, light), alpha(0xfff8fcff, amount)});
  }

  static GradientDrawable panel(Appearance a, float d, boolean hero, boolean nav) {
    return panel(a, d, hero, nav, false);
  }

  static GradientDrawable panel(
      Appearance a, float d, boolean hero, boolean nav, boolean wallpaper) {
    GradientDrawable g = new GradientDrawable();
    g.setCornerRadius((nav ? 29 : a.roundness()) * d);
    int edge = 0;
    if (a.glass) {
      g.setOrientation(GradientDrawable.Orientation.TL_BR);
      tintGlass(g, a.opacity, hero, nav, wallpaper);
      edge = 0xb8ffffff;
    } else if (a.dark) {
      g.setColor(nav ? 0xff13243e : hero ? mix(a.surface, a.primary, .038f) : a.surface);
      edge = alpha(a.primary, nav ? 70 : 44);
    } else if (a.peach) {
      if (hero) {
        g.setOrientation(GradientDrawable.Orientation.TL_BR);
        g.setColors(new int[] {0xffffe6bf, a.heroPanel(), 0xffffbba3});
      } else g.setColor(a.surface);
      edge = 0x48b5603c;
    } else g.setColor(hero ? a.primary : a.surface);
    if (edge != 0) g.setStroke(Math.max(1, Math.round(d * .9f)), edge);
    return g;
  }
}
