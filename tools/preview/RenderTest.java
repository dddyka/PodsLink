// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import static org.junit.Assert.*;

import android.appwidget.*;
import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 37, qualifiers = "zh-rCN-w392dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class RenderTest {
  static File dir = new File("build/previews");

  int dp(float n) {
    return Math.round(
        n * RuntimeEnvironment.getApplication().getResources().getDisplayMetrics().density);
  }

  void measure(View v, int w, int h) {
    v.measure(
        View.MeasureSpec.makeMeasureSpec(dp(w), View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(dp(h), View.MeasureSpec.EXACTLY));
    v.layout(0, 0, dp(w), dp(h));
  }

  void save(Bitmap b, String name) throws Exception {
    dir.mkdirs();
    try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
      b.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
  }

  void screen(Home a, int w, int h, String id) throws Exception {
    View v = ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0);
    Motion.reset(a.scroll);
    Motion.reset(a.message);
    for (View item : a.levels) Motion.reset(item);
    for (View item : a.modeButtons) Motion.reset(item);
    measure(v, w, h);
    v.jumpDrawablesToCurrentState();
    Bitmap b = Bitmap.createBitmap(dp(w), dp(h), Bitmap.Config.ARGB_8888);
    v.draw(new Canvas(b));
    save(b, id);
    b.recycle();
    System.out.println(id + " " + a.root.getHeight() + " " + a.scroll.getHeight());
  }

  void placeWidget(Home a, Canvas c, int x, int y, int w, int h) {
    int layout = BatteryWidget.layoutFor(w, h);
    View v = BatteryWidget.view(a, layout).apply(a, new FrameLayout(a));
    measure(v, w, h);
    c.save();
    c.translate(dp(x), dp(y));
    v.draw(c);
    c.restore();
  }

  void group(Home a, String id) throws Exception {
    Bitmap b = Bitmap.createBitmap(dp(370), dp(378), Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    Backdrop d =
        new Backdrop(new Appearance(Appearance.Style.GLASS, Appearance.Style.GLASS.seed, 48));
    d.setBounds(0, 0, b.getWidth(), b.getHeight());
    d.draw(c);
    placeWidget(a, c, 14, 14, 280, 128);
    placeWidget(a, c, 304, 14, 52, 200);
    placeWidget(a, c, 14, 152, 280, 62);
    placeWidget(a, c, 14, 224, 134, 134);
    placeWidget(a, c, 158, 224, 124, 142);
    placeWidget(a, c, 294, 224, 62, 77);
    placeWidget(a, c, 294, 310, 62, 55);
    save(b, id);
    b.recycle();
  }

  // Keep the previous frame in memory and repaint just the bar. Text left behind in a
  // translucent dirty region would make these two pixel arrays differ.
  void repaintHeader(Home h, boolean wallpaper) {
    h.showPage(Home.HOME);
    View v = ((ViewGroup) h.findViewById(android.R.id.content)).getChildAt(0);
    ((Backdrop) v.getBackground()).wallpaper(wallpaper);
    measure(v, 360, 796);
    Bitmap previous = Bitmap.createBitmap(dp(360), dp(796), Bitmap.Config.ARGB_8888);
    Canvas retained = new Canvas(previous);
    v.draw(retained);
    for (int dest : new int[] {Home.DUAL, Home.SETTINGS, Home.DEVICES, Home.RULES, Home.HOME}) {
      h.showPage(dest);
      Motion.reset(h.scroll);
      measure(v, 360, 796);
      v.jumpDrawablesToCurrentState();
      int width = previous.getWidth(), height = h.header.getBottom();
      assertTrue(height > 0);
      Bitmap fresh = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
      v.draw(new Canvas(fresh));
      retained.save();
      retained.clipRect(0, 0, width, height);
      v.draw(retained);
      retained.restore();
      Bitmap after = Bitmap.createBitmap(previous, 0, 0, width, height);
      assertTrue(
          "old glyphs on page " + dest + " with wallpaper " + wallpaper, fresh.sameAs(after));
      after.recycle();
      fresh.recycle();
    }
    ((Backdrop) v.getBackground()).wallpaper(false);
    previous.recycle();
  }

  @Test
  public void example() throws Exception {
    org.robolectric.shadows.ShadowBuild.setModel("Xiaomi 14 Ultra");
    org.robolectric.shadows.ShadowBuild.setManufacturer("Xiaomi");
    var app = RuntimeEnvironment.getApplication();
    String mac = "11:22:33:44:55:66";
    var association =
        org.robolectric.shadows.AssociationInfoBuilder.newBuilder()
            .setId(42)
            .setDeviceMacAddress(mac)
            .setPackageName(app.getPackageName())
            .build();
    Shadows.shadowOf(app.getSystemService(android.companion.CompanionDeviceManager.class))
        .addAssociation(association);
    try (var controller = Robolectric.buildActivity(Home.class).setup()) {
      Home a = controller.get();
      var prefs = Store.of(a);
      screen(a, 360, 780, "new");
      var e =
          prefs
              .edit()
              .putString("pod", mac)
              .putString("peer", "10:11:22:33:44:55")
              .putString("peerName", "Galaxy Z Flip6")
              .putBoolean("autoOpen", false)
              .putBoolean("switch", true);
      long now = System.currentTimeMillis();
      int[] data = {82, 79, 51};
      for (int i = 0; i < 3; i++) Store.storePart(e, Store.PARTS[i], data[i], i == 2, now);
      e.commit();
      Monitor.active = Monitor.connected = Monitor.modeAvailable = true;
      Monitor.confirmedMode = 2;
      Monitor.modeNote = "耳机已回读降噪";
      Monitor.localStream = 0;
      Monitor.peerFlags = PeerWire.MANAGED;
      Monitor.radio = () -> new Routes.Snapshot(2, 2, 2, 0);
      repaintHeader(a, false);
      repaintHeader(a, true);
      for (var style : Appearance.Style.values()) {
        prefs.edit().putString("appStyle", style.name()).commit();
        a.buildScreen();
        a.showPage(Home.HOME);
        screen(a, 374, 786, style.name());

        group(a, "W" + style.name());
        if (style == Appearance.Style.GLASS || style == Appearance.Style.NIGHT) {
          screen(a, 320, 686, style.name() + "Narrow");
          a.showPage(Home.DUAL);
          screen(a, 374, 806, style.name() + "Dual");
          a.showPage(Home.SETTINGS);
          screen(a, 374, 786, style.name() + "Settings");
          a.showPage(Home.DEVICES);
          screen(a, 374, 806, style.name() + "Devices");
          a.goBack();
          a.showPage(Home.APPEARANCE);
          screen(a, 374, 786, style.name() + "Pick");
          a.showPage(Home.WIDGETS);
          screen(a, 374, 786, style.name() + "Widgets");
          if (style == Appearance.Style.GLASS) {
            for (int index : new int[] {0, 2, 6, 8, 11, 15}) {
              a.widgetPicker.selectSize(index);
              screen(a, 320, 725, "pick" + index);
            }
            a.widgetPicker.selectSize(10);
          }
        }
      }
      a.prefs.edit().putString("appStyle", "GLASS").commit();
      a.buildScreen();
      a.showPage(Home.WIDGETS);
      WidgetPin.begin(a.prefs, 10, new int[] {4}, "preview", WidgetPin.now() - 4800);
      a.widgetPicker.checkResult();
      screen(a, 360, 786, "MiHelp");
    } finally {
      Monitor.active = Monitor.connected = Monitor.modeAvailable = false;
      Monitor.radio = null;
      Monitor.confirmedMode = 0;
      Monitor.peerFlags = -1;
      Monitor.localStream = -1;
    }
  }
}
