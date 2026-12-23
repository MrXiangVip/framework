# Android 风格相机设计

本文记录项目相机采集、预览和拍照链路，并说明它与 Android Camera 架构的对应关系。

## 1. 当前项目链路

```text
Camera 应用
  ↓ CameraManager
本机 Socket
  ↓
SystemServer / CameraService
  ↓
CameraHal
  ├─ V4l2CameraHal → JNI → Linux V4L2 (/dev/video0)
  └─ DemoCameraHal（无硬件演示）
  ↓
BufferedImage
  ↓
CameraView / Canvas 软件绘制
```

应用通过 `CameraManager.openCamera()` 建立本机 Socket 会话。`CameraService` 保证真实摄像头一次只被一个会话占用，并在收到 `nextFrame` 请求后从 HAL 取得一帧 RGB 数据返回应用。`CameraView` 使用普通 View 绘制最新帧，拍照则保存当前预览帧为 JPEG。

当前实现是拉取式预览：应用线程或采集线程主动请求下一帧，服务不会主动向应用推送帧。

## 2. 与 Android 的对照关系

| Android 组件 | 当前项目组件 | 对照说明 |
| --- | --- | --- |
| `CameraManager` | `com.android.hardware.camera.CameraManager` | 应用侧打开相机并取得 `CameraDevice` |
| `CameraDevice` | `CameraManager.CameraDevice` | 当前提供 `nextFrame()` 和关闭操作 |
| `CameraService` | `com.android.server.camera.CameraService` | 负责设备所有权、会话和 HAL 调用；当前使用本机 Socket |
| `CameraProvider` / provider service | `CameraHal` 工厂 | 当前由服务直接创建 HAL，没有独立 provider 进程 |
| Camera HAL | `V4l2CameraHal` / `DemoCameraHal` | 统一采集接口；真实实现通过 JNI 访问 V4L2 |
| `android.hardware.camera2` | `CameraManager` 简化 API | 当前没有 Camera2 的 CaptureRequest、CaptureResult 和 Session |
| `Surface` / `SurfaceTexture` | `BufferedImage` + `CameraView` | 当前把图像返回到 Java 内存再用 Canvas 绘制 |
| `BufferQueue` | 暂无 | 当前是请求一帧、复制一帧，没有生产者/消费者 buffer 队列 |
| `ImageReader` | 当前预览帧和 JPEG 保存逻辑 | 没有独立图像队列、格式协商和异步回调 |
| Camera provider 的 stream 配置 | 固定 640×480 RGB 预览 | 当前没有多分辨率、多格式和多路输出配置 |
| 3A（自动曝光、自动对焦、自动白平衡） | 暂未实现 | V4L2 只负责当前基本采集路径 |

Android 相机通常是：

```text
应用 Camera2 API
  ↓ Binder
CameraService
  ↓
CameraProvider / Camera HAL
  ↓
驱动与传感器
  ↓ BufferQueue / Surface
应用预览、ImageReader 或编码器
```

项目保留了 Android 的分层思想，但用 Socket、Java `BufferedImage` 和 V4L2 替代了 Binder、GraphicBuffer、SurfaceFlinger 以及完整 Camera HAL3 协议。

## 3. 线程和资源所有权

- `CameraService` 持有真实摄像头 HAL，防止多个客户端同时打开设备；
- 应用通过独立采集线程请求帧，UI 线程只读取最近完整帧并绘制；
- `V4l2CameraHal` 负责 mmap buffer、等待帧、转换 RGB 和归还驱动 buffer；
- 关闭 Socket 或应用退出时，服务释放 HAL 和驱动设备；
- 没有真实设备时可使用 `DemoCameraHal` 验证 UI 和采集链路。

## 4. 当前范围与后续路线

当前支持真实 V4L2 预览、演示相机、单客户端占用、当前帧拍照和失败重试。当前不支持录像、自动对焦/曝光、Camera2 请求/结果协议、异步推送、多路输出和硬件零拷贝。

后续可以按以下顺序扩展：

1. 将拉取式请求改为服务端采集线程加有界帧队列；
2. 增加帧时间戳、丢帧和采集延迟统计；
3. 支持分辨率、像素格式和帧率协商；
4. 增加 `CaptureRequest` / `CaptureResult` 风格控制；
5. 引入共享 buffer 或 native 图像路径，减少 `BufferedImage` 复制；
6. 再接入录像、3A 控制和多路输出。

