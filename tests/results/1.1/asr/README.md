# 映译 1.1 识别模块回归

使用应用的 Asr、HaasAsr、HaasBeam、HaasMel 与分句代码进行主机 JVM 实测。8 件内置模型通过 SHA-256 后加载，音频是已授权语料的单声道 16 kHz 小端 float PCM。外层按照 Job 在 120 秒缓冲尾部 4 秒内找低能量切点。偏移 3,456,789 ms 时检查所有字幕起止排序与边界，空字幕也会触发断言。使用 ONNX Runtime 1.22.0，单线程 CPU，共享 Linux 主机，上述耗时不代表手机。主测试之后仅变更了 Android 私有目录与安装错误处理，分句和识别算法未变。安装测试和 Android 35 Java 8 编译用最终代码完成。

## 匿名统计

运行 python3 check.py 依据 detail.tsv 的整数统计复算 groups.tsv。1、2、3 是三批回归，4 为之前在识别实验中留出的 55 条。D 是自然会话，V 是情绪表演。1234 包含 235 条，并非另外一组。Y 为独立短句，H 和 T 用已有语音重组为长拼接和双话轮，Z 是语料的无标注间隙，Q 是数字静音。ALL 为 4 组的 55 条音频之间留 600 ms 间隔、转为 48 kHz 单声道 64 kbps AAC-LC 并解成 16 kHz PCM 后，在没有参考切点的情况下输入识别引擎。ALL 和其他重组样本不能当作独立新样本累加。

- score 按字符计，原文与识别文本先转小写、NFKC，再仅保留 Python isalnum 字符。每段以整段拼回的转写计算最小编辑数，逐段加总除以总参考字数。Y 有 21 段为嗯类应答，贡献了 20 个错误中的 16 个。按原语义不存在直接等价换算。
- wall_ms 是主机识别调用累计毫秒，不含首次载入、音频解码或日译中。srt.tsv 对整条 ALL 音轨从生成的日文 SRT 中拼回文本，再按同样规则计分。仅衡量对话整体，未做逐词人工对齐。SRT 检查序号、时间戳、重叠、越界和空白。其余行使用分句后的日文文本。
- 1.1 仅在输入短于 1.5 秒时补静音，映回原始 PCM 时钟。音轨内部短应答和相邻句保留上下文。极低功率和弱平稳的短背景声通过简单门控。噪声和配乐复杂的影片仍可能产生幻觉或漏识别。

## 主机测试

JDK 17+，准备 Android 35 android.jar 和主机版 onnxruntime-1.22.0.jar，另行取得应用对应 8 件模型、项目源码和自己的本地文件。目录参数 SRC 指向 src/app/hibiki，WEIGHTS 指向 assets/asr。列表为 ID、每条原始 PCM 路径，UTF-8 无表头，制表符间隔。仅 ID 为 ALL 的条目会额外导出日文 SRT。Bench 的输出含转写，保存在本机。音频、参考和转写均不随附。

```sh
mkdir -p classes
javac -encoding UTF-8 -classpath "$ANDROID_JAR:$ORT_JAR" -d classes "$SRC"/{Asr,Cue,Haas*,Subtitles,Phrases}.java Bench.java Render.java ../../../StorageTest.java
java -cp "classes:$ANDROID_JAR:$ORT_JAR" app.hibiki.Bench "$WEIGHTS" input.tsv output.srt > raw.tsv 2> runtime.tsv
java -cp "classes:$ANDROID_JAR:$ORT_JAR" app.hibiki.StorageTest "$WEIGHTS"
```

StorageTest 使用独立临时目录与约 700 MB 临时空间，检查低空间、错误文件、取消、部分拷贝清理、首次安装、重复打开、同长度损坏恢复、拒绝符号链接。测试使用普通输入流模拟 APK 资源，未执行 Android 真机安装。

Render.java 是附加校验。复用 Bench 生成的转写，检查 Phrases.join 对时间轴和转写拼接的影响。srt.tsv 对应直接将 ASR 时间轴传给 Subtitles.srt，joined-srt.tsv 对应 Phrases.join 后再写入 Subtitles.srt。两份 SRT 均为日语中间结果。results.time 记录 320 条合并运行的墙钟秒数和进程峰值 KiB。在源码根目录运行 sha256sum -c tests/results/1.1/asr/final.sha256 校验识别代码。仅在有源码时检查该文件的散列。
