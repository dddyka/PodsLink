// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Window;
import android.view.WindowManager;
import java.util.function.Consumer;

/**
 * Ask Android to composite its wallpaper. Never request a wallpaper bitmap or display another app.
 */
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
    backdrop = next;
    if (next == null) return;
    try {
      manager.addCrossWindowBlurEnabledListener(listener);
      registered = true;
      update(manager.isCrossWindowBlurEnabled());
    } catch (RuntimeException ignored) {
      update(false);
    }
  }

  private void update(boolean enabled) {
    if (backdrop == null) return;
    boolean applied = false;
    if (enabled) {
      try {
        // A full-screen activity needs blur-behind. Background blur is for floating windows.
        WindowManager.LayoutParams params = window.getAttributes();
        params.flags |=
            WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
                | WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
        params.setBlurBehindRadius(Math.min(radius, 80));
        window.setFormat(android.graphics.PixelFormat.TRANSLUCENT);
        window.setAttributes(params);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

        applied = true;
      } catch (RuntimeException ignored) {
      }
    }
    if (!applied) clear();
    backdrop.wallpaper(applied);
  }

  private void clear() {
    window.clearFlags(
        WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
            | WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
    window.setFormat(android.graphics.PixelFormat.OPAQUE);
    window.setBackgroundDrawable(new ColorDrawable(0xffcde8ff));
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
      backdrop.wallpaper(false);
      backdrop = null;
      clear();
    }
  }
}
