# 日语长视频对照

[日本首相官邸 2023-09-07 东盟峰会记者会](https://commons.wikimedia.org/wiki/File:ASEAN関連首脳会議等についての会見―令和５年９月７日.webm)，完整 357.525 秒，VP9 与 Opus。仓库不分发视频和字幕。固定日语，首音轨，单视频 4 个翻译线程，使用相同 Haas 日语模型和 Hy-MT3 1.8B Q4_K_M。输入文件和模型均校验 SHA-256。

## 复现

Linux x86_64、JDK 21、FFmpeg、Python 3、桌面 ONNX Runtime 1.22.0、API 35 android.jar。先按主 README 准备 assets/asr、assets/mt/ja-zh.gguf，按 native/README.md 准备 llama.cpp v1.2.0 并设置 LLAMA_SRC 和 JAVA_HOME。设置 ORT_JAR、ANDROID_JAR 为绝对路径。确保磁盘空间足够容纳两个编译目录、视频和一份模型副本。以下命令从仓库根目录运行。

```bash
set -e
work=$(mktemp -d)
git archive c1000a7d6799053a34d41b09049cc8c94a9887bc native | tar -xC "$work"
bash "$work/native/linux.sh"
bash native/linux.sh
curl -fL 'https://upload.wikimedia.org/wikipedia/commons/2/2f/ASEAN%E9%96%A2%E9%80%A3%E9%A6%96%E8%84%B3%E4%BC%9A%E8%AD%B0%E7%AD%89%E3%81%AB%E3%81%A4%E3%81%84%E3%81%A6%E3%81%AE%E4%BC%9A%E8%A6%8B%E2%80%95%E4%BB%A4%E5%92%8C%EF%BC%95%E5%B9%B4%EF%BC%99%E6%9C%88%EF%BC%97%E6%97%A5.webm' -o "$work/long.webm"
echo "9762564f589f9fce2ae98bf46ef792e7c4c021e902a1dc7be2a63f9cb205b0f7  $work/long.webm" | sha256sum -c -
bash tests/long-video.sh "$work/long.webm" "$work/native/out/linux" "$work/measure"
echo "$work/measure"
```

本版仅改原生翻译库。两个版本共用相同的 Java 代码、Linux 编译配置、模型文件和测试入口。依次运行旧版完整视频、新版完整视频、新版纯翻译、旧版纯翻译，每次独立 JVM，不并跑其他基准或编译。后两次只读第一轮的 .rec。全部运行后用 cmp 比较原文与时间码、译文与时间码、SRT 字节。复现结果只反映当前机器。可自行重复运行并用不同的输出目录保存各轮数据。

## 计时与内存

- 解码含启动 FFmpeg，导出单声道 16 kHz 浮点 PCM，完整读入内存。Android 实际使用系统解码和流式处理。首次翻译模型校验与解码、识别重叠，不重复相加。
- 识别含模型校验、初始化、分段、推理、合句和关闭。沿用 Job 的 120 秒窗口，在末 4 秒寻找最低能量切点。
- MT_inference 是模型加载后逐句翻译环节，含模板、分词、前向推理、贪心解码、检查、重试和每视频 256 条 LRU 缓存。MT_total 额外包含打开与关闭会话。两项不能相加。
- SRT 含排版、去标点、时间码生成和 UTF-8 写盘。总时间还包含用于对比的中间文件读写和少量计时开销。未模拟 Android 的存储授权、断点数据库、系统通知和播放器。
- 内存按 Linux wait4 的 ru_maxrss 计，单位 KiB。包含 JVM、模型映射的驻留页与工作区。RssAnon 和 RssFile 每 50 ms 采样，峰值未必同时出现，不能直接相加。翻译独立进程用来隔离识别阶段的影响。文件映射大小不等于私有内存，匿名内存也含 JVM。
- 机器为共享的 Intel Xeon Platinum 8573C x86_64 主机。CPU 负载、频率和文件缓存会引起波动。ARM64 指令加速在这里没有执行。ARM 内核的位级验证见 [native](../native/README.md)。
