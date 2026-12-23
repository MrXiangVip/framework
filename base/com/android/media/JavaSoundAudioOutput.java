package com.android.media;

import javax.sound.sampled.*;

/** Desktop backend; keeps the framework usable when no sound device is present. */
final class JavaSoundAudioOutput implements AudioOutput {
    private SourceDataLine line;
    public synchronized void start(int sampleRate, int channels) throws Exception {
        AudioFormat format = new AudioFormat(sampleRate, 16, channels, true, false);
        line = (SourceDataLine) AudioSystem.getLine(new DataLine.Info(SourceDataLine.class, format));
        line.open(format, Math.max(2048, sampleRate * channels / 10)); line.start();
    }
    public synchronized void write(byte[] pcm, int offset, int length) { if (line != null) line.write(pcm, offset, length); }
    public synchronized void stop() { if (line != null) line.stop(); }
    public synchronized void close() { if (line != null) { line.close(); line = null; } }
}
