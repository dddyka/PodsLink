// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;
import java.util.function.IntConsumer;

final class Palette {
  static final int DEFAULT = 0xff295fba;

  static int ink(int color) {
    return Color.luminance(color) > .179 ? Color.BLACK : Color.WHITE;
  }

  static int mix(int a, int b, float t) {
    return Color.rgb(
        Math.round(Color.red(a) * (1 - t) + Color.red(b) * t),
        Math.round(Color.green(a) * (1 - t) + Color.green(b) * t),
        Math.round(Color.blue(a) * (1 - t) + Color.blue(b) * t));
  }

  private static int withDialogContrast(AlertDialog d, int color) {
    android.util.TypedValue v = new android.util.TypedValue();
    d.getContext().getTheme().resolveAttribute(android.R.attr.colorBackground, v, true);
    return Appearance.withContrast(color, v.data, 4.5f);
  }

  static void tintDialog(AlertDialog dialog, int color) {
    int text =
        dialog.getOwnerActivity() instanceof Home h
            ? h.actionColor
            : withDialogContrast(dialog, color);
    for (int role :
        new int[] {
          AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL
        }) {
      Button b = dialog.getButton(role);
      if (b != null) {
        b.setTextColor(text);
        Motion.press(b);
      }
    }
  }

  static void choose(Activity host, String title, int initial, IntConsumer save) {
    float[] hsv = new float[3];
    Color.colorToHSV(initial, hsv);
    int pad = Math.round(20 * host.getResources().getDisplayMetrics().density);
    LinearLayout layout = new LinearLayout(host);
    layout.setOrientation(LinearLayout.VERTICAL);
    layout.setPadding(pad, pad / 2, pad, pad / 2);
    TextView preview = new TextView(host);
    preview.setGravity(Gravity.CENTER);
    preview.setMinHeight(2 * pad);
    Runnable show =
        () -> {
          int c = Color.HSVToColor(hsv);
          preview.setBackgroundColor(c);
          preview.setTextColor(ink(c));
          preview.setText(String.format(Locale.ROOT, "#%06X", c & 0xffffff));
        };
    Field field = new Field(host, hsv, show);
    layout.addView(field, -1, 7 * pad);
    TextView caption = new TextView(host);
    caption.setText(host.getString(R.string.hue));
    layout.addView(caption);
    SeekBar hue = new SeekBar(host);
    hue.setContentDescription(host.getString(R.string.hue));
    int accent = Appearance.forDisplay(host, Store.of(host), false).action;
    android.content.res.ColorStateList tint = android.content.res.ColorStateList.valueOf(accent);
    hue.setThumbTintList(tint);
    hue.setProgressTintList(tint);
    hue.setMax(359);
    hue.setProgress((int) hsv[0]);
    hue.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar bar) {}

          public void onStopTrackingTouch(SeekBar bar) {}

          public void onProgressChanged(SeekBar bar, int value, boolean user) {
            hsv[0] = value;
            field.invalidate();
            show.run();
          }
        });
    layout.addView(hue);
    layout.addView(preview);
    show.run();
    tintDialog(
        new AlertDialog.Builder(host)
            .setTitle(title)
            .setView(layout)
            .setNegativeButton(host.getString(R.string.cancel), null)
            .setPositiveButton(
                host.getString(R.string.apply), (d, w) -> save.accept(Color.HSVToColor(hsv)))
            .show(),
        accent);
  }

  private static final class Field extends View {
    final float[] hsv;
    final Runnable changed;
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    Field(Context c, float[] hsv, Runnable changed) {
      super(c);
      this.hsv = hsv;
      this.changed = changed;
      setFocusable(true);
      setContentDescription(c.getString(R.string.palette_guide));
    }

    protected void onDraw(Canvas c) {
      float w = getWidth(), h = getHeight();
      if (w <= 0 || h <= 0) return;
      paint.setStyle(Paint.Style.FILL);
      paint.setShader(
          new LinearGradient(
              0,
              0,
              w,
              0,
              Color.WHITE,
              Color.HSVToColor(new float[] {hsv[0], 1, 1}),
              Shader.TileMode.CLAMP));
      c.drawRect(0, 0, w, h, paint);
      paint.setShader(
          new LinearGradient(0, 0, 0, h, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP));
      c.drawRect(0, 0, w, h, paint);
      paint.setShader(null);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(3);
      float r = 7 * getResources().getDisplayMetrics().density;
      paint.setColor(Color.BLACK);
      c.drawCircle(hsv[1] * w, (1 - hsv[2]) * h, r + 2, paint);
      paint.setColor(Color.WHITE);
      c.drawCircle(hsv[1] * w, (1 - hsv[2]) * h, r, paint);
    }

    boolean update(float s, float v) {
      hsv[1] = Math.min(1, Math.max(0, s));
      hsv[2] = Math.min(1, Math.max(0, v));
      invalidate();
      changed.run();
      return true;
    }

    public boolean onTouchEvent(MotionEvent e) {
      if (e.getActionMasked() == MotionEvent.ACTION_UP) performClick();
      return update(e.getX() / Math.max(1, getWidth()), 1 - e.getY() / Math.max(1, getHeight()));
    }

    public boolean performClick() {
      super.performClick();
      return true;
    }

    public boolean onKeyDown(int k, KeyEvent e) {
      return switch (k) {
        case KeyEvent.KEYCODE_DPAD_LEFT -> update(hsv[1] - .02f, hsv[2]);
        case KeyEvent.KEYCODE_DPAD_RIGHT -> update(hsv[1] + .02f, hsv[2]);
        case KeyEvent.KEYCODE_DPAD_UP -> update(hsv[1], hsv[2] + .02f);
        case KeyEvent.KEYCODE_DPAD_DOWN -> update(hsv[1], hsv[2] - .02f);
        default -> super.onKeyDown(k, e);
      };
    }
  }
}
