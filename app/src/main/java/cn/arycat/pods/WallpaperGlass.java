// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.view.Window;
import android.view.WindowManager;
import java.util.function.Consumer;

/** The system supplies the wallpaper surface. Blur is an optional effect on that surface. */
final class WallpaperGlass {
  private final Window window;
  private final WindowManager manager;
  private final int radius;
  private final Consumer<Boolean> listener = this::update;
  private Backdrop backdrop;
  private boolean registered;

  WallpaperGlass(Window window, int radius) {
    this.window = window;
    manager = window.getWindowManager();
    this.radius = radius;
  }

  void attach(Backdrop next) {
    if (next == backdrop) return;
    stop();
    if (next == null) return;
    backdrop = next;
    try {
      window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
      window.setFormat(PixelFormat.TRANSLUCENT);
      WindowManager.LayoutParams params = window.getAttributes();
      params.flags |= WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER;
      params.setWallpaperTouchEventsEnabled(false);
      window.setAttributes(params);
    } catch (RuntimeException unavailable) {
      stop();
      return;
    }
    try {
      manager.addCrossWindowBlurEnabledListener(listener);
      registered = true;
      update(manager.isCrossWindowBlurEnabled());
    } catch (RuntimeException unavailable) {
      update(false);
    }
  }

  private void update(boolean blur) {
    if (backdrop == null) return;
    try {
      WindowManager.LayoutParams params = window.getAttributes();
      if (blur) params.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
      else params.flags &= ~WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
      params.setBlurBehindRadius(blur ? Math.min(24, radius) : 0);
      window.setAttributes(params);
    } catch (RuntimeException unavailable) {
      window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
      blur = false;
    }
    backdrop.wallpaper(true, blur);
  }

  void stop() {
    if (registered) {
      try {
        manager.removeCrossWindowBlurEnabledListener(listener);
      } catch (RuntimeException ignored) {
      }
      registered = false;
    }
    if (backdrop != null) {
      backdrop.wallpaper(false, false);
      backdrop = null;
      window.clearFlags(
          WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
              | WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
      window.setFormat(PixelFormat.OPAQUE);
      window.setBackgroundDrawable(new ColorDrawable(0xffcde8ff));
    }
  }
}
