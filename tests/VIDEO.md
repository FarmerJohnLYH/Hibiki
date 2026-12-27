# 日语长视频对照

[日本首相官邸 2023-09-07 东盟峰会记者会](https://commons.wikimedia.org/wiki/File:ASEAN関連首脳会議等についての会見―令和５年９月７日.webm)，完整 357.525 秒，VP9 与 Opus。仓库不分发视频和字幕。固定日语，首音轨，单视频 4 个翻译线程，使用相同 Haas 日语模型和 Hy-MT3 1.8B Q4_K_M。输入文件和模型均校验 SHA-256。

## 复现

Linux x86_64、JDK 21、FFmpeg、Python 3、桌面 ONNX Runtime 1.22.0、API 35 android.jar。先按主 README 准备 assets/asr、assets/mt/ja-zh.gguf，按 native/README.md 准备 llama.cpp v1.2.0 并设置 LLAMA_SRC 和 JAVA_HOME。设置 ORT_JAR、ANDROID_JAR 为绝对路径。确保磁盘空间足够容纳两个编译目录、视频和一份模型副本。以下命令从仓库根目录运行。

```bash
set -e
work=$(mktemp -d)
git archive aab90cc60965180d7b1a2dd5aae101bc809a0c18 native | tar -xC "$work"
bash "$work/native/linux.sh"
bash native/linux.sh
curl -fL 'https://upload.wikimedia.org/wikipedia/commons/2/2f/ASEAN%E9%96%A2%E9%80%A3%E9%A6%96%E8%84%B3%E4%BC%9A%E8%AD%B0%E7%AD%89%E3%81%AB%E3%81%A4%E3%81%84%E3%81%A6%E3%81%AE%E4%BC%9A%E8%A6%8B%E2%80%95%E4%BB%A4%E5%92%8C%EF%BC%95%E5%B9%B4%EF%BC%99%E6%9C%88%EF%BC%97%E6%97%A5.webm' -o "$work/long.webm"
echo "9762564f589f9fce2ae98bf46ef792e7c4c021e902a1dc7be2a63f9cb205b0f7  $work/long.webm" | sha256sum -c -
bash tests/long-video.sh "$work/long.webm" "$work/native/out/linux" "$work/measure"
echo "$work/measure"
```

参考版本为 1.3.2。两个版本使用相同的 Linux 编译配置、模型文件、Java 翻译复核代码和测试入口。参考库用 -Dhibiki.serial=true 跳过新版的提前解码入口，新库执行与应用一致的 MtLookahead。依次运行旧版完整视频、新版完整视频、新版纯翻译、旧版纯翻译，每次独立 JVM，不并跑其他基准或编译。后两次只读第一轮的 .rec。全部运行后用 cmp 比较原文与时间码、译文与时间码、SRT 字节。复现结果只反映当前机器。可自行重复运行并用不同的输出目录保存各轮数据。

## 计时与内存

- 解码含启动 FFmpeg，导出单声道 16 kHz 浮点 PCM，完整读入内存。Android 实际使用系统解码和流式处理。首次翻译模型校验与解码、识别重叠，不重复相加。
- 识别含模型校验、初始化、分段、推理、合句和关闭。沿用 Job 的 120 秒窗口，在末 4 秒寻找最低能量切点。
- MT_inference 是模型加载后逐句翻译环节，含模板、分词、前向推理、贪心解码、检查、重试和每视频 256 条 LRU 缓存。MT_total 额外包含打开与关闭会话。两项不能相加。
- SRT 含排版、去标点、时间码生成和 UTF-8 写盘。总时间还包含用于对比的中间文件读写和少量计时开销。未模拟 Android 的存储授权、断点数据库、系统通知和播放器。
- 内存按 Linux wait4 的 ru_maxrss 计，单位 KiB。包含 JVM、模型映射的驻留页与工作区。RssAnon 和 RssFile 每 50 ms 采样，峰值未必同时出现，不能直接相加。翻译独立进程用来隔离识别阶段的影响。文件映射大小不等于私有内存，匿名内存也含 JVM。
- 机器为共享的 Intel Xeon Platinum 8573C x86_64 主机。CPU 负载、频率和文件缓存会引起波动。ARM64 指令加速在这里没有执行。ARM 内核的位级验证见 [native](../native/README.md)。

## 日英译文与日语每一步的词表分数

沿用上面的 work、LLAMA_SRC 和 JAVA_HOME。第一次比较 64 条日英样例和额外的重复、否定、长句分割样例。第二次给新旧两份临时 JNI 源码加记录点，使用同一个 llama.cpp 静态库。仅在测试中按 Java 实际调用次序记录每个请求和每次选词前的 120818 个 FP32 值，包括结束词与复核请求。按原顺序展开已使用的批量结果，排除尚未使用就被丢弃的预测。cmp 比较整个分数文件、译文时间码与 SRT，不用容差。测试过程有额外 I/O 和缓冲，计时不纳入性能结论。临时文件可能含有原文信息，只对公开测试材料执行。

```sh
GGUF=${GGUF:-assets/mt/ja-zh.gguf}
bash tests/batch-review.sh "$work/native/out/linux" "$GGUF"
bash native/test/logits.sh "$work/native/hibikimt.cpp" "$GGUF" "$work/measure/old.rec"
```

## ARM64 安卓设备对照

使用同一份日语识别文件，以旧、新、新、旧的次序在设备上运行四个独立进程，逐一比较译文、时间码和 SRT。只回放翻译与导出，不测解码和识别。各次都含真实选路和首次初始化，不能把差值单独归功于 GPU。新版会输出每种列宽的检查次数、实际使用 GPU 结果的次数 accepted_calls，以及校验时该步骤的 CPU 和 GPU 耗时中位数。没有统计行或所有 accepted_calls 为零时，不应算作 GPU 已加速。设置 WITH_CPU=1 可在两次新版运行的外侧各增加一次强制关闭 GPU 的新版对照，额外结果也要逐字节相同。脚本以 adb shell 运行，实际应用的调度、存储和可用内存可能不同。记录机型、系统、温度与电量，避免在后台同时运行其他高负载任务。当前项目没有真机速度数据。

需要设置 ANDROID_JAR、BUILD_TOOLS 和 R8_JAR，连接一台已授权调试且支持 app_process64 的 ARM64 测试机。脚本检查两个 APK 中的 ARM 库与固定模型摘要，临时推送模型、输入、测试 DEX 和库。无需安装、卸载或访问应用数据。测试后删除本次临时目录。旧版和新版 APK 从 GitHub 对应 Release 获取。只有第一条命令可以离线检查测试程序的构建，无需连接设备。

```sh
bash tests/android-mt.sh --compile
bash tests/android-mt.sh Hibiki-1.3.2.apk Hibiki-1.3.3.apk "$GGUF" "$work/measure/old.rec"
```
