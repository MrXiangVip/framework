# framework 仓库阅读记录

阅读日期：2026-12-02。本文描述当前工作区，包含尚未提交的风气山野萤火虫改动。

## 阅读范围

已梳理根目录构建入口、`base` 框架与原生桥接、18 个应用的源码结构、资源、主要设计文档和测试入口，重点阅读启动、包加载、UI 绘制、浏览器、聊天及游戏的核心链路。对工具、小型应用和测试按职责及关键实现阅读，没有逐行审计每一个文件，也没有重新运行全部应用测试。

按文件后缀 `.java/.c/.cpp/.h/.py/.sh` 统计，排除名为 `out/build/.git` 的目录：`base` 102 个、`packages` 185 个、`tests` 30 个。这是源码及脚本清单，不能当作原创代码或已验证功能数量。`external` 中的第三方实现、素材、`skills` 下的工作流模板以及编译产物不作逐行阅读或原创性认定。

## 整体定位

项目是 Linux 桌面上的 Android 风格应用运行框架：用 Java 实现应用生命周期、消息队列、布局、资源与控件，用 JNI 接入 X11 窗口。应用包保存 JVM class 和普通 XML/资源索引。API 命名借鉴 Android，但实际执行环境和包格式有自己的边界。

```text
build.sh → base/app_main.cpp → JVM → ZygoteInit
                                      ├─ SystemServer → AMS / PMS / WMS
                                      └─ ZygoteServer ← 启动请求
                                              ↓ 默认 spawn 新 JVM
                                         ActivityThread
                                              ↓
                               LoadedApk → Activity → DecorView
                                              ↓
                            ViewRootImpl → Canvas/BufferedImage
                                              ↓ JNI
                                    XWindow → XPutImage
```

### 启动与进程

- `base/app_main.cpp` 创建 JVM；`base/com/android/os/ZygoteInit.java` 建立启动入口。
- `DesktopProcess` 使用独立 Java 进程，转发框架配置，隔离应用 classpath，并通过父进程管道关闭处理子进程退出。默认路径为 spawn；fork 是实验路径。
- `SystemServer` 初始化系统服务；AMS 当前通过 TCP 控制请求完成 Activity 启动与 Launcher 查询，PMS 解析、注册包并解析入口。
- `ActivityThread` 接收绑定信息，通过 `LoadedApk` 的 ClassLoader 加载 Activity，再建立窗口。当前实现不是完整 Android task/back stack 系统。

### 包与资源

- `packages/apps/build.sh` 组织各应用构建；`base/tools/generate_resources.py` 确定性地生成 `R.java` 和资源索引。
- 每个应用通过自身 ClassLoader 查找资源；相同数值资源 ID 可以存在于不同应用中。
- 包解析支持普通 Manifest、组件 enabled/exported、action/category 等；不应按 Android 二进制 AXML、完整 intent-filter 或权限沙箱理解。
- 资源 ID 随资源清单变化可能重新编号，不适合直接作为跨版本持久化业务标识。

### UI 与显示

- `Handler/Looper/MessageQueue` 提供线程消息循环；`FrameClock/Choreographer` 提供软件节拍和回调合并，不是硬件 VSYNC。
- `ViewRootImpl` 负责输入转发、测量、布局、绘制及窗口生命周期，当前窗口绘制复用同尺寸 `BufferedImage`。
- `XWindow.c` 处理 X11 事件、输入法文本和像素提交，复用同尺寸 XImage；快速像素复制有格式条件，不宜笼统称为零拷贝。
- 桌面合成与物理显示由宿主系统完成。`XFlush` 不能证明画面已经扫描到屏幕。
- 布局包含 Linear/Grid/Relative/Constraint 等实现；ConstraintLayout 内含线性约束求解、尺寸边界和有界迭代，不能假设完整兼容 AndroidX。
- Fragment 有事务预校验与生命周期处理，但没有返回栈、状态恢复、嵌套 Fragment 等完整能力。Toast 在 Activity 的 DecorView 中显示，随 Activity 销毁清理。

## 18 个应用

目录均位于 `packages/apps/`。

| 目录 | 当前职责与实现特点 |
| --- | --- |
| launcher | 查询已注册应用，以分页网格启动入口 Activity |
| fragment-demo | 验证 Fragment 增删替换与布局容器 |
| calendar | 月历与日期展示 |
| clock | 时钟展示与定时更新 |
| contact | 本地联系人管理与持久化 |
| messager | 本地消息界面与存储，不代表接入电信短信 |
| filebrowser | 本地文件浏览、复制等操作，包含路径与符号链接处理 |
| gallery | 图片目录扫描、缩略图及大图采样，限制扫描与解码规模 |
| camera | 通过 CameraManager → CameraService → JNI V4L2 HAL 获取画面，另有演示模式与采集超时 |
| video | FFprobe 获取媒体信息，FFmpeg 解码图像/PCM，JavaSound 播放；会话替换处理 seek 与退出 |
| settings | 本地配置界面、验证与文件持久化，不等于系统级设置服务 |
| browser | 框架 UI 与独立 Java 17 CEF/JCEF OSR 进程通信，像素及输入通过私有管道传输 |
| ebook | TXT/Markdown/EPUB/PDF 导入与阅读；EPUB 按 OPF spine 顺序，PDF 使用 PDFBox |
| tonghuashun | 行情展示、自选与模拟账户；支持在线报价，部分图表为明确标注的模拟数据，不提交真实交易 |
| mqchat | MQTT 好友与聊天、身份和公钥绑定、加密消息、SQLite 历史与持久化 outbox，兼作游戏访问信令 |
| dark-west-journey | 2D 格斗、训练与 AI，固定步长战斗逻辑、动作阶段、精灵和音效 |
| rift-arena | 本地三路对战与 AI、固定步长模拟、独立 OpenGL 渲染、场景缓存和遮挡树冠 |
| windward | 球形世界探索、地形/生态/海洋/村庄/战斗/昼夜与访客联机，新增夜间萤火虫 |

