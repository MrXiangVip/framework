#!/usr/bin/env bash
set -euo pipefail
REPO_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
PACKAGE_TEST_DIR="$(mktemp -d /tmp/framework-package-tests.XXXXXX)"
trap 'rm -rf -- "$PACKAGE_TEST_DIR"' EXIT
mkdir -p "$PACKAGE_TEST_DIR/classes" out/launcher-tests
mapfile -d '' -t sources < <(find base/com/android -name '*.java' -print0)
javac -encoding UTF-8 -source 8 -target 8 -cp 'libs/*' -d "$PACKAGE_TEST_DIR/classes" \
    "${sources[@]}" tests/com/android/pm/PackageRemovalTest.java
python3 base/tools/install_fonts.py --classes "$PACKAGE_TEST_DIR/classes"
bash packages/apps/build.sh --framework-classes "$PACKAGE_TEST_DIR/classes" launcher
PACKAGE_TEST_CP="$PACKAGE_TEST_DIR/classes:out/system/app/launcher/launcher.apk:libs/*"
javac -encoding UTF-8 -source 8 -target 8 -cp "$PACKAGE_TEST_CP" -d "$PACKAGE_TEST_DIR/classes" \
    packages/apps/launcher/tests/LauncherManagementTest.java packages/apps/launcher/tests/DesktopPagesTest.java
java -Djava.awt.headless=true -cp "$PACKAGE_TEST_CP" com.android.pm.PackageRemovalTest --integration
java -Djava.awt.headless=true -cp "$PACKAGE_TEST_CP" com.packages.launcher.LauncherManagementTest
java -Djava.awt.headless=true -cp "$PACKAGE_TEST_CP" com.packages.launcher.DesktopPagesTest
if [[ "${1:-}" == "--native" ]]; then
    PACKAGE_TEST_JDK="$(dirname -- "$(dirname -- "$(readlink -f -- "$(command -v javac)")")")"
    gcc -O2 -fPIC -shared -I"$PACKAGE_TEST_JDK/include" -I"$PACKAGE_TEST_JDK/include/linux" -Ibase \
        -o "$PACKAGE_TEST_DIR/libwindow.so" base/com/android/XWindow.c -lX11
    gcc -O2 -o "$PACKAGE_TEST_DIR/x11-driver" tests/x11_browser_driver.c -lX11
    xvfb-run -a -s '-screen 0 1024x900x24' java -Djava.awt.headless=true \
        -Djava.library.path="$PACKAGE_TEST_DIR" -cp "$PACKAGE_TEST_CP" \
        com.packages.launcher.LauncherManagementTest "$PACKAGE_TEST_DIR/x11-driver"
fi
