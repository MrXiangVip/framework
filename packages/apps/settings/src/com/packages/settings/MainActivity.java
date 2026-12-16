package com.packages.settings;

import com.android.app.Activity;

public class MainActivity extends Activity {
    @Override protected void onCreate() {
        super.onCreate();
        getWindow().setLayout(640, 800);
        setContentView(R.layout.activity_main);
    }
    @Override protected void onPause() {
        com.android.view.View view = findViewById("settings");
        if (view instanceof SettingsView) ((SettingsView) view).setWallpaperResumed(false);
        super.onPause();
    }
    @Override protected void onResume() {
        super.onResume();
        com.android.view.View view = findViewById("settings");
        if (view instanceof SettingsView) ((SettingsView) view).setWallpaperResumed(true);
    }
    @Override protected void onDestroy() {
        com.android.view.View view = findViewById("settings");
        if (view instanceof SettingsView) ((SettingsView) view).close();
        super.onDestroy();
    }
}