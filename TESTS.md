# 离线视频字幕 1.1.0 测试记录

2026 年 12 月 24 日 · GitHub 预发布版 · app.hibiki · versionCode 7

**适合先生成字幕再校对。** 日语自然会话识别尚未达到 95%。日语和英语译文均有关键错误，可直接使用的比例仍低于项目采用的 70% 参考线。以下为开发回归，片段来自不同语料，不宜用来比较两种语言的难度。尚无真实手机、长片或 MX Player 端到端验收结果。

## 中文字幕能否直接看

以一段录音的完整字幕为单位。A 表示可以直接使用，B 表示主旨还在但需要编辑，C 表示关键误译或严重漏译。评审对照原文判断否定、人物关系、动作方向和事实信息等是否正确。没有按重复应答的字数给中文译文加分。

| 测试组 | 对照 A / B / C | 1.1.0 A / B / C | 可直接用 | 关键错误 |
|---|---:|---:|---:|---:|
| 日语 115 段，对照 1.1 | 69 / 37 / 9 | 73 / 35 / 7 | 60.0% → 63.5% | 9 → 7 |
| 其中日语自然会话 69 段 | 35 / 28 / 6 | 38 / 26 / 5 | 50.7% → 55.1% | 6 → 5 |
| 英语有声书 20 段，对照本版初始分句 | 6 / 4 / 10 | 10 / 2 / 8 | 30% → 50% | 10 → 8 |

- [日译中回归](tests/results/1.1.0/ja-zh/) 固定 1.1 的识别、合句和时间轴。155 个翻译输入中重跑 11 个，144 个复用相同译文。9 段最终字幕变化，经打乱左右顺序后由另一位 AI 评审打分，4 段改善、5 段持平。其余 106 段沿用旧评级。修正了部分禁止命令和同行关系误译。
- [英译中回归](tests/results/1.1.0/en/) 上一版没有英语专用识别器。两版均使用相同的英语语音识别和翻译模型，终版减少介词、代词、并列修饰语附近的断句。两位朗读者共 20 段，均完整执行识别到 SRT 输出。按第二轮同一位 AI 评审的配对盲评比较，14 段未变，4 段改善，2 段改后仍有关键错误。物理概念、说话人归属、疑问语气和音近词仍可能出错。
- 评测数据参与过开发，样本量有限，没有专业译者复核。上述结果不能代表电影、动漫或嘈杂环境的总体质量。

## 原声识别

### 日语