## 复杂应用的关键链路

### 浏览器

`BrowserController/BrowserEngine/BrowserProtocol` 管理框架侧状态、命令和像素；`hostsrc/.../CefHost.java` 管理 CEF 生命周期。OSR 主画面与弹出层在宿主进程合成，帧使用最新值覆盖机制，避免为每个过期画面无限排队。CEF 是第三方浏览器引擎，自有代码主要是进程、输入、画面和生命周期适配。

### MQChat 与游戏访问

`PeerMqtt` 实现有界命令队列、重连、订阅恢复与 QoS1。`PeerProtocol` 处理身份、签名及 RSA/AES-GCM 消息封装。`PeerStore` 使用 SQLite 事务保存身份、好友、公钥、消息和 outbox；区分 broker 确认与收件人送达回执。此处没有据此作全面密码学安全结论。

`PlanetSocial` 在已建立的好友加密信令上实现游戏访问请求、同意、拒绝、租约与限时凭证。游戏数据连接另走直接连接；当前源码完整性问题见后文。

### Rift Arena

`ArenaClock` 固定 120 Hz 推进并限制追帧；`ArenaPresentation` 对显示位置插值并处理传送等不连续变化；`ArenaFramePool` 用有限缓冲区和读写占用约束在 UI 与渲染线程间交接图片。

`ArenaRenderer` 缓存静态场景的颜色和深度，在角色被树冠遮挡时局部恢复无树底图，再处理重叠树冠及深度，减少重复静态渲染并控制多层透明叠加。已有 `ArenaSceneCacheTest` 对缓存与参考画面作像素比较；本次没有重跑这套测试。

### 风气山野

球面地形采用六面 cube-sphere 与四叉树细分；碰撞查询关联到最细网格的实际三角面。球面移动、相机和物件朝向需要处理面边界、极区及局部切平面。

`MountainView` 协调 UI 与工作线程；`MountainWorld` 组织模拟状态；`MountainRenderer` 组织渲染。地形、植被、海洋、船、营地、村庄、野生动物、战斗、谜题及昼夜分模块实现。萤火虫依据局部昼夜和生态位置出现，视觉光晕与有限数量近处光源共同照亮环境。

### 电子书及媒体

电子书对导入大小、解压累计量、章节路径、XML 外部资源等设置边界；PDF 渲染限制像素数。视频把 FFmpeg 当外部工作进程；相机通过系统服务与 JNI V4L2 HAL 直接采集。两者处理退出、超时和错误，框架本身没有实现媒体解码器。

## 本次核实的问题

### 1. 缺失源码被旧 class 遮蔽

阅读时 `base/com/android/net/PlanetLink.java` 不存在，但 `out/framework/classes/com/android/net/PlanetLink.class` 存在。风气山野多个类及 MQChat 的 `PlanetSocial` 引用了该类。

本次在 `/tmp/framework-repository-review/` 使用独立输出目录验证：

- 当前 `base/com/android` Java 源码能够编译。
- 风气山野以该干净框架输出、仓库 `libs/*` 和应用 `libs/*` 为 classpath 编译，在 `PlanetLink` 引用处失败。
- 根构建脚本创建框架输出目录后增量写入，没有先清掉旧 class；因此已有输出目录可能掩盖缺失源码。

这里只记录了问题，没有补写缺失实现，也没有删除旧产物。尚未验证恢复该源码后是否还存在其他干净构建问题。

后续修复（2026-12-02）：根据残留 class 的字节码补回了 `PlanetLink.java`，保持旧版身份算法、消息格式和桥接协议。独立框架输出目录编译以及 MQChat、风气山野打包均通过；旧 class 对照的编码兼容检查、畸形数据检查和现有 `PlanetNetworkTest` 本机 MQTT/星球互访集成测试通过。此修复未修改增量构建目录清理策略，也未重跑全仓库回归。

### 2. 显示设计文档部分过时

`doc/ANDROID_FRAME_RENDERING.md` 的项目对照段仍描述“Choreographer 直接运行回调”“每帧新建 BufferedImage”，并提及 mini_binder 处理 Activity 请求。当前源码已有 FrameClock 帧调度、窗口缓冲复用，AMS 使用 TCP 控制请求。阅读时需区分前半部分 Android 原生原理、后半部分历史项目实现和当前代码。

`external/binderabc` 文档还引用当前树中不存在的桥接路径，不能仅据该文档认定主框架已使用 Binder。

## 后续技术研究的切入点

结合此前的专利讨论，更适合先拆出具体问题与解决机制：球面细分地形与碰撞一致性、静态颜色/深度缓存和树冠局部恢复、跨线程有限帧缓冲所有权，以及好友信令与游戏访客授权的组合。分别需要补足技术效果、基准对比、来源和公开时间线。

这些只是依据代码筛选出的研究方向。Android 式分层、通用固定步长、常规缓存、MQTT 或成熟加密算法本身均不能因此被认定为新发明；本次未进行专利现有技术检索或新颖性判断。

## 阅读后的优先顺序

1. 先恢复源码与构建产物的一致性，建立可重复的干净构建。
2. 更新项目显示链路等过时文档，并区分已实现接口与占位接口。
3. 按框架、普通应用、原生媒体/浏览器、3D 游戏分组运行回归，记录各自环境依赖。
4. 再从具体技术方案展开性能研究或专利检索。

本次只新增本阅读记录，没有修改运行时代码，没有提交 Git。
