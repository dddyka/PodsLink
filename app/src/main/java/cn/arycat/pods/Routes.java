// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.bluetooth.*;
import android.content.Context;
import android.media.*;
import java.util.function.Consumer;

final class Routes implements BluetoothProfile.ServiceListener, Handoff.Route {
  final Context c;
  final BluetoothAdapter adapter;
  final BluetoothDevice pod;
  final AudioManager audio;
  final Consumer<Boolean> changed;
  BluetoothA2dp a2dp;
  Runnable beforeRelease = () -> {};

  private boolean closed;

  Routes(Context c, BluetoothAdapter adapter, String address, Consumer<Boolean> changed) {
    this.c = c;
    this.adapter = adapter;
    this.changed = changed;
    pod = adapter.getRemoteDevice(address);
    audio = c.getSystemService(AudioManager.class);
  }

  void start() {
    if (!closed) adapter.getProfileProxy(c, this, BluetoothProfile.A2DP);
  }

  @Override
  public void onServiceConnected(int type, BluetoothProfile proxy) {
    if (closed) {
      adapter.closeProfileProxy(type, proxy);
      return;
    }
    if (type == BluetoothProfile.A2DP) a2dp = (BluetoothA2dp) proxy;

    changed.accept(connected());
  }

  @Override
  public void onServiceDisconnected(int type) {
    if (type == BluetoothProfile.A2DP) a2dp = null;

    if (!closed) changed.accept(connected());
  }

  public boolean available() {
    return a2dp != null;
  }

  public String address() {
    return pod.getAddress();
  }

  public boolean connected() {
    try {
      return a2dp != null && a2dp.getConnectionState(pod) == BluetoothProfile.STATE_CONNECTED;
    } catch (SecurityException e) {
      return false;
    }
  }

  public boolean released() {
    try {
      return a2dp != null && a2dp.getConnectionState(pod) == BluetoothProfile.STATE_DISCONNECTED;
    } catch (SecurityException ex) {
      return false;
    }
  }

  public boolean canRequest(boolean connect) {
    try {
      return available() && associated();
    } catch (RuntimeException ex) {
      return false;
    }
  }

  public boolean streaming() {
    try {
      return connected()
          && (a2dp.isA2dpPlaying(pod) || (audio.isMusicActive() && !competingOutput()));
    } catch (SecurityException e) {
      return false;
    }
  }

  public boolean blockedByCall() {
    return audio.getMode() != AudioManager.MODE_NORMAL;
  }

  public boolean competingOutput() {
    for (AudioDeviceInfo out : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
      switch (out.getType()) {
        case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
        case AudioDeviceInfo.TYPE_WIRED_HEADSET:
        case AudioDeviceInfo.TYPE_USB_HEADSET:
          return true;
        case AudioDeviceInfo.TYPE_BLE_HEADSET:
        case AudioDeviceInfo.TYPE_BLE_SPEAKER:
        case AudioDeviceInfo.TYPE_HEARING_AID:
          if (!pod.getAddress().equalsIgnoreCase(out.getAddress())) return true;
          break;
        case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
          if (!out.getAddress().isEmpty()
              && !"02:00:00:00:00:00".equals(out.getAddress())
              && !pod.getAddress().equalsIgnoreCase(out.getAddress())) return true;
      }
    }
    return false;
  }

  boolean associated() {
    return Presence.association(c, pod.getAddress()) >= 0;
  }

  public boolean change(boolean connect) {
    try {
      if (!associated()) return false;
      if (!connect) beforeRelease.run();
      int rc = connect ? pod.connect() : pod.disconnect();
      return rc == BluetoothStatusCodes.SUCCESS || (connect ? connected() : released());
    } catch (RuntimeException ex) {
      return false;
    }
  }

  void close() {
    closed = true;
    if (a2dp != null) adapter.closeProfileProxy(BluetoothProfile.A2DP, a2dp);

    a2dp = null;
  }
}
