#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../../.."
mkdir -p out/desktop-tests
mapfile -t sources < <(rg --files base/com/android -g '*.java')
javac -encoding UTF-8 -cp 'libs/*' -h out/desktop-tests -d out/framework/classes "${sources[@]}"
bash packages/apps/build.sh --framework-classes out/framework/classes launcher
DESKTOP_TEST_JDK="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
gcc -fPIC -shared -I"$DESKTOP_TEST_JDK/include" -I"$DESKTOP_TEST_JDK/include/linux" -Iout/desktop-tests -o out/desktop-tests/libwindow.so base/com/android/XWindow.c -lX11
gcc -Wall -Wextra -o out/desktop-tests/desktop-window packages/apps/launcher/tests/desktop-window.c -lX11
DESKTOP_TEST_CP='out/framework/classes:out/system/app/launcher/launcher.apk:out/desktop-tests:libs/*'
javac -encoding UTF-8 -cp "$DESKTOP_TEST_CP" -d out/desktop-tests packages/apps/launcher/tests/DesktopLayoutTest.java packages/apps/launcher/tests/DesktopEditingTest.java packages/apps/launcher/tests/NativeDesktopEditingTest.java packages/apps/launcher/tests/DesktopWindowTest.java tests/com/android/wm/WindowSizeTest.java tests/com/android/view/WindowAttributesTest.java
java -Djava.awt.headless=true -cp "$DESKTOP_TEST_CP" com.android.wm.WindowSizeTest
java -Djava.awt.headless=true -cp "$DESKTOP_TEST_CP" com.android.view.WindowAttributesTest
xvfb-run -a -s '-screen 0 1280x800x24' java -Djava.awt.headless=true -Djava.library.path=out/desktop-tests -cp "$DESKTOP_TEST_CP" com.packages.launcher.DesktopWindowTest "$PWD/out/desktop-tests/desktop-window" "$PWD/out/desktop-tests/desktop.ppm"
python3 - <<'PY'
import struct, zlib
with open('out/desktop-tests/desktop.ppm', 'rb') as source:
    assert source.readline() == b'P6\n'
    width, height = map(int, source.readline().split())
    assert source.readline() == b'255\n'
    pixels = source.read()
def chunk(kind, data):
    return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data) & 0xffffffff)
rows = b''.join(b'\0' + pixels[y*width*3:(y+1)*width*3] for y in range(height))
with open('out/desktop-tests/desktop.png', 'wb') as target:
    target.write(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 2, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b''))
PY

gcc -Wall -Wextra -O2 -o out/desktop-tests/desktop-drag-driver packages/apps/launcher/tests/desktop-drag-driver.c -lX11
xvfb-run -a -s '-screen 0 1280x800x24' java -Djava.awt.headless=true -Djava.library.path=out/desktop-tests -cp "$DESKTOP_TEST_CP" com.packages.launcher.NativeDesktopEditingTest "$PWD/out/desktop-tests/desktop-drag-driver"
