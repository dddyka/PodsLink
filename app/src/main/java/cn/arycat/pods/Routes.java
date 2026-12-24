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
  BluetoothHeadset hfp;
  private boolean observingMode, observingOutputs;
  private final AudioDeviceCallback deviceChanges =
      new AudioDeviceCallback() {
        @Override
        public void onAudioDevicesAdded(AudioDeviceInfo[] devices) {
          onModeChanged();
        }

        @Override
        public void onAudioDevicesRemoved(AudioDeviceInfo[] devices) {
          onModeChanged();
        }
      };
  private final AudioManager.OnModeChangedListener modeChanged = mode -> onModeChanged();
  Runnable contextChanged = () -> {};

  private void onModeChanged() {
    if (!closed) contextChanged.run();
  }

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
    if (closed) return;
    try {
      adapter.getProfileProxy(c, this, BluetoothProfile.A2DP);
    } catch (RuntimeException unavailable) {
      return;
    }
    try {
      adapter.getProfileProxy(c, this, BluetoothProfile.HEADSET);
    } catch (RuntimeException unavailable) {
      // Some devices expose only a media profile.
    }
    try {
      audio.registerAudioDeviceCallback(deviceChanges, null);
      observingOutputs = true;
    } catch (RuntimeException unavailable) {
      /* sampled at every claim */
    }
    try {
      audio.addOnModeChangedListener(c.getMainExecutor(), modeChanged);
      observingMode = true;
    } catch (RuntimeException ignored) {
      // Every claim still tests AudioManager immediately before acting.
    }
  }

  @Override
  public void onServiceConnected(int type, BluetoothProfile proxy) {
    if (closed) {
      adapter.closeProfileProxy(type, proxy);
      return;
    }
    if (type == BluetoothProfile.A2DP) a2dp = (BluetoothA2dp) proxy;
    if (type == BluetoothProfile.HEADSET) hfp = (BluetoothHeadset) proxy;

    changed.accept(connected());
  }

  @Override
  public void onServiceDisconnected(int type) {
    if (type == BluetoothProfile.A2DP) a2dp = null;
    if (type == BluetoothProfile.HEADSET) hfp = null;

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
    } catch (RuntimeException e) {
      return false;
    }
  }

  public boolean released() {
    try {
      return a2dp != null && a2dp.getConnectionState(pod) == BluetoothProfile.STATE_DISCONNECTED;
    } catch (RuntimeException ex) {
      return false;
    }
  }

  // A2DP may disappear a little earlier than hands-free audio or the classic link.
  public boolean handsFreeReleased() {
    try {
      return hfp == null || hfp.getConnectionState(pod) == BluetoothProfile.STATE_DISCONNECTED;
    } catch (RuntimeException unavailable) {
      return false;
    }
  }

  public boolean classicLinkUp() {
    try {
      return pod.isConnected(BluetoothDevice.TRANSPORT_BREDR);
    } catch (RuntimeException unavailable) {
      return false;
    }
  }

  boolean paired() {
    try {
      return pod.getBondState() == BluetoothDevice.BOND_BONDED;
    } catch (RuntimeException ex) {
      return false;
    }
  }

  public boolean canRequest(boolean connect) {
    try {
      return available() && paired() && associated();
    } catch (RuntimeException ex) {
      return false;
    }
  }

  public boolean streaming() {
    try {
      return connected()
          && (a2dp.isA2dpPlaying(pod) || (audio.isMusicActive() && !competingOutput()));
    } catch (RuntimeException e) {
      return false;
    }
  }

  public boolean positivelyIdle() {
    try {
      return connected()
          && !a2dp.isA2dpPlaying(pod)
          && !audio.isMusicActive()
          && (hfp == null || !hfp.isAudioConnected(pod));
    } catch (RuntimeException unavailable) {
      return false;
    }
  }

  public boolean blockedByCall() {
    try {
      return audio.getMode() != AudioManager.MODE_NORMAL
          || (hfp != null && hfp.isAudioConnected(pod));
    } catch (RuntimeException unavailable) {
      return true;
    }
  }

  public boolean competingOutput() {
    AudioDeviceInfo[] devices;
    try {
      devices = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
    } catch (RuntimeException unavailable) {
      return true;
    }
    if (devices == null) return true;
    for (AudioDeviceInfo out : devices) {
      switch (out.getType()) {
        case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
        case AudioDeviceInfo.TYPE_WIRED_HEADSET:
        case AudioDeviceInfo.TYPE_USB_HEADSET:
        case AudioDeviceInfo.TYPE_USB_DEVICE:
        case AudioDeviceInfo.TYPE_USB_ACCESSORY:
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

  int streamState() {
    try {
      if (!connected()) return -1;
      return a2dp.isA2dpPlaying(pod)
          ? BluetoothProfile.STATE_CONNECTED
          : BluetoothProfile.STATE_DISCONNECTED;
    } catch (RuntimeException unavailable) {
      return -1;
    }
  }

  record Snapshot(int acl, int media, int handsFree, int playing) {
    private static int state(int n) {
      return switch (n) {
        case BluetoothProfile.STATE_CONNECTED -> R.string.connected_short;
        case BluetoothProfile.STATE_DISCONNECTED -> R.string.radio_none;
        case BluetoothProfile.STATE_CONNECTING -> R.string.radio_join;
        case BluetoothProfile.STATE_DISCONNECTING -> R.string.radio_leave;
        default -> R.string.radio_unknown;
      };
    }

    int field(int index) {
      return switch (index) {
        case 0 -> state(acl);
        case 1 -> state(media);
        case 2 ->
            media != BluetoothProfile.STATE_CONNECTED
                ? state(media)
                : playing == BluetoothProfile.STATE_CONNECTED
                    ? R.string.radio_play
                    : playing == BluetoothProfile.STATE_DISCONNECTED
                        ? R.string.radio_idle
                        : R.string.radio_unknown;
        case 3 -> state(handsFree);
        default -> R.string.radio_unknown;
      };
    }

    int description() {
      if (media != BluetoothProfile.STATE_CONNECTED) return state(media);
      return playing == BluetoothProfile.STATE_CONNECTED
          ? R.string.live_music
          : playing == BluetoothProfile.STATE_DISCONNECTED
              ? R.string.live_idle
              : R.string.connected;
    }
  }

  Snapshot snapshot() {
    int acl = -1, media = -1, hf = -1, playing = -1;
    try {
      if (pod.getBondState() != BluetoothDevice.BOND_BONDED) return new Snapshot(-1, -1, -1, -1);
      acl =
          pod.isConnected(BluetoothDevice.TRANSPORT_BREDR)
              ? BluetoothProfile.STATE_CONNECTED
              : BluetoothProfile.STATE_DISCONNECTED;
    } catch (RuntimeException ignored) {
    }
    try {
      if (a2dp != null) {
        media = a2dp.getConnectionState(pod);
        playing =
            a2dp.isA2dpPlaying(pod)
                ? BluetoothProfile.STATE_CONNECTED
                : BluetoothProfile.STATE_DISCONNECTED;
      }
    } catch (RuntimeException ignored) {
    }
    try {
      if (hfp != null) hf = hfp.getConnectionState(pod);
    } catch (RuntimeException ignored) {
    }
    return new Snapshot(acl, media, hf, playing);
  }

  boolean associated() {
    return Presence.association(c, pod.getAddress()) >= 0;
  }

  public boolean change(boolean connect) {
    try {
      if (!canRequest(connect) || blockedByCall()) return false;
      if (connect && !released()) return connected();
      if (!connect && !connected()) return released() && handsFreeReleased();
      if (!connect) beforeRelease.run();
      int rc = connect ? pod.connect() : pod.disconnect();
      return rc == BluetoothStatusCodes.SUCCESS || (connect ? connected() : released());
    } catch (RuntimeException ex) {
      return false;
    }
  }

  void close() {
    closed = true;
    if (observingOutputs) {
      try {
        audio.unregisterAudioDeviceCallback(deviceChanges);
      } catch (RuntimeException ignored) {
      }
      observingOutputs = false;
    }
    if (observingMode) {
      try {
        audio.removeOnModeChangedListener(modeChanged);
      } catch (RuntimeException ignored) {
      }
      observingMode = false;
    }
    if (hfp != null) adapter.closeProfileProxy(BluetoothProfile.HEADSET, hfp);
    hfp = null;
    if (a2dp != null) adapter.closeProfileProxy(BluetoothProfile.A2DP, a2dp);

    a2dp = null;
  }
}
