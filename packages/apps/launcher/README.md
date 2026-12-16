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

## Desktop v1

Launcher opens as a screen-sized desktop background. The first version provides:

- A locally rendered mountain wallpaper, with no image downloads or network calls.
- Live system time/date and a monthly calendar with the current day highlighted.
  Cards appear on displays at least 1000 pixels wide and 650 pixels tall; smaller
  displays reserve the area for applications. Time updates once per minute and
  pending updates are removed when the Activity is destroyed.
- Stable three-by-three application pages using real installed APK icons and labels.
  Sparse pages keep the same icon positions and sizes; long labels are truncated.
- A translucent Dock with capacity based on screen width. Browser, file
  browser, video, calendar, clock and camera are preferred when installed; remaining
  positions use other available apps. Shortcuts are rebuilt after package refresh,
  deletion, disabling or re-enabling. Dock icons share the desktop launch and
  right-click management behavior. Custom pinning and icon order are persisted (see Desktop editing below).
  Running-task indicators are not implemented.
- Left/right arrow keys, paging buttons and horizontal mouse drags on blank areas to switch pages.
  Escape dismisses the application menu. The app list updates automatically in the
  background (every three seconds, deferred during drag/menu interaction).
  Disabled applications can be restored in Settings → 已停用应用.

Rebuild the framework (including JNI) and start the system with `bash build.sh`.
The Dock uses installed application entries; it never creates placeholder launch
buttons for applications that are absent. Cards show local calendar information,
not weather or synced appointments.

## Desktop editing

Drag icons directly on the desktop; there is no edit button or separate editing mode.
A click launches the app; moving at least 8 pixels starts a drag instead.

- Drag an application onto a grid position to insert it there; neighboring icons
  shift to make room. Pages remain compact, with nine applications per page.
- Hold a dragged icon in the left/right 28-pixel edge of the application area for
  600 ms to turn to an existing adjacent page. Drop in that page to move the app.
  Arrow keys also switch pages while dragging.
- Drag an app into an empty Dock position to pin a shortcut. Drag Dock shortcuts
  to reorder them. The Dock capacity follows screen width (88 pixels per icon, with outer/inner margins);
  a Dock that fills the available width rejects new shortcuts with a message.
  Resizing to a narrower screen preserves existing shortcuts and compresses their spacing.
  The Dock fits its actual icons without reserved slots and is centered on screen.
  Drop on an existing icon to insert there, or on the right padding to append.
  Page numbers share the same screen centerline.
- Drag a Dock shortcut back into the application grid to unpin it and position
  the app there. All applications remain available in the grid whether pinned
  or not. An empty Dock remains a visible drop zone.
- Dragging never launches an app. Escape cancels the current drag.
  Losing focus, resizing, refreshing, or dropping outside
  the grid/Dock cancels a drag. Right-click management remains available.

The layout is stored in `~/.framework/launcher-layout.properties`; override it
with the JVM property `-Dframework.launcher.layout=/path/to/layout.properties`.
Positions are based on activity component IDs, not labels or screen pixels, so
resizing does not change their order. Refresh/restart preserves custom order and
Dock entries. Removed or disabled apps are removed from both lists; newly
installed or re-enabled apps append to the grid. Dock defaults are chosen only
for a new profile: deliberately empty or partially filled Docks are not refilled.
The visible page is retained during dragging/refresh and clamped if pages disappear;
a fresh Launcher starts on page one.

Layout reads and writes run off the UI thread. Saves use immutable snapshots on
one dedicated writer, flush a temporary file and replace the previous file
atomically where supported. Pending saves drain on normal Activity destruction.
Only a valid released drag changes the model. A failed save shows a Toast and
keeps the current session usable; a forced process kill can lose a pending save.
A malformed/unsupported layout falls back to defaults with a warning; automatic
refreshes leave that file untouched until the user commits a new edit.

The gesture/store regressions run with `tests/run-tests.sh` below. Native edit
input, cross-page drops and persistence run with `tests/run-desktop-tests.sh`.
Editing screenshots: `out/launcher-tests/desktop-edit-drag.png`,
`desktop-edit-page-two.png`, `desktop-edit-empty-dock.png`,
`native-desktop-edit-drag.png` and `native-desktop-edit-saved.png`.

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
Use **Settings → 已停用应用 → 重新启用** to restore an application.
The desktop reloads registered entries automatically in the background. Ordinary builds under `out/system/app`
are system applications and therefore offer disable, not delete.

See [package management](../../../doc/PACKAGE_REMOVAL.md) for persistence,
recovery, installation paths and limitations. Management and native input tests:

```bash
bash tests/run-package-removal-tests.sh --native
```

Run gesture, responsive-layout, Dock and management regression checks with:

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

Responsive previews generated by the regression checks:
`out/launcher-tests/desktop-1280x800.png`, `desktop-1920x1080.png`,
`desktop-640x800.png` and `desktop-800x480.png` (all under `out/launcher-tests/`).
Native management/input regression: `bash tests/run-package-removal-tests.sh --native`.

## Wallpaper

Choose **设置 → 壁纸** to preview/apply a builtin or import a local PNG/JPEG.
`DesktopWallpaper` watches the shared `~/.framework/wallpaper.properties` profile
once per second on its own worker, including managed image deletion/replacement.
Decoding and center-crop scaling happen off the UI thread; screen resize triggers
a new frame. Failed loads use the default mountain background and show a Toast
without changing the stored choice. Background images are cached separately from
the widget/Dock chrome, so changing a wallpaper preserves pages, icon order and
Dock entries. Label and pagination backplates keep text readable over photos.

The shared profile/renderer lives in `base/com/android/wallpaper`; rebuild framework
classes as well as Settings and Launcher when installing this change. Use
`bash packages/apps/settings/tests/run-tests.sh` for the wallpaper storage and
native Settings-to-Launcher tests. See the Settings README for limits and profile
path overrides.

## 动态壁纸

在 **设置 → 壁纸** 的第二行选择 **水波纹 / 星空 / 萤火虫 / 粒子**，预览后点击应用。
支持带波峰明暗、交叠干涉、水底折射与焦散光纹的水面波纹、星点闪烁与流星、夜间山野萤火虫、上浮粒子与连线。
选择保存在原有壁纸配置中，重启后恢复；原有三款静态背景及图片壁纸继续可用。

动态场景在独立 worker 上绘制，最高 20 帧/秒、约 102 万内部像素，按桌面大小缩放。
复用背景与两张帧缓冲，工作线程不会改写当前正在显示的图像；配置仍每秒检查一次。
Launcher 最小化/暂停时停止动画调度，恢复后继续；销毁时清理任务与工作线程。
当前没有检测其他窗口完全遮挡桌面的情况；帧率上限不代表所有设备都能达到该帧率。

水波纹使用有界的低分辨率波面采样网格，再平滑放大到壁纸尺寸，避免逐帧在整张桌面上计算波面。
这是程序化浅水视觉效果，尚未模拟障碍物反射及完整流体动力学。
