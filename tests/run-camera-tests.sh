#!/usr/bin/env bash
set -euo pipefail
REPO_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
JDK_HOME="${JDK_HOME:-/usr/lib/jvm/java-8-openjdk-amd64}"
TEST_OUT="$REPO_ROOT/out/camera-tests"
mkdir -p "$TEST_OUT"
JNI_INC=("-I$JDK_HOME/include" "-I$JDK_HOME/include/linux")
gcc -O2 -Wall -Wextra -Werror -fPIC "${JNI_INC[@]}" -shared -o "$TEST_OUT/libcamera.so" base/com/android/CameraV4l2.c
gcc -O2 -Wall -Wextra -Werror "${JNI_INC[@]}" -o "$TEST_OUT/camera-pixels-test" tests/native/camera_pixels_test.c
"$TEST_OUT/camera-pixels-test"
bash packages/apps/build.sh camera
javac -encoding UTF-8 -cp "out/framework/classes:out/system/app/camera/camera.apk" -d "$TEST_OUT" tests/com/android/server/camera/CameraServiceTest.java
java -Djava.awt.headless=true -Djava.library.path="$TEST_OUT" -cp "$TEST_OUT:out/framework/classes:out/system/app/camera/camera.apk" com.android.server.camera.CameraServiceTest
