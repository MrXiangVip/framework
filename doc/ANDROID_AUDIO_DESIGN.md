# Android 风格音频管理设计

本文记录项目音频系统的设计思路，以及它与 Android 音频架构的对应关系。

## 1. Android 音频链路

Android 的典型播放链路是：

```text
应用
  ↓ AudioTrack / MediaPlayer / ExoPlayer
AudioManager / AudioService
  ↓
AudioPolicyService
  ↓
AudioFlinger
  ├─ 播放线程
  ├─ Mixer / FastMixer
  └─ 音量、重采样和音效处理
  ↓
Audio HAL
  ↓
ALSA、厂商驱动、DSP、扬声器或耳机
```

`AudioPolicyService` 负责策略决策，包括音频焦点、设备路由、输出流选择和音量策略；
`AudioFlinger` 负责音频数据的消费、混音、格式转换和提交；Audio HAL 把统一接口接到具体硬件。

Android 允许多个音频流同时进入 AudioFlinger，但通过 Audio Focus 协调用户真正关注的内容。
长期播放、临时播放和允许 duck 的临时播放会产生不同的焦点变化通知。

## 2. 项目中的简化链路

当前项目采用进程内服务和桌面音频后端：

```text
应用
  ↓
AudioManager
  ↓
AudioService
  ├─ 音量组
  ├─ 音频焦点
  └─ AudioTrack 注册
        ↓
AudioService 混音线程
  ↓
AudioMixer
  ↓
AudioOutput
  ↓
Java Sound SourceDataLine
```

主要类位于 `base/com/android/media/`：

- `AudioManager`：应用侧控制入口；
- `AudioService`：管理音量、焦点和播放流，并拥有混音线程；
- `AudioFocusRequest`：描述长期、临时和可 duck 的焦点请求；
- `AudioTrack`：接收 16-bit PCM 数据并放入播放缓冲区；
- `AudioMixer`：把多个播放流混合为一个 16-bit PCM 输出；
- `AudioOutput`：输出设备抽象；
- `JavaSoundAudioOutput`：当前桌面环境的 `SourceDataLine` 实现。

第一版使用进程内单例 `AudioService`，这样先验证播放、混音和焦点语义。接口设计保留了以后改成 Binder 系统服务的空间。

## 3. 与 Android 的对照关系

| Android 组件 | 当前项目组件 | 对照说明 |
| --- | --- | --- |
| `AudioManager` | `com.android.media.AudioManager` | 应用侧控制入口，负责音量和焦点请求 |
| `AudioService` | `com.android.media.AudioService` | 当前为进程内单例；Android 中是系统服务并通过 Binder 提供能力 |
| `AudioFocusRequest` | `com.android.media.AudioFocusRequest` | 保留长期、临时和允许 duck 的焦点语义 |
| `AudioTrack` | `com.android.media.AudioTrack` | 都表示应用提交 PCM 的播放流；当前版本使用内存缓冲区 |
| `AudioPolicyService` | `AudioService` 中的焦点/音量逻辑 | 当前尚未拆出独立策略服务，设备路由也较简单 |
| `AudioFlinger` | `AudioService` 混音线程 + `AudioMixer` | 当前把播放流管理和混音合并在一个简化服务中 |
| `MixerThread` / `FastMixer` | `AudioService` 的 `framework-audio-mixer` 线程 | 当前只有一个普通混音线程，没有低延迟 FastMixer 路径 |
| `audio_stream_out` / Audio HAL | `AudioOutput` | `AudioOutput` 是本项目的硬件输出抽象，当前实现是 Java Sound |
| ALSA、DSP、厂商驱动 | Java Sound `SourceDataLine` | 当前运行在桌面环境，尚未接入 native 音频设备层 |
| `AudioRecord` | 尚未实现 | 后续增加录音输入链路 |
| 蓝牙、USB、听筒路由 | 尚未实现 | 后续由独立 AudioPolicy 负责 |

这个对照关系表示职责对应关系，不表示当前实现已经具备 Android 的全部功能。Android 的 `AudioFlinger`、`AudioPolicyService` 和 HAL 是跨进程、面向真实设备的系统组件；当前项目先用进程内 Java 类验证相同的基本数据流和控制语义。

## 4. 线程模型

应用线程只负责向 `AudioTrack` 写 PCM，不直接操作声卡。`AudioService` 拥有一个 daemon 混音线程，周期性读取已注册的播放流，将数据交给 `AudioMixer`，再写入 `AudioOutput`。

```text
应用线程 → AudioTrack 缓冲区
                    ↓
             混音线程 → AudioOutput
```

这样可以避免 UI 线程因为声卡写入阻塞，也保证设备访问集中在一个线程中。没有可用音频设备时，输出后端失败会被隔离，应用仍可继续运行并等待后端重试。

## 5. 第一阶段范围

当前版本支持：

- 媒体、铃声、通知和闹钟音量组；
- `GAIN`、`GAIN_TRANSIENT` 和 `GAIN_TRANSIENT_MAY_DUCK` 音频焦点；
- 多个 16-bit PCM 流的混音；
- 单声道和双声道播放流；
- Java Sound 输出设备；
- 播放流的启动、停止和关闭。

当前版本暂不包括：

- Binder 跨进程音频服务；
- `AudioRecord` 录音链路；
- 蓝牙、USB 和通话路由；
- 音效、均衡器、空间音频和 offload；
- ALSA 或项目专用 native Audio HAL；
- underrun 计数、精确延迟测量和设备热插拔策略。

## 6. 后续路线

1. 为 `AudioOutput` 增加 underrun、设备状态和延迟统计。
2. 增加独立的 `AudioPolicy`，把焦点、设备路由和输出选择从 `AudioService` 中分离出来。
3. 接入 native 音频后端，替换或补充 Java Sound。
4. 增加 `AudioRecord` 和录音权限管理。
5. 在需要跨进程访问时，将 `AudioService` 暴露为 Binder 服务。
6. 增加 PCM 混音、焦点切换、设备不可用和播放线程退出的回归测试。

