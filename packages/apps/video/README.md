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

## Torrent／磁力链接导入与边下边播

在路径框输入 Linux 下的 `.torrent` 文件路径后点击 **Open**，或在媒体库中点击种子文件。也可直接粘贴 `magnet:?…` 磁力链接后点击 **Open**：先联网获取元数据，完成后显示视频列表，点击视频开始下载并播放。多文件种子只选择一个视频，分块跨越文件边界时可能下载相邻文件的少量数据。

- 磁力链接支持 v1 `btih`（十六进制／Base32）及含 v1 的混合链接，保留 Tracker 参数；纯 v2 `btmh` 暂不支持。元数据获取最多等待 120 秒，界面显示节点数；可点击 **Cancel task** 或按 **Esc** 取消，没有可用节点会提示超时。非法链接直接提示错误。获取阶段不下载视频正文，元数据校验成功后缓存为 `.torrent`，以后通过 **Torrent task** 可直接打开文件列表。
- **Torrent task**：进入当前／最后导入的种子文件列表。查看百分比、文件大小、速度、连接数；**Pause download / Resume download** 控制下载。任务页暂停播放，但下载继续。
- 播放页的 **Play / Pause** 只控制播放，和下载暂停独立。时间轴及前后十秒会优先请求目标分块。
- **Cancel task** 或加载期间按 **Esc**：取消等待、关闭本地流服务和下载任务，保留磁盘数据。
- 默认保存到 `~/.framework/torrents/<info-hash>/content/`；可用 `framework.video.torrent.directory` 指定目录。保存种子元数据与最后导入记录；重新打开需手动选视频，复用已有数据并重新校验，不依赖未验证的稀疏文件内容。播放进度按任务文件路径保存。
- 关闭 Activity 会停止下载，不是常驻后台下载服务。目前每个播放器仅支持一个活动种子；导入／选择另一任务会替换当前任务。暂不支持批量队列或自动删除下载文件。

引擎固定为 `org.libtorrent4j:libtorrent4j:2.1.0-39` 和同版本 `libtorrent4j-linux`。`bash packages/apps/build.sh video` 会调用 `setup.sh` 下载并校验 SHA-256，再将 Java API 和原生库打入 APK。首次构建需要访问 Maven Central；离线环境可预先将相同版本的两个 JAR 放入 `packages/apps/video/libs/`。二进制依赖不进入 Git。

本次原生运行适配 **Java 8 / Linux x86_64**，仍需安装 FFmpeg。其他平台可播放普通本地视频，导入种子时提示不支持。第三方许可声明随 APK 保存在 `res/licenses/`，来源见 [THIRD_PARTY.md](THIRD_PARTY.md)。

流服务只监听 `127.0.0.1`，每次生成随机 URL，支持 GET、HEAD 和单区间 HTTP Range；只有引擎确认通过校验的分块才允许读取。请求缺块时提高对应分块优先级并等待，单次缺块最多等待 45 秒；探测超时／没有可用节点时显示错误，可取消或重试。种子本身仍通过 Tracker、DHT、PEX 等寻找节点并参与 P2P 传输，播放结束后下载／上传持续到暂停、取消或关闭播放器。

边下边播依赖种子活跃度、带宽和媒体封装；没有节点或媒体索引尚不可用时不能立即播放。暂停下载后，仅可消费已经缓存的数据。软件解码及现有音视频同步限制仍然适用。

```bash
# 真实本机做种端 + 下载端 + FFmpeg；仅回环连接，无需公网种子
bash packages/apps/video/tests/run-torrent-tests.sh
# 再通过 Xvfb / X11 鼠标验证导入、选文件、播放、暂停／恢复／取消
bash packages/apps/video/tests/run-torrent-tests.sh --native
```

测试生成多文件种子，验证文件偏移、下载未完成时出帧、跳转优先级、缺块等待而不返回零字节、暂停恢复后字节一致、取消释放端口及重新导入后的磁盘校验续传；HTTP 测试覆盖完整响应、HEAD、普通／后缀／开放范围和非法范围。另验证真实磁力元数据交换、无节点超时、获取中取消、非法／纯 v2 链接、缓存恢复及磁力播放。图形测试包括粘贴链接后获取列表、等待期间取消以及文件选择与播放。截图输出到 `out/video-tests/torrent-*.png` 和 `out/video-tests/magnet-*.png`。公网 Tracker、实际 NAT 环境及真实音频设备不在此自动测试范围内。
