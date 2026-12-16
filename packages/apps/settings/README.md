# Settings

Preferences, packaged applications, disabled-application recovery and host information.

Open **已停用应用**, select an application and click **重新启用**. The list is read
from SystemServer, and enable requests run off the UI thread. Failed requests keep
the entry available for retry. Refresh reloads the disabled list; previous/next
buttons navigate longer lists. The desktop automatically picks up restored entries
on its next background check (normally within three seconds).

Build: `bash packages/apps/build.sh settings`

Graphical regression: `bash packages/apps/settings/tests/run-tests.sh`
This uses Xvfb, native X11 clicks and a controlled AMS protocol server to verify
selection, rejection/retry, successful enable, empty state and Launcher automatic
updates. Screenshots are written to `out/settings-tests/`.

## Wallpaper

Open **壁纸**, choose 山野 / 暮色 / 海蓝 or **选择本地图片**, preview, then click
**应用壁纸**. Selecting a preset/file only changes the preview. The in-window
picker supports directories, pagination and typed file paths (Enter opens the
path; Escape cancels the picker). PNG and JPEG are supported, up to 64 MB.

Applied images are decoded with subsampling to at most 4096 pixels per dimension
and 8 megapixels, then saved as an independent PNG under `~/.framework/wallpapers/`.
Moving/deleting the original does not affect the desktop. Wallpaper preferences
live in `~/.framework/wallpaper.properties`; `-Dframework.wallpaper.file=...`
overrides this profile path for both applications. The managed image directory
is alongside the profile. Prior imported images are retained in this first version.

The desktop checks for changes once per second on a dedicated worker, scales
with center crop, and restores the selection after restart. Missing/corrupt images
fall back to the original mountain scenery with a Toast; the bad profile is not
automatically overwritten. Select a builtin and apply to reset it explicitly.
The preview uses a 16:10 frame; actual desktop cropping follows the screen ratio.

The test script also covers image persistence, bounded large-image decoding,
atomic save failures, native wallpaper selection/import, automatic desktop
updates, source deletion, restart and corrupt-image fallback. Wallpaper screenshots
are saved as `out/settings-tests/wallpaper-*.png`.

Four procedural live wallpapers are available in the second preset row: 水波纹,
星空, 萤火虫 and 粒子. Their previews animate while the wallpaper tab is visible;
selection still requires Apply. Preview animation stops when switching tabs,
opening the file picker, minimizing or destroying Settings. These are built-in
scenes, not imported video wallpapers; existing PNG/JPEG import is unchanged.