使用 Haas-ja-v1.5 INT8。日语字符准确率按 1 减去字符错误率计算，编辑距离包含插入、替换和删除。普通音量的 235 段均未触发增益，模型与解码参数和 [1.1 基线](https://github.com/FarmerJohnLYH/Hibiki/blob/v1.1/TESTS.md) 相同。复核 318 个窗口共 24,178,944 个特征值逐值一致，沿用此前普通录音的识别成绩，未重跑全量推理。

| 录音 | 字符编辑数 / 参考字数 | 字符准确率 |
|---|---:|---:|
| 普通音量 235 段 | 258 / 5,594 | 95.39% |
| 其中自然会话 141 段 | 214 / 2,512 | 91.48% |
| 其中表演台词 94 段 | 44 / 3,082 | 98.57% |
| 另取上述 32 段衰减 30.1 dB | 25 → 24 / 802 | 96.88% → 97.01% |
| 同 32 段衰减 42.1 dB | 30 → 25 / 802 | 96.26% → 96.88% |

[低音量与解码实验](tests/results/1.1.0/ja-asr/) 使用人工衰减和 16 位量化。极低音量组中 4 段改善、2 段退步。10 段环境间隙和 7 段全零信号没有生成文字。扩大搜索宽度和提高标签奖励的主要收益集中在单条重复应答，故保留原解码参数。未测实际混响、配乐遮盖和多说话人重叠条件下的增益。

### 英语

[三种识别模型的对照](tests/results/1.1.0/en/) 使用 LibriSpeech 的 test-clean、test-other 各 30 段，总计 906 词。词错误率 WER 越低越好。

| 模型 | test-clean WER | test-other WER | 总 WER |
|---|---:|---:|---:|
| Zipformer2 Transducer INT8，内置 | 1.94% | 3.39% | 2.65% |
| Zipformer small INT8 | 3.23% | 4.07% | 3.64% |
| Zipformer CTC INT8 | 2.37% | 3.85% | 3.09% |

内置模型在选型集有 24 个词错误，44 段逐词一致。另取不同说话人的 20 段英译中样本，WER 为 12 / 229，即 5.24%。四路搜索在前 60 段只少错一个词，在后 20 段没有减少错误，最终保留贪心解码。语音识别指标不衡量中文是否正确。

## 安装包及测试范围

- [签名、模型与权限](tests/results/1.1.0/build.log) 已核对 v2、v3 签名和上版证书，APK 内模型、运行库和资源对齐通过检查。未申请网络权限。
- [应用测试](tests/robolectric/) 使用 Linux、Robolectric API 26 和 35、主机 ONNX Runtime 与 JNI。系统媒体提取、权限、服务和文件提供器由测试框架模拟。真实设备上的 Android 原生库、硬解码、进程隔离、内存峰值、耗电和文件授权仍需验证。
- [运行摘要](tests/results/1.1.0/framework.log) 记录界面与服务回归、模型导入、字幕保存和两种语言的工作线程联调。联调从签名 APK 读取模型，输入短 PCM，验证字幕生成与草稿恢复。API 26 还模拟损坏的外部模型，检查能否改用内置翻译。早期英语和日语联调的宿主 JVM 曾因内存压力被终止。将 APK 从内存盘移至磁盘，再限制日语测试的堆上限并启用周期性垃圾回收后逐项重跑。宿主机用时包含测试框架的开销。
- 另测音频重采样、音轨选择、2,500 条 SRT、68 项翻译规则、磁盘不足、损坏模型、读取中断和文件恢复。详情见 tests/run.sh。

## 复核匿名统计

在项目根目录执行以下命令。需要 Python 3.11 或更新版本。检查脚本校验已发布的逐条统计和源文件散列，不重新运行模型，也无法代替人工评审。

```bash
python3 -B tests/results/1.1.0/check.py
```

## 1.2.0 本地队列测试

使用 JDK 17+，在仓库根目录执行以下命令。Robolectric 依赖由仓库中的校验清单固定，下载后离线运行。

```bash
mkdir -p out/queue
java -m jdk.compiler/com.sun.tools.javac.Main -d out/queue src/app/hibiki/{LiveQueue,Remaining}.java tests/QueueTest.java
java -cp out/queue app.hibiki.QueueTest
cd tests/robolectric
python3 fetch.py
bash run.sh app.hibiki.LiveQueueTest app.hibiki.JobServiceTest app.hibiki.CodecRetryTest app.hibiki.AacFallbackTest
```

调度测试覆盖 FIFO、运行中追加、降档不中断、取消、负载预算和阶段估时。Robolectric 模拟 Android 8 和 Android 15，验证文件选择、目录授权复用、服务读取期间追加和并行调整。未测小米平板的长时间负载、温度、峰值内存和时间预测误差。

## 1.2.1 恢复与降并行测试

执行上面的 QueueTest 即可复现 30 轮智能 3 路切换至手动 2 路、暂停多余任务及恢复 3 路的检查。以下测试使用本地 Robolectric 的 API 26 与 API 35。

```bash
cd tests/robolectric
bash run.sh app.hibiki.ResumeTest app.hibiki.LiveQueueTest app.hibiki.JobServiceTest app.hibiki.CodecRetryTest app.hibiki.AacFallbackTest
```

ResumeTest 关闭并重新打开私有数据库，检查事务回滚、队列追加、已完成任务跳过、语言与字幕恢复。模拟 PCM 音轨从 120.5 秒续读，断言只预读到断点附近、后续样本数与首帧值正确。另用已完成的识别和翻译断点验证不加载模型即可重新生成 SRT。上述测试不能替代平板实机重启及各厂商解码器验证。

## 1.2.2 暂停、继续与移除

在仓库根目录运行调度测试。Android 模拟测试沿用上节 Robolectric 依赖。

```bash
mkdir -p out/queue
java -m jdk.compiler/com.sun.tools.javac.Main -d out/queue src/app/hibiki/{LiveQueue,Remaining}.java tests/{PauseTest,QueueTest}.java
java -cp out/queue app.hibiki.PauseTest
java -cp out/queue app.hibiki.QueueTest
cd tests/robolectric
bash run.sh app.hibiki.PauseControlsTest app.hibiki.ResumeTest app.hibiki.LiveQueueTest app.hibiki.JobServiceTest app.hibiki.CodecRetryTest app.hibiki.AacFallbackTest
```

PauseTest 连续测试 50 轮单项让位、移除、整队暂停、追加、恢复和并行控制。PauseControlsTest 检查行按钮复用、暂停状态持久化、稳定任务索引、失败任务移除以及暂停期间释放服务与重新启动。
