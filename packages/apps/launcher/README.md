# Launcher

Standalone application for this repository's desktop JVM framework.
Package name: `com.packages.launcher`.

From the repository root with JDK 8 or later:

```powershell
powershell -ExecutionPolicy Bypass -File packages/apps/launcher/build.ps1
```

On Linux (Bash 4.4 or later):

```bash
bash packages/apps/launcher/build.sh
```

Output: `out/system/app/launcher/launcher.apk`.
Framework dependencies compile separately into `out/framework/classes`.
Only application classes, the text manifest and `res/` enter the archive.

This is a JAR/ZIP package for the desktop JVM, not an installable Android APK.
It contains Java bytecode rather than DEX, and has no Android resource table or
Android APK signature. PMS scans the output directory and passes the APK path
through AMS/Zygote to ActivityThread, which loads application classes separately.
Run build.sh on Linux to build all packages/apps applications and start the framework. The standalone
application build scripts only build the package.

The desktop supports horizontal swipes (or left-button mouse drags) across icons
and empty grid space to change pages. Each page holds nine apps. Drag at least
one sixth of the window width (minimum 48 pixels), then release to change one
page. A quick horizontal flick of at least 40 pixels can also turn a page.
Adjacent pages move together and remain visible throughout the drag. Releasing
animates the track into place over 200 ms; short drags spring back. Page grids
and icons are loaded once, and only visible pages are drawn. Vertical drags and cancelled
pointers do not change pages or launch an app. Normal taps still launch apps.
The previous/next buttons and page indicator remain available.

Right-click an icon to open a compact floating menu beside it. The menu stays
inside the window and closes when clicking outside or pressing Escape.
Choosing 删除 or 停用 opens a centered confirmation dialog. User installations can be
deleted after confirmation; ordinary system applications can be disabled.
HOME, privileged and core packages are protected by the service. Installation
files and application data are retained when disabling; deletion retains app data.
Use the bottom **已停用应用** button to re-enable applications, or **刷新** to
reload the registered desktop entries. Ordinary builds under `out/system/app`
are system applications and therefore offer disable, not delete.

See [package management](../../../doc/PACKAGE_REMOVAL.md) for persistence,
recovery, installation paths and limitations. Management and native input tests:

```bash
bash tests/run-package-removal-tests.sh --native
```

Run gesture regression checks with:

```bash
bash packages/apps/launcher/tests/run-tests.sh
```

Launcher uses an undecorated EWMH desktop window covering the entire logical X11
screen, including the panel area. Ordinary application windows remain above it;
it does not request application fullscreen or exclusive keyboard focus. Screen
size changes resize the desktop automatically. This relies on the host window
manager honoring `_NET_WM_WINDOW_TYPE_DESKTOP`. Under WSLg it belongs to the
Linux X11 display; it does not replace the Windows desktop or Explorer. Multiple
monitors currently share one logical X11 desktop rather than separate Launchers.

Desktop window sizing, native X11 properties, stacking and screenshot checks:

```bash
bash packages/apps/launcher/tests/run-desktop-tests.sh
```

The native check uses Xvfb without a window manager; host WM integration still
needs validation on the target Linux desktop. Screenshot: `out/desktop-tests/desktop.png`.
