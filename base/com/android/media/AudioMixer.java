package com.android.media;

import java.util.List;

/** Small signed-16 PCM mixer used by the first audio service implementation. */
public final class AudioMixer {
    public byte[] mix(List<AudioTrack> tracks, int bytes) {
        if (bytes < 0 || (bytes & 1) != 0) throw new IllegalArgumentException("PCM bytes must be even");
        int[] sum = new int[bytes / 2];
        for (AudioTrack track : tracks) {
            byte[] data = track.drain(bytes);
            for (int i = 0; i + 1 < data.length; i += 2) sum[i / 2] += (short)((data[i] & 255) | (data[i + 1] << 8));
        }
        byte[] out = new byte[bytes];
        for (int i = 0; i < sum.length; i++) { int v = Math.max(-32768, Math.min(32767, sum[i])); out[i*2]=(byte)v; out[i*2+1]=(byte)(v >>> 8); }
        return out;
    }
}
