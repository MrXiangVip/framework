#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../../../.." && pwd)"
cd "$ROOT"
command -v mosquitto >/dev/null || { echo '请先安装 mosquitto（测试只连接本机临时 Broker）' >&2; exit 1; }
bash packages/apps/build.sh mqchat windward
WINDWARD_NETWORK_TEST_DIR="$(mktemp -d /tmp/windward-network-tests.XXXXXX)"
trap 'rm -rf -- "$WINDWARD_NETWORK_TEST_DIR"' EXIT
mkdir -p out/windward-tests
APP_CP="out/framework/classes:out/system/app/windward/windward.apk:out/system/app/mqchat/mqchat.apk"
javac -encoding UTF-8 -source 8 -target 8 -cp "$APP_CP" -d "$WINDWARD_NETWORK_TEST_DIR" packages/apps/windward/tests/PlanetNetworkTest.java
if [[ "${1:-}" == "--graphics" ]]; then
    xvfb-run -a -s '-screen 0 1280x900x24 +extension GLX' java -Djava.awt.headless=true -cp "$WINDWARD_NETWORK_TEST_DIR:$APP_CP" com.packages.windward.PlanetNetworkTest --graphics
else
    java -Djava.awt.headless=true -cp "$WINDWARD_NETWORK_TEST_DIR:$APP_CP" com.packages.windward.PlanetNetworkTest
fi
