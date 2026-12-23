package com.android.media;

/** Describes an application's request for audio focus. */
public final class AudioFocusRequest {
    public static final int GAIN = 1;
    public static final int GAIN_TRANSIENT = 2;
    public static final int GAIN_TRANSIENT_MAY_DUCK = 3;
    public interface Listener { void onAudioFocusChange(int change); }
    public static final int LOSS = -1, LOSS_TRANSIENT = -2, LOSS_TRANSIENT_CAN_DUCK = -3;
    public final int gain;
    public final Listener listener;
    public AudioFocusRequest(int gain, Listener listener) {
        if (gain < GAIN || gain > GAIN_TRANSIENT_MAY_DUCK || listener == null)
            throw new IllegalArgumentException("Invalid audio focus request");
        this.gain = gain; this.listener = listener;
    }
}
