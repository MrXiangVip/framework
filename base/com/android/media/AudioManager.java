package com.android.media;

/** Application-facing audio control API. */
public final class AudioManager {
    public static final int STREAM_MUSIC = AudioService.STREAM_MUSIC, STREAM_RING = AudioService.STREAM_RING,
            STREAM_NOTIFICATION = AudioService.STREAM_NOTIFICATION, STREAM_ALARM = AudioService.STREAM_ALARM;
    private final AudioService service;
    public AudioManager() { service = AudioService.getInstance(); }
    public int getStreamVolume(int stream) { return service.getStreamVolume(stream); }
    public void setStreamVolume(int stream, int volume) { service.setStreamVolume(stream, volume); }
    public boolean requestAudioFocus(AudioFocusRequest request) { return service.requestAudioFocus(request); }
    public void abandonAudioFocus(AudioFocusRequest.Listener listener) { service.abandonAudioFocus(listener); }
    public AudioTrack createAudioTrack(int sampleRate, int channels) { return new AudioTrack(service, sampleRate, channels); }
}
