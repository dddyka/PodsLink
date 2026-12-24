// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

/** User-initiated navigation only. A vendor grant cannot be inferred from checkSelfPermission. */
final class LauncherAccess {
  private LauncherAccess() {}

  static boolean xiaomi() {
    return miBrand(Build.MANUFACTURER) || miBrand(Build.BRAND);
  }

  private static boolean miBrand(String name) {
    return "xiaomi".equalsIgnoreCase(name)
        || "redmi".equalsIgnoreCase(name)
        || "poco".equalsIgnoreCase(name);
  }

  static Intent miPermissions(String pkg) {
    return new Intent("miui.intent.action.APP_PERM_EDITOR")
        .setPackage("com.miui.securitycenter")
        .putExtra("extra_pkgname", pkg);
  }

  private static boolean open(Home h, Intent i) {
    try {
      h.startActivity(i);
      return true;
    } catch (RuntimeException unavailable) {
      return false;
    }
  }

  static void permissionSettings(Home h) {
    if (!xiaomi()) return;
    String pkg = h.getPackageName();
    if (open(h, miPermissions(pkg))
        || open(
            h,
            miPermissions(pkg)
                .setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity"))
        || open(
            h,
            new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", pkg, null)))) {
      h.permissionPreset = h.previewIndex;
    } else h.feedback(h.s(R.string.permission_error));
  }

  static void layoutSettings(Home h) {
    String pkg =
        xiaomi()
            ? "com.miui.home"
            : "samsung".equalsIgnoreCase(Build.MANUFACTURER)
                ? "com.sec.android.app.launcher"
                : null;
    if (pkg != null && open(h, new Intent(Intent.ACTION_APPLICATION_PREFERENCES).setPackage(pkg)))
      return;
    if (!open(h, new Intent(Settings.ACTION_SETTINGS))) h.feedback(h.s(R.string.pin_layout_tip));
  }
}
