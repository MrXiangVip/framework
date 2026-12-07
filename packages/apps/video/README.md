# Video

桌面 JVM 框架的本地视频播放器，依赖 PATH 中的 FFmpeg 和 FFprobe。

```bash
bash packages/apps/build.sh video
```

构建输出为 `out/system/app/video/video.apk`。修改公共窗口实现后，需要重新构建并重启整个框架，不能仅替换播放器 APK。

## 播放与画质

默认浏览 `~/Videos`，可在路径框输入文件或目录。支持播放、暂停、停止、进度条跳转、前后十秒、音量和静音。

画面按源视频与显示区域等比选择解码尺寸，不放大小视频，软件解码上限为 1920×1080；帧率采用 FFprobe 的平均帧率，最高 60fps。窗口尺寸稳定 750ms 后才重建解码会话，保留进度和暂停状态。全屏隐藏控制栏后也会重新适配画面尺寸。

目前仍使用 FFmpeg 子进程和软件画面绘制，不提供硬件解码；可变帧率内容转换为平均固定帧率，不等同于基于逐帧 PTS 的精确播放。实际高分辨率流畅度取决于宿主 CPU。

## 全屏

点击 **Full screen**、双击画面或按 **F** 切换全屏；**Esc** 优先退出全屏，再按一次返回媒体库。全屏播放时三秒无操作自动隐藏控制栏，移动鼠标或点击画面重新显示；暂停和续播选择期间不自动隐藏。第一次点击仅唤醒隐藏的控件。

通过 X11 EWMH `_NET_WM_STATE_FULLSCREEN` 请求桌面窗口管理器进入全屏，退出后恢复普通窗口。需要桌面窗口管理器支持该协议，裸 Xvfb 本身不处理全屏请求。

其他快捷键：空格播放／暂停，左右方向键前后十秒，Home 回到开头，M 静音。

## 断点续播

每五秒及停止、切换视频、离开播放器时保存进度和音量。重新打开有历史进度的视频时，在断点暂停，点击 **Play** 继续或 **Restart** 从头播放。开头五秒、末尾五秒以及播放结束的记录不用于续播。

历史默认存入 `~/.framework/video-history.properties`，最多保留 200 条视频记录；按文件真实路径、大小和修改时间区分文件，避免同一路径替换视频后沿用旧进度。保存失败不会阻止播放。

可通过 JVM 属性配置：

- `framework.video.directory`：初始目录。
- `framework.video.file`：启动时打开的文件。
- `framework.video.history`：历史文件路径。
- `framework.video.ffmpeg`、`framework.video.ffprobe`：可执行文件路径。
- `framework.video.disableAudio=true`：禁用音频，供无声环境验证使用。

关闭 Activity 时显式关闭播放器和解码会话，View 脱离窗口的检查作为补充清理。

## 验证

```bash
bash packages/apps/video/tests/run-tests.sh
bash packages/apps/video/tests/run-tests.sh --native
```

测试生成 720p/30fps 视频，验证实际解码尺寸、源帧率读取、暂停跳转和缩放、持久化续播、播放结束清除断点，以及窗口属性、关闭生命周期和尺寸回归。

`--native` 使用 Xvfb、真实 X11 鼠标事件和最小 EWMH 测试接收端验证全屏请求、尺寸恢复、控制栏显隐与清理，并输出截图到 `out/video-tests/`。测试接收端不是完整桌面窗口管理器；宿主桌面的装饰、动画、多显示器和真实音频设备需要人工验收。
