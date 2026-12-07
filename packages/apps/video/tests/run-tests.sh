#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../../.."
VIDEO_TEST_DIR="$(mktemp -d /tmp/framework-video-tests.XXXXXX)"
trap 'rm -rf -- "$VIDEO_TEST_DIR"' EXIT
mkdir -p "$VIDEO_TEST_DIR/classes" out/video-tests
mapfile -t sources < <(rg --files base/com/android -g '*.java')
javac -encoding UTF-8 -source 8 -target 8 -cp 'libs/*' -d "$VIDEO_TEST_DIR/classes" "${sources[@]}"
python3 base/tools/install_fonts.py --classes "$VIDEO_TEST_DIR/classes"
bash packages/apps/build.sh --framework-classes "$VIDEO_TEST_DIR/classes" video
VIDEO_TEST_CP="$VIDEO_TEST_DIR/classes:out/system/app/video/video.apk:libs/*"
javac -encoding UTF-8 -source 8 -target 8 -cp "$VIDEO_TEST_CP" -d "$VIDEO_TEST_DIR/classes" packages/apps/video/tests/VideoPlayerTest.java
javac -encoding UTF-8 -source 8 -target 8 -cp "$VIDEO_TEST_CP" -d "$VIDEO_TEST_DIR/classes" tests/com/android/view/WindowAttributesTest.java tests/com/android/view/WindowCloseLifecycleTest.java tests/com/android/wm/WindowSizeTest.java
java -Djava.awt.headless=true -cp "$VIDEO_TEST_CP" com.android.view.WindowAttributesTest
java -Djava.awt.headless=true -cp "$VIDEO_TEST_CP" com.android.view.WindowCloseLifecycleTest
java -Djava.awt.headless=true -cp "$VIDEO_TEST_CP" com.android.wm.WindowSizeTest
ffmpeg -v error -f lavfi -i 'testsrc2=size=1280x720:rate=30' -t 20 -c:v mpeg4 -q:v 8 -threads 2 "$VIDEO_TEST_DIR/sample.mp4"
if [[ "${1:-}" == "--native" ]]; then
    VIDEO_TEST_JDK="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
    gcc -O2 -fPIC -shared -I"$VIDEO_TEST_JDK/include" -I"$VIDEO_TEST_JDK/include/linux" -Ibase -o "$VIDEO_TEST_DIR/libwindow.so" base/com/android/XWindow.c -lX11
    gcc -O2 -o "$VIDEO_TEST_DIR/driver" tests/x11_browser_driver.c -lX11
    gcc -O2 -o "$VIDEO_TEST_DIR/fullscreen-wm" packages/apps/video/tests/fullscreen-wm.c -lX11
    export VIDEO_TEST_DIR VIDEO_TEST_CP
    xvfb-run -a -s '-screen 0 1280x900x24' bash -c '
        "$VIDEO_TEST_DIR/fullscreen-wm" > "$VIDEO_TEST_DIR/wm.log" &
        VIDEO_WM_PID=$!
        trap '\''kill "$VIDEO_WM_PID" 2>/dev/null || true'\'' EXIT
        for attempt in {1..50}; do if rg -q ready "$VIDEO_TEST_DIR/wm.log"; then break; fi; sleep .02; done
        java -Djava.awt.headless=true -Djava.library.path="$VIDEO_TEST_DIR" -cp "$VIDEO_TEST_CP" com.packages.video.VideoPlayerTest "$VIDEO_TEST_DIR/sample.mp4" "$VIDEO_TEST_DIR/history.properties" "$VIDEO_TEST_DIR/driver"
    '
else
    java -Djava.awt.headless=true -cp "$VIDEO_TEST_CP" com.packages.video.VideoPlayerTest "$VIDEO_TEST_DIR/sample.mp4" "$VIDEO_TEST_DIR/history.properties"
fi
