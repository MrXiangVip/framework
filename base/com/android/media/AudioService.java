package com.android.media;

import java.util.ArrayList;
import java.util.List;

/** Process-local audio policy and mixer owner; designed for a future Binder service. */
public final class AudioService {
    public static final int STREAM_MUSIC = 3, STREAM_RING = 2, STREAM_NOTIFICATION = 5, STREAM_ALARM = 4;
    private static final AudioService INSTANCE = new AudioService();
    private final int[] volumes = new int[8];
    private final List<AudioTrack> tracks = new ArrayList<>();
    private final AudioMixer mixer = new AudioMixer();
    private final Thread mixerThread;
    private volatile boolean running = true;
    private AudioOutput output;
    private AudioFocusRequest focus;
    private AudioService() {
        for (int i = 0; i < volumes.length; i++) volumes[i] = 100;
        mixerThread = new Thread(this::mixLoop, "framework-audio-mixer");
        mixerThread.setDaemon(true); mixerThread.start();
    }
    public static AudioService getInstance() { return INSTANCE; }
    public synchronized int getStreamVolume(int stream) { checkStream(stream); return volumes[stream]; }
    public synchronized void setStreamVolume(int stream, int volume) { checkStream(stream); volumes[stream] = Math.max(0, Math.min(100, volume)); }
    public synchronized boolean requestAudioFocus(AudioFocusRequest request) {
        if (focus == request) return true;
        if (focus != null) focus.listener.onAudioFocusChange(
                request.gain == AudioFocusRequest.GAIN_TRANSIENT_MAY_DUCK ? AudioFocusRequest.LOSS_TRANSIENT_CAN_DUCK : AudioFocusRequest.LOSS);
        focus = request; request.listener.onAudioFocusChange(request.gain); return true;
    }
    public synchronized void abandonAudioFocus(AudioFocusRequest.Listener listener) {
        if (focus != null && focus.listener == listener) { focus = null; listener.onAudioFocusChange(0); }
    }
    synchronized void register(AudioTrack track) { if (!tracks.contains(track)) tracks.add(track); notifyAll(); }
    synchronized void unregister(AudioTrack track) { tracks.remove(track); }
    public synchronized List<AudioTrack> snapshotTracks() { return new ArrayList<>(tracks); }
    private void mixLoop() {
        for (;;) {
            try {
                synchronized (this) { while (running && tracks.isEmpty()) wait(); if (!running) return; }
                List<AudioTrack> active = snapshotTracks();
                AudioTrack first = active.get(0);
                if (output == null) { output = new JavaSoundAudioOutput(); output.start(first.getSampleRate(), first.getChannelCount()); }
                byte[] pcm = mixer.mix(active, 4096);
                boolean data = false; for (byte value : pcm) if (value != 0) { data = true; break; }
                if (data) output.write(pcm, 0, pcm.length); else Thread.sleep(5);
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            catch (Exception unavailable) { try { Thread.sleep(250); } catch (InterruptedException e) { return; } }
        }
    }
    private static void checkStream(int stream) { if (stream < 0 || stream >= 8) throw new IllegalArgumentException("Invalid stream"); }
}
