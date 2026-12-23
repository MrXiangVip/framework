package com.android.media;

import java.io.ByteArrayOutputStream;

/** PCM stream accepted by AudioService. The first version buffers data for the mixer. */
public final class AudioTrack implements AutoCloseable {
    private final AudioService service; private final int sampleRate, channels;
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    private boolean started, closed;
    AudioTrack(AudioService service, int sampleRate, int channels) {
        if (sampleRate <= 0 || (channels != 1 && channels != 2)) throw new IllegalArgumentException("Invalid PCM format");
        this.service = service; this.sampleRate = sampleRate; this.channels = channels;
    }
    public synchronized void play() { if (closed) throw new IllegalStateException("closed"); started = true; service.register(this); }
    public synchronized int write(byte[] data, int offset, int length) {
        if (closed || !started) throw new IllegalStateException("AudioTrack is not playing");
        if (data == null || offset < 0 || length < 0 || offset > data.length - length) throw new IndexOutOfBoundsException();
        buffer.write(data, offset, length); return length;
    }
    synchronized byte[] drain(int max) { byte[] all = buffer.toByteArray(); int n = Math.min(max, all.length); byte[] out = new byte[n]; System.arraycopy(all, 0, out, 0, n); buffer.reset(); if (n < all.length) buffer.write(all, n, all.length-n); return out; }
    public synchronized void stop() { started = false; service.unregister(this); }
    public int getSampleRate() { return sampleRate; } public int getChannelCount() { return channels; }
    @Override public synchronized void close() { if (!closed) { stop(); closed = true; } }
}
