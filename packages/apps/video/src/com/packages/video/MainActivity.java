package com.packages.video;

import com.android.app.Activity;

public class MainActivity extends Activity {
    @Override protected void onCreate() {
        super.onCreate();
        getWindow().setLayout(1080, 720);
        setContentView(R.layout.activity_main);
        ((VideoView) findViewById("video")).setFullscreenListener(value -> getWindow().setFullscreen(value));
    }
    @Override protected void onDestroy() {
        VideoView video = (VideoView) findViewById("video");
        if (video != null) video.closePlayer();
        super.onDestroy();
    }
}
