#!/usr/bin/env bash
set -euo pipefail

# Resolve all inputs from this script, regardless of the caller's working directory.
REPO_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
BASE_DIR="$REPO_ROOT/base"
DESKTOP_MODE=auto
DESKTOP_ARGS=()
BUILD_ONLY=false
for option in "$@"; do
    case "$option" in
        --build-only) BUILD_ONLY=true ;;
        --native-display) DESKTOP_MODE=native ;;
        --desktop-window) DESKTOP_MODE=nested; DESKTOP_ARGS+=(--windowed) ;;
        --desktop-fullscreen) DESKTOP_MODE=nested ;;
        *) echo "Unknown option: $option" >&2; exit 2 ;;
    esac
done
cd "$BASE_DIR"
echo "$BASE_DIR"

JDK_HOME="${JDK_HOME:-/usr/lib/jvm/java-8-openjdk-amd64}"
JNI_INC=("-I${JDK_HOME}/include" "-I${JDK_HOME}/include/linux" "-I${BASE_DIR}")
JVM_LIB="${JDK_HOME}/jre/lib/amd64/server"
CP="$REPO_ROOT/libs/xmlpull-1.1.3.1.jar:$REPO_ROOT/libs/kxml2-2.3.0.jar"
FRAMEWORK_CLASSES="$REPO_ROOT/out/framework/classes"
mkdir -p "$FRAMEWORK_CLASSES"

echo "Compile framework Java and JNI headers"
mapfile -d '' -t FRAMEWORK_SOURCES < <(find com/android -name '*.java' -print0)
javac -encoding UTF-8 -cp "$CP" -h . -d "$FRAMEWORK_CLASSES" "${FRAMEWORK_SOURCES[@]}"

python3 "$REPO_ROOT/base/tools/install_fonts.py" --classes "$FRAMEWORK_CLASSES"

echo "Build all applications in packages/apps"
bash "$REPO_ROOT/packages/apps/build.sh" --framework-classes "$FRAMEWORK_CLASSES"

echo "Compile libandroid.so"
gcc -fPIC "${JNI_INC[@]}" -shared -o com/android/libandroid.so com/android/Zygote.c
export LD_LIBRARY_PATH="$BASE_DIR/com/android:${LD_LIBRARY_PATH:-}"

echo "Compile libwindow.so"
gcc -O2 -fPIC "${JNI_INC[@]}" -shared -o com/android/libwindow.so com/android/XWindow.c -lX11

echo "Compile V4L2 camera HAL"
gcc -O2 -Wall -Wextra -fPIC "${JNI_INC[@]}" -shared -o com/android/libcamera.so com/android/CameraV4l2.c

echo "Compile app_process"
g++ -D__int64="long long" "${JNI_INC[@]}" -o app_process app_main.cpp -L"$JVM_LIB" -ljvm
export LD_LIBRARY_PATH="$JVM_LIB:$LD_LIBRARY_PATH"

# Bootstrap classpath contains framework classes only; APK paths travel in launch metadata.
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-Djava.awt.headless=true -Djava.class.path=\"$FRAMEWORK_CLASSES:$CP\""

if "$BUILD_ONLY"; then exit 0; fi

echo "Start app_process / SystemServer"
exec bash "$BASE_DIR/desktop-session.sh" --mode "$DESKTOP_MODE" "${DESKTOP_ARGS[@]}" -- "$BASE_DIR/app_process"
