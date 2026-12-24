# Android 媒体模块检查

PCMProbe 用于调用应用 AudioDecoder。SoftProbe 调用其独立的软件回退分支，直接依赖 Android MediaExtractor 获取 AAC 配置与数据帧。不经文件选择界面，不装载 ASR 或翻译模型。两者仅用于实验室测试，均不会编入应用。测试目录应可写，工具会写入与输入同路径、另加 .pcm 后缀的文件。

Android 11 x86_64 无 KVM 的软件模拟器上，SoftProbe 运行在 Android 系统中。样例为 FLEURS 编号 1731 的日语音频，48 kHz 单声道 AAC-LC 加 H.264 视频。输出为 16 kHz 单声道 16 位小端。与桌面 FFmpeg 输出对齐，111616 个样点，互相关峰位于 0，相关系数约 0.99961。此项验证解码器本身，自动回退、取消和重试通过另行注入故障的 Robolectric 测试验证。模拟器上的系统解码器未稳定完成相同视频。

使用 Android SDK Platform 35、JDK 21 和 D8 编译并推送测试代码至自有 Android 模拟器，可在已授权的调试环境执行下列脚本。脚本会创建独立的临时测试目录，测试文件会保留以供核对。请在项目根目录执行，设置 ANDROID_SDK_ROOT，连接一台空闲的测试模拟器。给脚本传入一段本地 AAC-LC MP4。预期输出格式以 soft.log 为例。

```bash
bash tests/device/run.sh /absolute/path/to/sample.mp4
```
