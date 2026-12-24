// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.content.*;
import android.media.*;
import android.media.session.*;
import android.os.*;
import java.util.*;
import java.util.function.BooleanSupplier;

final class Players implements Handoff.Media {
  interface Listener {
    void started(BooleanSupplier stillPlaying);
  }

  Runnable pauseEvent = () -> {}, activityChanged = () -> {};

  boolean playingNow() {
    return (trackActive && audio.isMusicActive())
        || tracks.values().stream().anyMatch(t -> playing(t.c));
  }

  boolean canControl() {
    return listening;
  }

  private boolean fallbackPause;
  final MediaSessionManager manager;
  final AudioManager audio;
  boolean trackActive, audioEventsOn;
  final AudioManager.AudioPlaybackCallback audioEvents =
      new AudioManager.AudioPlaybackCallback() {
        @Override
        public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
          if (!audioEventsOn) return;
          boolean next = mediaTrack(configs);
          if (next && !trackActive && audioEventsOn) main.postDelayed(trackStarted, 160);
          if (!next) {
            main.removeCallbacks(trackStarted);
            main.removeCallbacks(lateTrack);
          }
          boolean changed = trackActive != next;
          trackActive = next;
          if (changed) activityChanged.run();
        }
      };

  private void fallbackStarted() {
    if (audioEventsOn && trackActive) {
      if (audio.isMusicActive()) listener.started(this::playingNow);
      else main.postDelayed(lateTrack, 420);
    }
  }

  private void verifyTrack() {
    if (audioEventsOn && trackActive && audio.isMusicActive()) listener.started(this::playingNow);
  }

  final Runnable lateTrack = this::verifyTrack;
  final Runnable trackStarted = this::fallbackStarted;

  static boolean mediaTrack(List<AudioPlaybackConfiguration> configs) {
    for (AudioPlaybackConfiguration config : configs) {
      int use = config.getAudioAttributes().getUsage();
      if (use == AudioAttributes.USAGE_MEDIA || use == AudioAttributes.USAGE_GAME) return true;
    }
    return false;
  }

  final ComponentName access;
  final Handler main;
  final Listener listener;
  private final Map<MediaSession.Token, Track> tracks = new LinkedHashMap<>();
  private final MediaSessionManager.OnActiveSessionsChangedListener changes = this::update;
  private boolean listening;
  private MediaSession.Token paused;
  private final ResumeGuard ticket = new ResumeGuard();

  private static String item(MediaController c) {
    android.media.MediaMetadata m = c.getMetadata();
    if (m == null) return "";
    return java.util.Arrays.asList(
            m.getString(android.media.MediaMetadata.METADATA_KEY_MEDIA_ID),
            m.getString(android.media.MediaMetadata.METADATA_KEY_TITLE),
            m.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST),
            m.getString(android.media.MediaMetadata.METADATA_KEY_MEDIA_URI))
        .toString();
  }

  Players(Context c, Handler main, Listener listener) {
    audio = c.getSystemService(AudioManager.class);
    manager = c.getSystemService(MediaSessionManager.class);
    access = new ComponentName(c, PlayerAccess.class);
    this.main = main;
    this.listener = listener;
  }

  void enabled(boolean enabled) {
    if (!audioEventsOn) {
      try {
        audio.registerAudioPlaybackCallback(audioEvents, main);
        audioEventsOn = true;
        trackActive = mediaTrack(audio.getActivePlaybackConfigurations());
      } catch (SecurityException ignored) {
      }
    }
    if (enabled == listening) return;
    if (!enabled) {
      closeSessions();
      return;
    }
    try {
      manager.addOnActiveSessionsChangedListener(changes, access, main);
      listening = true;
      update(manager.getActiveSessions(access), false);
    } catch (SecurityException e) {
      closeSessions();
    }
  }

  private void update(List<MediaController> current) {
    update(current, true);
  }

  private void update(List<MediaController> current, boolean emit) {
    if (!listening) return;
    Set<MediaSession.Token> live = new HashSet<>();
    if (current != null)
      for (MediaController c : current) {
        live.add(c.getSessionToken());
        if (!tracks.containsKey(c.getSessionToken())) {
          Track t = new Track(c);
          tracks.put(c.getSessionToken(), t);
          c.registerCallback(t, main);
          t.sample(c.getPlaybackState(), emit);
        }
      }
    boolean removed = false;
    for (MediaSession.Token k : new ArrayList<>(tracks.keySet()))
      if (!live.contains(k)) {
        Track t = tracks.remove(k);
        removed = true;
        t.c.unregisterCallback(t);
        if (k.equals(paused)) forgetPause();
      }
    if (removed) activityChanged.run();
  }

  private final class Track extends MediaController.Callback {
    final MediaController c;
    boolean playing;

    Track(MediaController c) {
      this.c = c;
    }

    @Override
    public void onPlaybackStateChanged(PlaybackState state) {
      sample(state, true);
    }

    @Override
    public void onSessionDestroyed() {
      if (!tracks.remove(c.getSessionToken(), this)) return;
      if (c.getSessionToken().equals(paused)) forgetPause();
      activityChanged.run();
    }

    void sample(PlaybackState state, boolean emit) {
      if (!listening || tracks.get(c.getSessionToken()) != this) return;
      if (c.getSessionToken().equals(paused) && emit)
        ticket.observe(
            state != null && state.getState() == PlaybackState.STATE_PAUSED,
            item(c),
            SystemClock.elapsedRealtime());
      if (emit
          && c.getSessionToken().equals(paused)
          && state != null
          && state.getState() == PlaybackState.STATE_PAUSED) pauseEvent.run();
      boolean active = local(c) && state != null && state.getState() == PlaybackState.STATE_PLAYING;
      boolean changed = active != playing;
      if (active && !playing && emit) {
        forgetPause();
        playing = true;
        listener.started(() -> Players.playing(c));
      } else playing = active;
      if (changed) activityChanged.run();
    }
  }

  static boolean local(MediaController c) {
    MediaController.PlaybackInfo info = c.getPlaybackInfo();
    return info != null
        && info.getPlaybackType() == MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL;
  }

  static boolean playing(MediaController c) {
    PlaybackState s = c.getPlaybackState();
    return local(c) && s != null && s.getState() == PlaybackState.STATE_PLAYING;
  }

  private static boolean can(PlaybackState s, long action) {
    return s != null && (s.getActions() & (action | PlaybackState.ACTION_PLAY_PAUSE)) != 0;
  }

  public boolean pause(boolean resumable) {
    return pause(resumable, false);
  }

  boolean pauseWear() {
    return pause(true, true);
  }

  private boolean pause(boolean resumable, boolean fromWear) {
    for (Track t : tracks.values())
      if (playing(t.c) && can(t.c.getPlaybackState(), PlaybackState.ACTION_PAUSE)) {
        paused = resumable ? t.c.getSessionToken() : null;
        ticket.arm(SystemClock.elapsedRealtime(), item(t.c), fromWear);
        try {
          t.c.getTransportControls().pause();
          return true;
        } catch (RuntimeException ended) {
          forgetPause();
          return false;
        }
      }
    if (!fromWear && audio.isMusicActive()) {
      long now = SystemClock.uptimeMillis();
      try {
        audio.dispatchMediaKeyEvent(
            new android.view.KeyEvent(
                now,
                now,
                android.view.KeyEvent.ACTION_DOWN,
                android.view.KeyEvent.KEYCODE_MEDIA_PAUSE,
                0));
        audio.dispatchMediaKeyEvent(
            new android.view.KeyEvent(
                now,
                now,
                android.view.KeyEvent.ACTION_UP,
                android.view.KeyEvent.KEYCODE_MEDIA_PAUSE,
                0));
        fallbackPause = true;
        return true;
      } catch (RuntimeException ignored) {
      }
    }
    return false;
  }

  public boolean pauseObserved() {
    if (fallbackPause) return !audio.isMusicActive();
    Track t = paused == null ? null : tracks.get(paused);
    PlaybackState state = t == null ? null : t.c.getPlaybackState();
    return state != null && state.getState() == PlaybackState.STATE_PAUSED;
  }

  public void resume() {
    resume(false);
  }

  void resumeWear() {
    resume(true);
  }

  private void resume(boolean fromWear) {
    Track t = paused == null ? null : tracks.get(paused);
    if (t == null
        || !local(t.c)
        || !ticket.consume(fromWear, item(t.c), SystemClock.elapsedRealtime())) return;
    forgetPause();
    for (Track other : tracks.values()) if (playing(other.c)) return;
    PlaybackState s = t.c.getPlaybackState();
    if (s != null
        && s.getState() == PlaybackState.STATE_PAUSED
        && can(s, PlaybackState.ACTION_PLAY)) {
      try {
        t.c.getTransportControls().play();
      } catch (RuntimeException ended) {
        /* consumed */
      }
    }
  }

  public void forgetPause() {
    fallbackPause = false;
    paused = null;
    ticket.clear();
  }

  void close() {
    main.removeCallbacks(trackStarted);
    main.removeCallbacks(lateTrack);
    if (audioEventsOn) {
      audio.unregisterAudioPlaybackCallback(audioEvents);
      audioEventsOn = false;
    }
    trackActive = false;
    closeSessions();
  }

  private void closeSessions() {
    if (listening) {
      try {
        manager.removeOnActiveSessionsChangedListener(changes);
      } catch (SecurityException ignored) {
      }
    }
    listening = false;
    for (Track t : tracks.values()) t.c.unregisterCallback(t);
    boolean removed = !tracks.isEmpty();
    tracks.clear();
    forgetPause();
    if (removed && audioEventsOn) activityChanged.run();
  }
}
