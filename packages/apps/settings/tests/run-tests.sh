#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../../.."
mapfile -t sources < <(rg --files base/com/android -g '*.java')
javac -encoding UTF-8 -source 8 -target 8 -cp 'libs/*' -d out/framework/classes "${sources[@]}"
bash packages/apps/build.sh settings launcher
mkdir -p out/settings-tests
javac -encoding UTF-8 -source 8 -target 8 -cp 'out/framework/classes:out/system/app/settings/settings.apk:out/system/app/launcher/launcher.apk:libs/*' -d out/settings-tests packages/apps/settings/tests/DisabledAppsTest.java packages/apps/settings/tests/WallpaperTest.java tests/com/android/wallpaper/WallpaperStoreTest.java tests/com/android/wallpaper/AnimatedWallpaperTest.java tests/com/android/wallpaper/WaterRippleTest.java packages/apps/launcher/tests/AnimatedDesktopTest.java
SETTINGS_TEST_JDK="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
gcc -O2 -fPIC -shared -I"$SETTINGS_TEST_JDK/include" -I"$SETTINGS_TEST_JDK/include/linux" -Ibase -o out/settings-tests/libwindow.so base/com/android/XWindow.c -lX11
gcc -O2 -o out/settings-tests/x11-driver tests/x11_browser_driver.c -lX11
xvfb-run -a -s '-screen 0 1024x900x24' java -Djava.awt.headless=true -Djava.library.path=out/settings-tests -cp 'out/settings-tests:out/framework/classes:out/system/app/settings/settings.apk:out/system/app/launcher/launcher.apk:libs/*' com.packages.settings.DisabledAppsTest out/settings-tests/x11-driver

java -Djava.awt.headless=true -cp 'out/settings-tests:out/framework/classes:libs/*' com.android.wallpaper.WallpaperStoreTest
xvfb-run -a -s '-screen 0 1280x900x24' java -Djava.awt.headless=true -Djava.library.path=out/settings-tests -cp 'out/settings-tests:out/framework/classes:out/system/app/settings/settings.apk:out/system/app/launcher/launcher.apk:libs/*' com.packages.settings.WallpaperTest out/settings-tests/x11-driver

java -Djava.awt.headless=true -cp 'out/settings-tests:out/framework/classes:libs/*' com.android.wallpaper.AnimatedWallpaperTest
java -Djava.awt.headless=true -cp 'out/settings-tests:out/framework/classes:out/system/app/launcher/launcher.apk:libs/*' com.packages.launcher.AnimatedDesktopTest

java -Djava.awt.headless=true -cp 'out/settings-tests:out/framework/classes:libs/*' com.android.wallpaper.WaterRippleTest
