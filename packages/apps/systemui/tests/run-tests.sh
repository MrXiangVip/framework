#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../../.."
mkdir -p out/systemui-tests
bash packages/apps/build.sh systemui
SYSTEMUI_TEST_JDK="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
javac -cp 'out/framework/classes:libs/*' -h out/systemui-tests -d out/framework/classes base/com/android/wm/XWindow.java
gcc -Wall -Wextra -fPIC -shared -I"$SYSTEMUI_TEST_JDK/include" -I"$SYSTEMUI_TEST_JDK/include/linux" -Iout/systemui-tests -o out/systemui-tests/libwindow.so base/com/android/XWindow.c -lX11
gcc -Wall -Wextra -o out/systemui-tests/native-check packages/apps/systemui/tests/native-check.c -lX11
javac -source 8 -target 8 -cp 'out/framework/classes:out/system/app/systemui/systemui.apk:libs/*' -d out/systemui-tests packages/apps/systemui/tests/SystemUITest.java
xvfb-run -a -s '-screen 0 1280x800x24' java -Djava.awt.headless=true -Djava.library.path=out/systemui-tests -cp 'out/framework/classes:out/system/app/systemui/systemui.apk:out/systemui-tests:libs/*' com.packages.systemui.SystemUITest "$PWD/out/systemui-tests/native-check"
python3 - <<'PY'
import struct,zlib
with open('out/systemui-tests/desktop.ppm','rb') as f:
    assert f.readline()==b'P6\n'
    w,h=map(int,f.readline().split()); assert f.readline()==b'255\n'; p=f.read()
def chunk(t,d): return struct.pack('>I',len(d))+t+d+struct.pack('>I',zlib.crc32(t+d)&0xffffffff)
with open('out/systemui-tests/desktop.png','wb') as f:
    f.write(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',w,h,8,2,0,0,0))+chunk(b'IDAT',zlib.compress(b''.join(b'\0'+p[y*w*3:(y+1)*w*3] for y in range(h))))+chunk(b'IEND',b''))
PY
