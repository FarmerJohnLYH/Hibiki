# 离线视频字幕

[下载 1.3.1 APK](https://github.com/FarmerJohnLYH/Hibiki/releases/download/v1.3.1/Hibiki-1.3.1.apk) · [模型文件与校验值](https://github.com/FarmerJohnLYH/Hibiki/releases/tag/v1.1.2)

- 失败任务会单独暂停，其他视频继续。解决原因后点「重试」，保留已经提交的识别分段和已译字幕。单文件已有成品但写入失败时保留「另存为」。
- 首页或队列可导入视频文件夹，递归扫描子目录，每批最多 100 个。按各自目录跳过同名 SRT 和输出重名项，处理后可再次扫描。
- 已有字幕点「调轴」，也可从设置选择 UTF-8 SRT。输入提前或延后的秒数，精确到毫秒，另存为 .shifted.srt。早于零点的部分截去，完全在零点前的字幕省略。原字幕保持不变，播放时手动加载副本。
- 从文件管理器或播放器分享一个或多个本地视频。正在处理视频时自动追加并去重，空闲时进入确认页。首次写入仍需授权源目录。

短按队列中带下划线的视频文件名播放，优先 MX Player Pro、MX Player，其次系统播放器。若已存在同名 SRT，一并请求加载，实际显示取决于播放器。长按文件名仍可拖动。

长按任务条任意位置拖动排序，短按按钮执行对应操作。按队列顺序优先处理前面的任务，跳过暂停项。被挤出并行名额的任务在断点让位，重启后保留顺序。
设置中的默认语言可选智能识别、日语或英语，仅影响新视频。点队列中的语言可单独纠正，切换后只重做该视频。


新生成的字幕自动去除正文标点，保留时间码。已保存的字幕不会自动改写。

选视频，点「开始翻译」。默认逐个读取音轨语言标签，缺失时参考已安装模型和文件标题。日英混合标题可能误判，可点任务语言手动调整。只自动保存到已授权的源目录。选择视频后首次授权所在文件夹或共同上级目录，之后复用，整批按文件分别定位。若系统隐藏路径，则比对已授权目录下的文档标识或文件设备号和 inode。无法确认时保留选择，等待重新授权，不会按同名猜测或转存下载目录。

仅下载对应识别模型即可生成原文 SRT。仅下载翻译模型或导入兼容 GGUF 即可翻译标准 UTF-8 SRT，另存为 .zh.srt，保留原文件和时间轴。视频直译中文需要对应识别模型和一个翻译模型。点「离线模型」可逐个下载或手动导入。

下载和生成使用前台服务，允许通知后可查看后台进度。下载显示 MB/s，视频显示识别 → 翻译 → 生成字幕和预计剩余时间。总进度按时长加权，估时按并行数分配未暂停任务。缺少时长时使用队列平均值，首次翻译前按阶段权重粗估，实际耗时随模型与对白密度变化。仅下载模型时联网。暂停、断网、强制停止或系统限制后可点继续下载，服务器不支持 Range 时从头下载。强制停止会中断正在处理的视频。

手动导入可点「离线模型」再点对应文件。ZIP 不要解压。下方使用 1.1.2 发布的相同权重。

| 文件 | 用途 |
|---|---|
| [ASR-ja.zip](https://github.com/FarmerJohnLYH/Hibiki/releases/download/v1.1.2/ASR-ja.zip) | 日语识别，约 689 MB |
| [ASR-en.zip](https://github.com/FarmerJohnLYH/Hibiki/releases/download/v1.1.2/ASR-en.zip) | 英语识别，约 70 MB |
| [Hy-MT3.gguf](https://github.com/FarmerJohnLYH/Hibiki/releases/download/v1.1.2/Hy-MT3.gguf) | 日英共用翻译，约 1.35 GB，可用自带模型替代 |

从 1.1.6 起固定签名。后续同签名版本直接覆盖安装，不要卸载或清除数据。1.1.6 启用三语紫色播放图标。1.1.1 至 1.1.5 的公开包使用不同的临时证书，不能直接升级。迁移前请导出字幕并保留自带模型原文件。卸载会丢失私有模型、设置、目录授权和来源记录。

## 1.3.1 保持输出一致的性能测试

日英识别复用每个窗口的 ONNX 张量。首次使用默认翻译模型时，后台校验模型与视频识别并行，翻译入口仍检查文件状态。视频字幕排版和去标点一次完成。模型权重、搜索参数、翻译提示和断点格式不变。

| 输入 | 1.3.0 识别 | 1.3.1 识别 | 1.3.0 总耗时 | 1.3.1 总耗时 |
| --- | ---: | ---: | ---: | ---: |
| 日语 24.66 秒，2 个翻译单元 | 8.05 s | 4.50 s | 18.51 s | 10.17 s |
| 英语 23.34 秒，3 个翻译单元 | 1.92 s | 1.46 s | 11.66 s | 9.10 s |

Linux x86_64 主机，旧新版按 ABBA 顺序各跑两次取均值。每轮新进程先日后英，日语包含首次 Hy-MT3 文件校验，英语复用校验结果。总耗时从内存中的单声道 16 kHz PCM 起算，到写出 SRT 为止，不含视频解码、系统文件授权、队列和数据库。旧版日语总耗时 16.69–20.33 秒，新版 10.15–10.19 秒。样本小，主机负载有波动，无法据此判断平板长视频速度或纯翻译推理提速。

四轮的识别文本、译文、时间码和最终 SRT 逐字节一致。另对比 64 条日英翻译和 10000 条随机字幕，结果一致。单测 1 万条字幕排版和清洗，耗时从 204.6 ms 降到 147.9 ms。每进程预热 4 次取后 7 次中位数，ABBA 两轮取均值，不含磁盘写入。

<details><summary>复现对照</summary>

在仓库根目录执行 `bash tests/exact.sh ja.raw en.raw`。BASE 指向 1.3.0 源码目录（98dc365），ORT_JAR 指向桌面 ONNX Runtime 1.22.0，ANDROID_JAR 指向 API 35，MT_NATIVE 为 Linux 版 libhibikimt.so 所在目录，GGUF 指向默认 Hy-MT3 文件。以上均为环境变量，识别模型按原结构放入 assets/asr 和 assets/english。脚本使用临时副本校验翻译模型，需预留 1.5 GB。

分别将以下两组音频按顺序转成 16 kHz 单声道 f32le 裸流后拼接，每段用 `ffmpeg -i input.wav -ar 16000 -ac 1 -f f32le -`。

- [FLEURS 日语](https://huggingface.co/datasets/google/fleurs/tree/main/data/ja_jp/audio) test.tar.gz 中的 10020345318418093976.wav 和 10086073819084529371.wav，ja.raw SHA-256 为 `11db27105af97063052a82feedb7dbd6b0e72e60d2eb347a4df361cc7ed1c760`。
- [Zipformer 英语](https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-en-2023-06-26/tree/11a70a47ec5fd969c17b8d0818681d222a147781/test_wavs) 0.wav 和 1.wav，en.raw SHA-256 为 `aa61ef512c6e0ea56aa383af36ca7af425d430bcb73e2e199933a127e99b77d3`。

</details>

## 多视频与已有字幕

在系统选择器长按文件进入多选，每次最多 100 个。处理中可点「＋ 添加视频」继续排队，沿用当前任务类型。平板宽屏右侧、手机下方显示完整队列、各文件状态和预计剩余时间。来源目录需授权，已授权目录可复用。应用进程被系统终止或设备重启后，重新打开应用会自动加载未完成的队列。
同签名覆盖安装后重新打开应用，会读取原有私有数据库，保留队列顺序、语言、暂停状态和已提交的断点。识别按音频分段保存，翻译逐条保存，尚未提交的一段可能重算。全部完成后只保留最近一批的播放列表，开始新批次时替换。卸载或清除数据后无法恢复。

点「暂停队列」或「继续队列」控制整队。每个未完成的视频也可单独暂停和继续，空出的名额会交给后续任务。整队继续时，单独暂停的视频保持暂停。暂停状态在应用重启后保留。暂停需要等待当前运算到达安全位置，继续时从已保存的断点恢复。所有任务暂停后，应用会释放模型和前台服务。

点「移除」并确认可清除该任务的断点，不会删除原视频或已保存的字幕。

右上角显示实际并行数 / 上限。默认智能，启动时和每 5 分钟评估 CPU、可用内存和温度，系统负载不可读时参考进程 CPU 用量。可随时切换为 1–4 个任务，降档时多出的任务在安全位置暂停，空出名额后继续。导入的 GGUF 使用隔离进程，翻译阶段串行。

每个视频根据已完成的音频片段与翻译字符数独立估算时间。缺少同语言、同并行度的翻译样本时，识别期只估算该阶段。翻译开始后按当前视频的实测吞吐量更新。短视频可能在给出估计前完成。

批量处理先检查输出目录，仅同一目标目录内的同名文件会跳过，跨目录重名可分别生成。单个视频可在确认页选文件夹检查，已授权且可确认同目录时会自动检查。应用在本机保存生成的 SRT 原始字节 SHA-256 与识别语言、翻译模型记录。自带 GGUF 用权重摘要前 12 位区分。匹配仅表示字幕内容相同，不能证明视频相同或文件作者。旧版、编辑后、超过 32 MiB 或无法读取的字幕可能显示来源未确认。卸载清除记录。

## 日语、英语翻译实测

下表沿用 1.1.0 的模型实测数据。1.1.2 拆分模型，默认权重未变。共 34 份不同权重、35 种配置，完成 2,208 次计分翻译。14 种配置另做两轮 AI 盲评。按日语字幕语义优先，保留默认 Hy-MT3。下表选取同一台 AMD EPYC 7763 主机上依次复测的三个方案，CPU 三线程。

| 模型 | 日译中语义 | 日 chrF | 日 秒/句 | 英译中语义 | 英 chrF | 英 秒/句 |
|---|---:|---:|---:|---:|---:|---:|
| Hy-MT3 1.8B Q4_K_M（默认） | 86.72 | 35.86 | 1.13 | 83.59 | 35.11 | 1.03 |
| DXTO Manga JaZh 1.8B Q4_0 | 85.94 | 36.41 | 1.40 | 91.41 | 37.29 | 1.30 |
| Hy-MT2 1.8B Q4_K_M | 85.16 | 37.21 | 0.95 | 88.28 | 33.40 | 0.91 |

日英各 32 句原创对白。语义分按可直接用、需编辑、关键错误分别计 1、0.5、0 分，折算为百分制。chrF 衡量与两份中文参考的字面相似度。两者均不代表整片翻译准确率。计时仅含翻译，未测手机速度。

日语语义第一与第二仅差 0.78 分。英语可选 [Hy-MT2 Q4_K_M](https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF/resolve/6c541cd9ceb0f6ae60efb2c29fb597a498203db1/Hy-MT2-1.8B-Q4_K_M.gguf)。英语盲评最高的 [DXTO 模型](https://huggingface.co/DXTO/HY-MT2-1.8B-Manga-JaZh) 仅供学习、研究与个人非商业使用，见[本次测试的 Q4_0 文件](https://huggingface.co/DXTO/HY-MT2-1.8B-Manga-JaZh/blob/2c379b2814d83822bc734dbd871a9b20387b5776/HY-MT2-1.8B-Manga-JaZh-Q4_0.gguf)。两款均通过主机端日英导入试译。导入后两种语言都使用所选模型。

[全部结果与逐句输出](tests/translation/RESULTS.md) · [复现与评分方法](tests/translation/README.md) · [签名 APK 同机复测](tests/translation/comparison.json)

<details>
<summary>展开全部 35 种配置的日语、英语成绩与耗时</summary>

这里是首轮完整测试，机器型号不同，耗时仅供量级参考。上方三项同机复测更适合比较速度。横线表示未评审或该方向未测。NLLB、M2M-100、OPUS-MT 只作独立对照，无法导入应用。点模型名可查逐句输出。

| 模型 | 日译中语义 | 日 chrF | 日 秒/句 | 英译中语义 | 英 chrF | 英 秒/句 |
|---|---:|---:|---:|---:|---:|---:|
| [Hy-MT2 1.8B Q8_0](tests/translation/results/hy2q8.json) | 79.69 | 37.49 | 1.28 | 88.28 | 37.04 | 1.14 |
| [Hy-MT2 1.8B Q6_K](tests/translation/results/hy2q6.json) | 80.47 | 37.21 | 0.80 | 82.03 | 36.97 | 0.77 |
| [DXTO Manga JaZh 1.8B Q4_0](tests/translation/results/sakura-small.json) | 85.94 | 36.41 | 0.87 | 91.41 | 37.29 | 0.81 |
| [fumetodev Manga 1.8B Q4_K_M](tests/translation/results/hymanga.json) | 85.94 | 38.30 | 1.22 | 81.25 | 34.56 | 1.13 |
| [Qwen3 8B Q4_K_M](tests/translation/results/q3-8.json) | 76.56 | 36.82 | 4.94 | 85.16 | 35.37 | 4.92 |
| [HY-MT1.5 1.8B Q6_K](tests/translation/results/hy15.json) | 85.94 | 35.60 | 1.35 | 76.56 | 36.50 | 1.31 |
| [Hy-MT3 1.8B Q4_K_M（默认）](tests/translation/results/hy3app.json) | 86.72 | 35.86 | 0.94 | 83.59 | 35.11 | 0.86 |
| [Hy-MT3 1.8B Q4_K_M（导入）](tests/translation/results/hy3.json) | — | 35.86 | 1.04 | — | 35.11 | 0.96 |
| [Hy-MT2 1.8B Q4_K_M](tests/translation/results/hy2.json) | 85.16 | 37.21 | 0.59 | 88.28 | 33.40 | 0.57 |
| [Qwen2.5 7B Q4_K_M](tests/translation/results/q25-7.json) | 76.56 | 36.14 | 4.28 | 79.69 | 31.32 | 4.26 |
| [Hy-MT3 1.8B Q8_0](tests/translation/results/hy3q8.json) | — | 33.84 | 1.67 | — | 33.44 | 1.49 |
| [Sakura 1.5B v1.0 FP16](tests/translation/results/sakura.json) | 77.34 | 39.27 | 1.77 | 49.22 | 27.92 | 3.25 |
| [Qwen3 4B Q4_K_M](tests/translation/results/q3-4base.json) | 71.88 | 35.74 | 1.88 | 81.25 | 30.34 | 1.87 |
| [Qwen2.5 3B Q4_K_M](tests/translation/results/q25-3.json) | 63.28 | 34.62 | 2.01 | 68.75 | 30.94 | 1.91 |
| [Qwen3 4B Instruct 2507 Q4_K_M](tests/translation/results/q3-4.json) | — | 30.68 | 6.10 | — | 30.61 | 3.99 |
| [Gemma 3 4B IT Q4_K_M](tests/translation/results/gemma-4.json) | 59.38 | 31.11 | 2.73 | 75.78 | 28.18 | 2.73 |
| [Qwen2.5 1.5B Q5_K_M](tests/translation/results/q25-15q5.json) | — | 27.08 | 1.21 | — | 31.43 | 1.19 |
| [Qwen3 1.7B Q8_0](tests/translation/results/q3-17q8.json) | — | 28.22 | 1.35 | — | 29.21 | 1.32 |
| [Qwen2.5 1.5B Q4_K_M](tests/translation/results/q25-15.json) | — | 27.39 | 0.77 | — | 29.18 | 0.76 |
| [Interpreter Qwen3 1.7B Q4_K_M](tests/translation/results/interpreter.json) | — | 24.30 | 1.20 | — | 32.23 | 1.20 |
| [Qwen3 1.7B Q4_K_M](tests/translation/results/q3-17.json) | — | 29.81 | 0.74 | — | 26.15 | 0.63 |
| [Llama 3.1 8B Q4_K_M](tests/translation/results/llama-8.json) | — | 27.03 | 4.09 | — | 28.76 | 3.87 |
| [Orion Qwen3 1.7B Q4_K_M](tests/translation/results/orion.json) | 67.19 | 36.79 | 1.20 | 3.13 | 11.90 | 5.52 |
| [Qwen2.5 0.5B Q4_K_M](tests/translation/results/q25-05.json) | — | 20.32 | 0.43 | — | 26.04 | 0.37 |
| [Qwen3 0.6B Q8_0](tests/translation/results/q3-06.json) | — | 22.26 | 0.52 | — | 21.96 | 0.34 |
| [Llama 3.2 3B Q4_K_M](tests/translation/results/llama-3.json) | — | 19.93 | 2.38 | — | 23.13 | 1.96 |
| [M2M-100 1.2B](tests/translation/results/m2m12.json) | — | 21.00 | 2.96 | — | 21.31 | 3.11 |
| [Gemma 3 1B IT Q4_K_M](tests/translation/results/gemma-1.json) | — | 18.79 | 0.69 | — | 21.99 | 0.53 |
| [NLLB-200 distilled 1.3B](tests/translation/results/nllb13.json) | — | 18.25 | 2.47 | — | 21.46 | 2.66 |
| [NLLB-200 distilled 600M](tests/translation/results/nllb06.json) | — | 16.64 | 1.17 | — | 19.89 | 1.24 |
| [M2M-100 418M](tests/translation/results/m2m04.json) | — | 15.87 | 1.07 | — | 16.02 | 1.12 |
| [OPUS-MT en-zh](tests/translation/results/opus-en.json) | — | — | — | — | 24.79 | 0.12 |
| [Llama 3.2 1B Q4_K_M](tests/translation/results/llama-1.json) | — | 10.00 | 3.68 | — | 13.95 | 1.73 |
| [Gemma 3 270M IT Q8_0](tests/translation/results/gemma-027.json) | — | 3.37 | 0.54 | — | 9.10 | 0.38 |
| [Haidass Translate 143M Q8_0](tests/translation/results/haidass.json) | — | 0.00 | 0.71 | — | 0.28 | 2.44 |

</details>

## 三步生成字幕

1. 点「选择视频」，也可从文件管理器分享本地视频或音频。选完先预览，暂不识别。点「更换」可以重新选片，取消更换时保留原选择。
2. 确认文件名、时长、音轨语言与输出文件，点「生成字幕」。点「音轨语言」切换日语或英语，默认日语并记住上次选择。长文件名可点开查看全文。右上角可以管理翻译模型。
3. 默认保存到各视频所在文件夹，首次按提示授权目录。例如 `movie.01.mp4` 对应 `movie.01.srt`。确认是同一目录并取得持续授权后，下次会尝试自动保存。Android 选择器只提供媒体编号时可能还要再选目录。

多音轨时优先匹配所选语言标签，其次采用默认轨。一次只识别一种语言。若媒体提供方无法返回名称或时长，页面会显示「未命名视频」或「时长未知」，无文件名时默认输出 `字幕.srt`。

目录模式遇到同名字幕会保留原文件。文件夹无法授权时可用「另存为」。播放器能否自动加载取决于字幕设置和读取权限，必要时在播放器内手动选择 SRT。未导出的结果会尝试暂存到私有目录，重启后可以恢复。保存成功或明确放弃时清除草稿。从 1.2.1 开始，识别每完成一段（约 2 分钟视频）写入一次本地断点，翻译每完成一条写入一次。恢复时从最近已提交的位置继续，可能重算末尾未完成的一段。请保留原视频、模型及源目录授权。旧版未记录的进度无法迁移。

## 兼容性与局限

- 最低 API 26，目标 API 35，仅包含 arm64-v8a 和 x86_64 两种 64 位 ABI。翻译权重约 1.35 GB，需要连续的虚拟地址空间，不支持 32 位系统。导入模型需要额外的文件副本空间。安装时还需留出系统临时空间。
- Android MediaExtractor 与 MediaCodec 只读取音轨，不转码视频。优先试本地 MP4 + AAC。厂商解码器、加密音轨、云文件提供器、封装版本和文件权限都会影响可用性。常见单、双声道 AAC-LC 有一个内置的 [JAAD](https://jaadec.sourceforge.net/) 后备解码器，依赖系统提供封装解析和 csd-0。没有内置 FFmpeg。选中云文件时，其文件提供器可能先联网下载。
- Foreground Service 在 API 35 及以上使用 mediaProcessing，29 至 34 使用 dataSync。任务持有有超时的局部唤醒锁。没有请求通知运行时权限，部分系统会隐藏后台通知。系统和厂商的省电限制仍可能中断长任务。
- 只输出 UTF-8 CRLF 的简体中文 SRT。模型处理单个重组语句，无法还原缺失的上下文，模型可能混入外文或繁体字符，无法翻译的片段会以 [日] 或 [英] 标识原文。遇到人名、同音词、双重否定和角色关系时请核对原声。没有实时悬浮窗、内置播放器或 MX Player 插件。


## 推理与模型来源

本项目应用代码以 MIT 许可发布。模型和依赖的各自许可在 assets/licenses 中。

- 音频解码使用系统 MediaExtractor 与 MediaCodec。支持部分 AAC-LC 文件的软件回退。音频做多声道混合、多相重采样，得到 16 kHz 单声道信号。
- 日语识别使用 [Haas-ja-v1.5-ONNX INT8](https://huggingface.co/third-intelligence/Haas-ja-v1.5-ONNX/tree/c456bae7792f550169e40c6141ce311f112795c7/Haas-ja-v1.5-int8)。应用内运行 ONNX Runtime 和 Java 的双候选 TDT 解码。直接采用识别器的标点。仅对不足 1.5 秒的独立输入补静音并校正时间戳。首次使用时从 APK 解出 8 个已校验的模型文件到应用私有目录，损坏后从默认资源恢复。
- 英语识别使用 [Zipformer2 英语 Transducer INT8](https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-en-2023-06-26/tree/11a70a47ec5fd969c17b8d0818681d222a147781)，共享 FFT 和 ONNX Runtime。根据单词时间戳和停顿组织语句，并尽量保留代词、介词、连词与后文的关系。
- 日语翻译前优先把同一句的尾词、否定部分与前段放在一起。独立的问句和回答分开。连续三次以上的纯「うん」或「はい」在翻译输入中简化为两次，保留否定、拒绝和重复命令。根据停顿和句型判断，未实现说话人分离。
- 翻译使用 [Hy-MT3-1.8B-Q4_K_M](https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF/tree/02969629feae5b30a9c084179517a5de188f8862)，从日语或英语直接生成简体中文。Java 生成模板，llama.cpp 运行模型。解码采用贪心策略，只复用相同的提示前缀。默认模型对部分否定、数字、人物关系等风险句重译并检查结果。对空译、循环、疑似日语残留和截断尝试第二种指令，必要时分句重试。无法完成的片段以 [日] 或 [英] 标记，避免无提示消失。限定每个视频最多缓存 256 个相同输入，不跨文件复用。
- 语音识别结束后先释放识别器。翻译模型从私有文件加载。原生库按 16 KiB 对齐。无在线回退。外部模型仅经用户主动选择后读取。

## 导入翻译模型

在首页点「离线模型」或点确认页右上角的调节图标，选择「自带翻译模型」。从本机选单文件文本指令模型，文件上限 8 GiB。需要容纳完整私有副本并预留 128 MiB，替换时旧副本暂时保留。模型变大也会增加运行内存和耗时。应用仅保留一个导入的翻译模型。移除自带模型只会移除私有副本。两种语音识别器固定，不接受任意第三方语音模型。

| 模板 | 架构 | 试验状态 |
|---|---|---|
| Hy-MT | hunyuan-dense | Hy-MT3 1.8B Q4_K_M 已在宿主机加载、试译 |
| Qwen 2 / 2.5 | qwen2 | Qwen2.5 0.5B Instruct Q4_K_M 已在宿主机试译，存在时间和主语误译 |
| Qwen 3 | qwen3 | 预填空思考块。0.6B Q8_0 可生成中文，存在丢主语、比较关系错误 |
| Gemma IT | gemma、gemma2、gemma3 | 3 270M IT Q8_0 可以加载，出现重复日文，未通过试译 |
| Llama 3 Instruct | llama | 仅模板及格式测试，未跑权重 |

架构名单只代表存在适配器。不能保证模型的词表、量化类型、指令格式、内存需求及语言能力一定匹配。GGUF v2/v3 的部分单文件解码模型可用。分片、LoRA、投影器、safetensors、多模态组合与自定义 Jinja 模板不在支持范围内。试译只覆盖导入时选定语言的基本词义和否定句，按关键词筛查，可能误拒绝同义表达，也可能放过低质量译文。优先使用默认翻译。

只从可信来源获取权重并遵守其许可。应用在私有目录预检，模型通过只读文件描述符交给非导出隔离服务。原生加载前再检查张量边界与模型元数据。未执行权重携带的模板脚本。按所选音轨语言试译成功后用原子重命名替换副本。导入失败、取消或崩溃时原模型仍可用，残留的临时文件在下次启动时清理。生成字幕中途若外部会话失效，已导入 Hy-MT3 时从首句回退重新翻译，保留用户选择。隔离和校验不能保证任意不可信文件都安全。

## 从源码构建

工具链为 Linux x86-64、JDK 21、Python 3.11 以上、Android SDK Platform 35、Build Tools 35.0.0、D8 8.13.25。可先构建原生库并从上游拉取固定权重，或使用 1.1.1 完整版 APK 恢复模型与原生库。首次从 Maven Central 获取应用依赖，也可加 --local-libs 指定已准备好的依赖目录。校验值在 inputs.sha256 中。原生代码可按 native/README.md 用 NDK r28c 重新编译，编译器或路径不同时产物可能不同。

```bash
export ANDROID_SDK_ROOT=/absolute/path/to/sdk
export R8_JAR=/absolute/path/to/r8-8.13.25.jar
curl -fL https://dl.google.com/dl/android/maven2/com/android/tools/r8/8.13.25/r8-8.13.25.jar -o "$R8_JAR"
echo "0d4f2f68c4fcbc9434eff122f41feb6fb1d98efd2faa530cec1abacab1cea03d  $R8_JAR" | sha256sum -c -
# 将下载并校验的 1.1.1 完整版放在代码目录的上一级。
# 若已自行构建原生库，可省略 APK 参数从上游下载模型。
python3 prepare.py ../Hibiki-1.1.1.apk
sha256sum -c inputs.sha256
python3 split.py
bash build.sh
```

正式签名为 app.hibiki，证书 SHA-256 为 `4a289d0cfde777238ed0e7840272bb050ff4c1b7b9b854274f69aed10e5c4ee9`。构建前请将原签名目录放在工程同级 .hibiki-signing 或设置 HIBIKI_SIGNING_DIR。缺失或不匹配时停止构建。请勿上传私钥、口令或签名备份到代码仓库。

## 回归测试

[1.1.2 构建与测试](https://github.com/FarmerJohnLYH/Hibiki/actions/runs/51619023205)检查 APK 大小、模型分离、签名和对齐。宿主机使用 `tests/PackTest.java` 对三份模型执行完整导入和损坏文件拒绝测试，Android 15 x86_64 模拟器检查安装、启动及导入入口。未在实体手机验证。旧版流程测试依赖随包模型，需要预先导入或设置测试夹具。

[1.1.1 交互与安装验证](docs/1.1.1.md) · [界面测试复现](tests/robolectric/README.md) · [1.1.0 模型实测](TESTS.md) · [最初的三套设计](docs/interaction-review.png)

1.1.1 采用方案 C，保留选片前的简洁首页。源码包不含模型大文件、测试录音和签名私钥。尚未完成实体手机验收，建议核对字幕中的人名、否定和关键事实。
