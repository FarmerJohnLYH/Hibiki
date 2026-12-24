# 日语、英语对白译为简体中文

[完整成绩和逐句输出](RESULTS.md) · [语料](cases.tsv) · [主程序](../../src/app/hibiki/NativeMt.java) · [应用 1.1.0](https://github.com/FarmerJohnLYH/Hibiki/releases/tag/v1.1.0)

## 如何解读

评测对象是单句翻译。固定输入有助于判断不同权重是否值得导入，不能回答视频解码、语音识别、断句或字幕同步的效果。原文是编写的 32 对日英对白，涵盖否定、人称、时态、时间数字、反问及长句。每对共用两种中文参考译法。样本较少，题材偏现代口语。没有专业译者验收。分数不能当成真实影视作品的准确率。

1. **自动分** 用 SacreBLEU 2.5.1 的 CHRF 默认参数计算多参考语料级 chrF，字符 1 至 6 元组，β 为 2，忽略空格，保留标点和大小写。应用标为 [日] 或 [英] 的回退整句按空译计分。无标记的未译、主客颠倒、标点和合理改写都可能影响结果。单看字面相似度会漏掉事实错误。
2. **语义分** 选取内置方案、两种漫画微调、Hy-MT2 三种量化，再补充 Sakura、Orion、HY-MT1.5、Qwen2.5 7B，以及 Qwen3 8B、Qwen3 4B、Gemma 3 4B 和 Qwen2.5 3B。每句独立打乱候选顺序，分三组，每种语言由两个 AI 评审独立参照源句评分。首位评审专看一种语言，另一位同时评两种语言。各组评审沿用相同标准。评审可能具有相似偏差，不能视为 64 个不同句子。A 忠实自然可直接使用，B 大意正确但需编辑，C 关键语义错误、严重遗漏或未译。语义分等于 100 × (A 票数 + 0.5 × B 票数) / 64。低于一分的差距尤其不宜过度解读。
3. **选型** 优先比较日语语义与关键错误，再看英语、能否打包、使用条件及速度。日语第 12 句中有模型把咖啡和红茶说反，第 21 句中有模型把四十分钟改为二十分钟。现有内置模型在第 24、26 句仍有施助者和承诺来电者的方向问题，英语第 30、32 句的截止时间和反事实结局也需校对。保留内置 Hy-MT3，英语可按需要导入其他模型。两个语言共用一个翻译模型，应用不自动按语言更换外部权重。
4. **耗时** 使用 GitHub 托管的 Ubuntu 24.04 x86-64 运行器，单会话 CPU 三线程，日语和英语各预热一句，按题号交替先后顺序。每句计时包含应用翻译入口中的重试和拆句，不含识别、下载、加载、预热和 SRT 写入。每项完成一次计时。P95 取 32 个样本中第 31 个从小到大的值。不同任务的 CPU 型号、负载和数值舍入有差异，不能外推手机耗时。对比接近的速度时优先参考同机复测。
5. **适配范围** GGUF 走应用原有模板、模型头检查和生成逻辑。hy3app 走内置路径，其余走导入的翻译入口，未逐一经过 Android 文件选择器或试译门槛。hy3 与 hy3app 共用一份权重，单独列出用于检查应用逻辑。部分模型训练时的专用提示、语言方向与当前通用模板不同，成绩只反映在此处的表现。NLLB、M2M-100、OPUS-MT 是 Transformers 研究对照，使用官方词表、目标语言设置和单束贪心生成，不能导入本应用。模型有各自的许可和适用范围，仓库未再分发这些备选权重。DXTO 版本的内部标识为 sakura-small，和 SakuraLLM 不是同一模型。

## 核对 1.1.0 安装包

[同机记录](comparison.json) 对应 GitHub Release 的 Hibiki-1.1.0.apk。签名证书 SHA-256 为 `4a289d0cfde777238ed0e7840272bb050ff4c1b7b9b854274f69aed10e5c4ee9`。对每个方案，64 句复测与主组的实际译文逐句一致。两份导入权重均通过日语和英语的原生试译关键词检查。在下表中，加载包括模型打开与会话初始化，未强制清空系统页缓存。

| 同机测试 | 加载（秒） | 日语 32 句总计（秒） | 英语 32 句总计（秒） |
|---|---:|---:|---:|
| 直接读取 APK 内的 Hy-MT3 | 0.388 | 36.21 | 32.92 |
| 导入 Hy-MT2 Q4_K_M | 0.399 | 30.37 | 29.11 |
| 导入 DXTO Q4_0 | 0.415 | 44.95 | 41.59 |

## 只核对统计

从仓库根目录执行。Python 3.12。只需安装评分库，不下载权重。

```sh
python3 -m venv .venv
. .venv/bin/activate
python3 -m pip install sacrebleu==2.5.1
python3 -B tests/translation/check.py
```

核验项包括输入散列、题号与语言、时间、自动分、盲评的左右顺序和逐句译文、同句相同译文评级一致性及评分汇总。脚本重算给定评级，不会重新作主观判断。原始记录在 [results](results/) 和 [blind](blind/) 中。评审原始输入在[首组](https://github.com/FarmerJohnLYH/Hibiki/tree/89090016042ea96a0e2b02d59660efac191ace89/tests/translation/blind)、[补充组](https://github.com/FarmerJohnLYH/Hibiki/tree/ea23025f58f532da41dca4fd583bd457fbe25407/tests/translation/blind)和[大模型组](https://github.com/FarmerJohnLYH/Hibiki/tree/c3e67962d75616766c09b6ee42a38b7793eb3cf5/tests/translation/blind)。

## 重新运行应用引擎

需要 Linux x86-64、JDK 21、CMake、Ninja、G++、curl、Python 3.12 和上面的评分库。可在 GitHub Actions 里手动运行 Subtitle translation benchmark，输入 [models.txt](models.txt) 第一列的一个代号，或者在本地执行以下步骤。下载模型与编译依赖需要网络，实际翻译只读本地权重。

```sh
export JAVA_HOME="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
export LLAMA_SRC="$PWD/out/llama.cpp"
mkdir -p "$LLAMA_SRC"
curl -fLsS https://codeload.github.com/ggml-org/llama.cpp/tar.gz/refs/tags/v1.2.0 -o out/llama.tgz
echo "37b7738ab4410424bc0534720c39b9cfd0157f2ee99f971b2428f512c386f895  out/llama.tgz" | sha256sum -c -
tar xf out/llama.tgz --strip-components=1 -C "$LLAMA_SRC"
HIBIKI_PORTABLE_CPU=1 JOBS=4 bash native/linux.sh
python3 tests/translation/run.py hy3app
python3 tests/translation/run.py hy2
```

权重从对应结果文件中固定的 Hugging Face revision 下载，验证 SHA-256。单个测试输出在 out/translation/代号/ 下。依次运行所有 GGUF 成功项会下载数十 GB 权重，建议按需选择。Linux 引擎使用同一份应用 JNI 和 llama.cpp 源码。早期的本机编译选项在跨机器使用时出现 SIGABRT。正式表格采用重新编译的可移植版本，运行器仍须支持 AVX2、FMA、F16C 等指令。编译选项不改变 Android 目标。

## 同机复测已发布 APK

```sh
python3 tests/translation/compare_apk.py
```

程序下载签名 APK，验证整包和 GGUF 的 SHA-256、长度、对齐与偏移。用应用内置构造函数从 APK 的对应偏移直接加载权重，同机依次运行内置版、Hy-MT2 Q4_K_M 和 DXTO Q4_0。计时结束后分别对日语和英语调用应用导入时的两条试译检查。该方式使用 Linux JNI 和相同应用源码，不执行 APK 中的 Android 字节码，不代表手机实测。复测时不要拿复测译文替换盲评输入。

## 复测独立对照

```sh
python3 -m pip install --index-url https://download.pytorch.org/whl/cpu torch==2.8.0
python3 -m pip install transformers==4.55.4 sentencepiece==0.2.1 sacremoses==0.1.1 protobuf
python3 tests/translation/seq2seq.py nllb06
```

代号见 [seq2seq.txt](seq2seq.txt)。不同架构的预处理和生成接口有差异，此组计时包括分词和解码。OPUS-MT 仅测试英语。

[JNI 构建](https://github.com/FarmerJohnLYH/Hibiki/actions/runs/51543637222) · [GGUF 主组](https://github.com/FarmerJohnLYH/Hibiki/actions/runs/51543988499) · [额外模型与 APK 复测](https://github.com/FarmerJohnLYH/Hibiki/actions/runs/51545085424) · [独立对照](https://github.com/FarmerJohnLYH/Hibiki/actions/runs/51544355046)

主组的 Qwen3 8B 原始下载地址返回 404，最终使用额外模型组中可取得的文件。未通过预检的模型不参与排名。GitHub Actions 日志有保留期限，复核结果以本目录保存的文件为准。
