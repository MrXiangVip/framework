#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../../.."
bash packages/apps/launcher/build.sh
mkdir -p out/launcher-tests
javac -encoding UTF-8 -cp out/framework/classes:out/system/app/launcher/launcher.apk -d out/launcher-tests packages/apps/launcher/tests/DesktopLayoutStoreTest.java packages/apps/launcher/tests/DesktopEditingTest.java packages/apps/launcher/tests/DesktopPagesTest.java packages/apps/launcher/tests/DesktopLayoutTest.java packages/apps/launcher/tests/LauncherManagementTest.java
java -Djava.awt.headless=true -cp out/launcher-tests:out/framework/classes:out/system/app/launcher/launcher.apk com.packages.launcher.DesktopPagesTest

java -Djava.awt.headless=true -cp out/launcher-tests:out/framework/classes:out/system/app/launcher/launcher.apk com.packages.launcher.DesktopLayoutTest
java -Djava.awt.headless=true -cp out/launcher-tests:out/framework/classes:out/system/app/launcher/launcher.apk com.packages.launcher.LauncherManagementTest

java -Djava.awt.headless=true -cp out/launcher-tests:out/framework/classes:out/system/app/launcher/launcher.apk com.packages.launcher.DesktopLayoutStoreTest
java -Djava.awt.headless=true -cp out/launcher-tests:out/framework/classes:out/system/app/launcher/launcher.apk com.packages.launcher.DesktopEditingTest
