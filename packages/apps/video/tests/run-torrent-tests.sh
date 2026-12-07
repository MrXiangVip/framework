#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../../.."
TORRENT_TEST_DIR="$(mktemp -d /tmp/framework-torrent-tests.XXXXXX)"
trap 'rm -rf -- "$TORRENT_TEST_DIR"' EXIT
mkdir -p "$TORRENT_TEST_DIR/classes" "$TORRENT_TEST_DIR/fixture/bundle" out/video-tests
mapfile -t sources < <(rg --files base/com/android -g '*.java')
javac -encoding UTF-8 -source 8 -target 8 -cp 'libs/*' -d "$TORRENT_TEST_DIR/classes" "${sources[@]}"
python3 base/tools/install_fonts.py --classes "$TORRENT_TEST_DIR/classes"
bash packages/apps/build.sh --framework-classes "$TORRENT_TEST_DIR/classes" video
TORRENT_TEST_CP="$TORRENT_TEST_DIR/classes:out/system/app/video/video.apk:libs/*"
javac -encoding UTF-8 -source 8 -target 8 -cp "$TORRENT_TEST_CP" -d "$TORRENT_TEST_DIR/classes" packages/apps/video/tests/TorrentTest.java packages/apps/video/tests/TorrentUiTest.java packages/apps/video/tests/MagnetTest.java
ffmpeg -v error -f lavfi -i 'testsrc2=size=1280x720:rate=24' -t 35 -c:v mpeg4 -q:v 4 -movflags +faststart -threads 2 "$TORRENT_TEST_DIR/fixture/bundle/sample.mp4"
python3 - "$TORRENT_TEST_DIR/fixture" <<'PY'
import hashlib, pathlib, sys
root = pathlib.Path(sys.argv[1])
(root/'bundle/readme.txt').write_bytes(b'non-video prefix\n' * 533)
(root/'bundle/other.mp4').write_bytes((root/'bundle/sample.mp4').read_bytes()[:131072])
def encode(v):
    if isinstance(v, int): return b'i'+str(v).encode()+b'e'
    if isinstance(v, bytes): return str(len(v)).encode()+b':'+v
    if isinstance(v, list): return b'l'+b''.join(map(encode,v))+b'e'
    return b'd'+b''.join(encode(k)+encode(v[k]) for k in sorted(v))+b'e'
names=['readme.txt','sample.mp4','other.mp4']
data=b''.join((root/'bundle'/n).read_bytes() for n in names)
info={b'name':b'bundle',b'piece length':65536,b'files':[{b'length':(root/'bundle'/n).stat().st_size,b'path':[n.encode()]} for n in names],b'pieces':b''.join(hashlib.sha1(data[i:i+65536]).digest() for i in range(0,len(data),65536))}
(root/'sample.torrent').write_bytes(encode({b'info':info}))
PY
java -Djava.awt.headless=true -cp "$TORRENT_TEST_CP" com.packages.video.TorrentTest "$TORRENT_TEST_DIR/fixture" "$TORRENT_TEST_DIR/work"

java -Djava.awt.headless=true -cp "$TORRENT_TEST_CP" com.packages.video.MagnetTest "$TORRENT_TEST_DIR/fixture" "$TORRENT_TEST_DIR/magnet-tasks"

if [[ "${1:-}" == "--native" ]]; then
    TORRENT_TEST_JDK="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
    gcc -O2 -fPIC -shared -I"$TORRENT_TEST_JDK/include" -I"$TORRENT_TEST_JDK/include/linux" -Ibase -o "$TORRENT_TEST_DIR/libwindow.so" base/com/android/XWindow.c -lX11
    gcc -O2 -o "$TORRENT_TEST_DIR/driver" tests/x11_browser_driver.c -lX11
    xvfb-run -a -s '-screen 0 1280x900x24' java -Djava.awt.headless=true -Djava.library.path="$TORRENT_TEST_DIR" -cp "$TORRENT_TEST_CP" com.packages.video.TorrentUiTest "$TORRENT_TEST_DIR/fixture" "$TORRENT_TEST_DIR/ui-tasks" "$TORRENT_TEST_DIR/driver"
    xvfb-run -a -s '-screen 0 1280x900x24' java -Djava.awt.headless=true -Djava.library.path="$TORRENT_TEST_DIR" -cp "$TORRENT_TEST_CP" com.packages.video.TorrentUiTest "$TORRENT_TEST_DIR/fixture" "$TORRENT_TEST_DIR/magnet-ui-tasks" "$TORRENT_TEST_DIR/driver" --magnet
fi
