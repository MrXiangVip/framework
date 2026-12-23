package com.android.media;

/** PCM device output used by the audio mixer thread. */
public interface AudioOutput extends AutoCloseable {
    void start(int sampleRate, int channels) throws Exception;
    void write(byte[] pcm, int offset, int length) throws Exception;
    void stop();
    @Override void close();
}
