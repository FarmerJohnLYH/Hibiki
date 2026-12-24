# 离线视频字幕 Android 界面与字幕保存测试

使用 Linux x86_64、JDK 21、Android SDK 35、Build Tools 35.0.0、Python 3、curl 与 unzip。在本目录执行以下命令。首次获取测试依赖约 670 MB，校验值见 dependencies.lock。运行测试时无需联网。

```bash
export ANDROID_SDK_ROOT=/absolute/path/to/android-sdk
export HIBIKI_ROOT=/absolute/path/to/Hibiki
python3 fetch.py
bash run.sh
```

默认套件包含 85 项测试。[本次实际运行范围](../../docs/1.1.1.md)单独记录。1.1.1 在 API 26 和 35 各增加 6 项选片确认测试，另加 1 项确认页渲染测试。确认测试覆盖文件名与时长缺失、旋转和换语言、连续点击、分享入口、取消更换、旧元数据迟到以及既有草稿保护。保留 API 26 和 35 各 7 项模型导入、替换与故障处理测试。SDK 26、35 分别覆盖启动、状态切换与选择器意图、分享与忙碌拦截、同目录、草稿生命周期、异常草稿、文件名与同名保护、写入失败、写入成功。SDK 26、35 各执行 5 项服务回归，覆盖无参数启动、前台服务权限不足、文件权限不足、重复启动与取消、视频无音轨，另在 SDK 35 测试系统超时。测试调用实际 Job 代码，用 Robolectric 模拟系统通知、权限及媒体提取器，检查任务退出、工作线程清理、唤醒锁释放。SDK 35 使用 Native Graphics 渲染首页和确认页，输出 tmp/Hibiki-api35.png 与 tmp/Confirmation-api35.png。确认页截图使用示例文件名和时长。Robolectric 的内容提供器和输出流均由测试模拟。

## 可选的宿主机模型联调

MT_NATIVE 指向 native/linux.sh 生成的桌面版运行库目录。示例使用一段有清晰日语人声的 10 秒音频。

```bash
mkdir -p tmp
ffmpeg -y -i sample.wav -t 10 -f f32le -ar 16000 -ac 1 tmp/ja.raw
export MT_NATIVE=/absolute/path/to/native/out/linux
export HIBIKI_PCM="$PWD/tmp/ja.raw"
export ORT_JAR=/absolute/path/to/onnxruntime-1.22.0.jar
bash run.sh app.hibiki.PipelineUiTest
```

这项测试检查 MainActivity 发往前台服务的 Intent，随后以测试代码连接各处理阶段。它向 Timeline 注入已解码 PCM，直接从磁盘读取应用原始模型，用 Linux JNI 调用 Asr、NativeMt，再将 SRT 交给 Draft。重建 Activity 后使用“另存为”，逐字节比对 tmp/integration.srt，并验证草稿已删除。测试只检查转写和翻译非空、流程及文件内容一致，不评估译文质量。Android 的 MediaCodec、APK 内模型映射、设备 JNI、真实文件提供器和前台服务调度需另外在设备上验证。

## 服务实际执行识别和翻译

在上一节配置好 MT_NATIVE、ORT_JAR、HIBIKI_PCM 后执行。输入限定为 16 秒以内的 16 kHz 单声道浮点 PCM，默认日语。HIBIKI_APK 应与当前源码及模型版本对应。Asr 通过 HaasFiles 从安装包取出识别模型并检查完整性。翻译模型由应用的 FilesIO.translator() 直接从 APK 映射。

```bash
export HIBIKI_APK="$HIBIKI_ROOT/out/Hibiki.apk"
bash run.sh app.hibiki.JobInferenceTest
bash run.sh app.hibiki.JobInference26Test
```

两条命令分别在独立 JVM 的 SDK 35 和 26 沙盒调用 Job.onStartCommand()，给模拟的 MediaExtractor 提供一个 audio/raw 轨道。测试等待真实工作线程完成，验证字幕内容非空、前台通知清理、服务自行停止、草稿写入和恢复。结果另存至 tmp/service.srt。本项不模拟压缩解码器和 Android 设备中的 ASR JNI 装载行为。

## 首帧前的解码器异常回归

```bash
bash run.sh app.hibiki.CodecRetryTest
```

SDK 26 与 35 各 9 项。测试模拟 MediaExtractor 与 MediaCodec 的返回值，执行实际 AudioDecoder.decode、时间轴和重采样逻辑。覆盖启动异常、首批数据出队失败、CodecException、连续两次失败、失败时已取消、重试等待中断、已解码短块、已提交完整块及下游写入异常。检查重开时旧资源已释放、取消后不重试、成功输出只提交一次、PCM 样点顺序与数值精确。测试不依赖设备厂商的媒体解码器。

## AAC-LC 软件回退

```bash
bash run.sh app.hibiki.AacFallbackTest
```

SDK 26 和 35 各 4 项。测试文件内嵌 FFmpeg 生成的 16 kHz 单声道 AAC-LC 扫频信号。MediaExtractor 模拟器去除 ADTS 头后提供 16 个真实编码帧及 csd-0。模拟的系统解码器在处理完 0、5、8、14 帧时分别触发 IllegalStateException。每组都对比有独立标识的系统前缀与 JAAD 完整解码结果对应位置的后缀，确认总长度为 16,384 样点，没有重放或丢样。覆盖已提交 4,096 样点、另有 1,024 样点留在缓冲区的情况。此校验不能判断设备 AAC 解码与 JAAD 在交接处的音色差异。


Robolectric 的 FileMap.getDataPtr 在打开资源时会为整个 GGUF 分配 Java 字节数组。脚本默认分配最多 3300 MiB Java 堆，首次用 1100 MiB 测试时在该处失败。1.1.0 的日语联调在受限的共享 Linux 主机上用下列参数控制峰值。实际 JNI 使用 mmap，宿主机堆设置不能外推到手机。

```bash
export _JAVA_OPTIONS="-Xmx2250m -XX:+UseG1GC -XX:G1PeriodicGCInterval=1400 -XX:MaxHeapFreeRatio=15 -XX:MinHeapFreeRatio=5"
```


## 自带模型的额外联调

先配置上述 Linux JNI 环境变量。使用下列命令在独立 JVM 进行模型导入、试译和再次加载。测试内容提供器、服务连接和 Android 进程间通信采用 Robolectric 模拟。PFD、应用验证代码、GGUF 文件、翻译引擎和试译实际执行。没有启动独立 Android 系统进程，不能验证真实 SELinux 配置、设备内存和杀进程行为。

```bash
export HIBIKI_EXTERNAL=/absolute/path/to/qwen2.5-0.5b-instruct-q4_k_m.gguf
bash run.sh app.hibiki.ExternalSessionTest
```

可用 ORT_JAR 来自 Maven Central 的 com.microsoft.onnxruntime:onnxruntime:1.22.0，SHA-256 为 41bb3b51b6a2e489cd39f538d5a1c74e4333845ab1ccad63e752b6f19ebeee45。英语服务测试另需设置 HIBIKI_LANGUAGE=en，并将 HIBIKI_PCM 指向英语基准的 C02 录音，断言包含与清洁家具有关的译文。日语测试设置 HIBIKI_LANGUAGE=ja。API 26 服务联调额外注入损坏模型，检查整段切回内置翻译。日语识别器直接输出标点，英语使用分句规则补标点。设置 HIBIKI_TEST_TMP 可指定已创建且有足够临时空间的目录。
