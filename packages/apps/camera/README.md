# Camera

采集链路：Camera 应用 → `com.android.hardware.camera.CameraManager` → 本机 Socket →
SystemServer 中的 `CameraService` → `CameraHal` → `V4l2CameraHal` JNI → Linux V4L2 驱动。
相机不再调用 FFmpeg。Demo 使用独立 HAL，也走同一服务通信链路。

## 构建与运行

从仓库根目录执行 `bash build.sh --build-only` 构建框架、应用和
`base/com/android/libcamera.so`，然后 `bash build.sh` 启动系统，在桌面打开 Camera。
原生构建需要 Linux V4L2 头文件、GCC 和 JDK JNI 头文件；与框架其他 JNI 库一样，
运行时库目录为 `base/com/android`。仅执行 `packages/apps/build.sh camera` 不会构建原生库或启动服务。

真实摄像头默认 `/dev/video0`，需有当前系统进程可读写的设备权限。
可在 SystemServer 的 JVM 启动参数中通过 `-Dframework.camera.device=/dev/videoN` 修改。
`framework.camera.port` 默认 10003，修改时须给服务端和客户端设置相同值。
设备路径由服务端配置，应用不向服务提交任意文件路径。

当前支持单平面 V4L2 streaming/MMAP、640×480 YUYV。
HAL 使用驱动返回的行跨度转换为 RGB，采集等待最多 3 秒。
不支持的格式或尺寸会明确报错，不会自动切换 Demo。只提供 MJPEG 的设备暂不支持。
每次预览请求读取一帧，应用刷新约 10 fps。

Capture 将当前预览帧保存为 JPEG，默认目录 `~/Pictures/FrameworkCamera`，
可用应用 JVM 参数 `framework.camera.output` 修改。暂未实现独立高分辨率静态采集、
录像、自动对焦/曝光控制或完整 Camera2 请求/结果协议。

## 服务与生命周期

服务同一时间允许一个真实设备会话，Demo 不占用真实设备。
连接关闭或空闲 15 秒后释放会话；应用退出会关闭 Socket。
HAL 负责停止流、解除内存映射和关闭设备。设备断开、格式不支持等错误传回应用。

这是借鉴 Android 分层的精简实现，不是 Android Camera2 兼容实现。
IPC 使用本机 TCP，尚未实现应用身份认证、CAMERA 权限检查和安全隔离；
当前用于本机可信应用环境。

## 验证

`bash tests/run-camera-tests.sh` 验证原生 YUYV 转换、跨进程预览、设备占用与释放、
应用接收画面、JPEG 保存，以及设备不存在/非视频设备的原生错误返回。
Socket 测试需要允许监听 loopback。
真实摄像头需在有设备的 Linux 主机上打开 Camera，检查预览、拍照、Retry、
退出后重新打开以及拔出摄像头的行为。
