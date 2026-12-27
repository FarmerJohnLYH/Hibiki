# 离线视频字幕 · 本地翻译 JNI 构建

本目录仅包含应用自己的 JNI 绑定、构建脚本、验证程序、llama.cpp 许可和开发用测试。APK 内的翻译权重及相应条款由主工程管理。open 只用于受信任的应用内模型。第三方文件必须先经 Java 预检，再由独立隔离进程调用 openExternal。Android 侧仅接受通过 Binder 提供的只读 FD，调用方传入 /proc/self/fd/N 格式的标识，JNI 直接复制描述符，不按原路径重新打开。传递前须取得稳定的只读副本。模型加载阶段不可同时移动文件游标。引擎关闭前不得改写或截断映射的文件。

外部接口仅接受单文件自回归文本 GGUF v2 或 v3，支持 qwen2、qwen3、llama、gemma、gemma2、gemma3 和 hunyuan-dense 架构。模型架构匹配不能保证提示词、词表和翻译能力适配。JNI 复核文件、元数据、架构、维度和张量边界，开启 check_tensors。为限制线程数，CMake 在构建目录生成一份 llama-model-loader.cpp，将张量检查的调度方式改为 deferred，避免每个张量启动一个工作线程。其余校验逻辑不变。调用者提供已选择的模板和完整输入，JNI 不执行模型提供的 Jinja 模板。隔离进程和预检减少故障影响，仍需从可信来源取得权重。

## 构建 Android 运行库

在 Linux x86_64 上使用 Ninja 1.13、CMake 3.31.10、Android NDK r28c 的 Clang 19，最低 API 26。NDK 官方下载 https://dl.google.com/android/repository/android-ndk-r28c-linux.zip ，官方仓库索引中的 SHA-1 为 a7b54a5de87fecd125a17d54f73c446199e72a64。llama.cpp 固定为 v1.2.0，许可见 LLAMA-MIT.txt。以下命令在本目录执行。

```sh
export ANDROID_NDK_HOME=/absolute/path/to/android-ndk-r28c
export LLAMA_SRC="$PWD/out/llama.cpp"
mkdir -p "$LLAMA_SRC"
curl -fL https://codeload.github.com/ggml-org/llama.cpp/tar.gz/refs/tags/v1.2.0 -o out/llama.src.tgz
echo "37b7738ab4410424bc0534720c39b9cfd0157f2ee99f971b2428f512c386f895  out/llama.src.tgz" | sha256sum -c -
tar -xf out/llama.src.tgz --strip-components=1 -C "$LLAMA_SRC"
JOBS=2 bash build.sh
python3 verify.py out
```

按需用 `bash build.sh arm64-v8a` 只构建单一架构。输出到 out/arm64-v8a 或 out/x86_64。也可以用 NATIVE_OUT 指定绝对路径。核对二进制的 ABI、ELF 加载段 16 KiB 对齐、6 个 JNI 符号及动态依赖列表。确认主要 Android 厂商机型的行为仍需要实机验证。此处仅生成 64 位运行库。

编译保留基础 ARMv8-A 和 Android x86_64 路径，关闭编译主机特有的扩展、llama.cpp 通用 GPU 后端、OpenMP 和后端动态加载。ARM64 有独立的 Vulkan 整数计算路径。当前版本从应用私有目录的 GGUF 文件映射权重，只对同一会话中相同的输入前缀复用 KV 缓存，取消后整个会话不可再用。打包时同一 APK 里的模型首字节偏移必须为 32 的倍数，原生库偏移必须为 16384 的倍数，例如 `zipalign -f -P 16 32`。若模型被重新压缩，openFd 无法访问，应用需给出可读提示。

## 1.3.3 多句推理与可选 Vulkan 投影

- 保持 Hy-MT3 1.8B 的 GGUF、提示词、贪心策略和单句 1024 token 上限。默认模型在至少 3 个翻译线程下可并行解码至多 4 句，每句独立使用自己的 KV。另保留一个已提交序列。不同视频和第三方模型不共享这些状态。无法创建多序列上下文时尝试单序列。
- 预填充按原顺序执行，只复制已占用的 KV 单元。生成阶段将每句下一个词放在同一次前向计算中。位置达到 256 后独立处理。可能更换提示词复核的句子放在批末。只有原文提示及长度上限完全匹配时才消费对应结果。原有逐句复核、分句、回退、缓存与断点写入继续执行。暂停或中断后可能需要重新计算尚未提交的小批次。
- 支持 SDOT 的 ARM64 在满足矩阵形状时使用 Q4_K、Q6_K 双列或四列和 Q8_0 双列内核。多列共享权重解包。先做等价的整数归约，浮点操作沿用旧版次序。CPU 内核在 QEMU 的 Cortex-A53 和 max 上共检查 49,152 个双列和 65,536 个四列输出，结果逐位一致。
- Vulkan 只处理最后的词表投影中 1 到 4 列的 Q6_K 整数点积。保留 CPU 的激活量化、浮点缩放、逐块累加、完整词表和选词。ARM64 构建使用 NDK 自带的 glslc 和 spirv-val，应用不包含运行时编译器。每种列数在当前设备单独校验与测速，详细条件、额外内存和失败处理见 [Vulkan 核对方法](vulkan/README.md)。
- 仅尝试 Android 12 及以上、至少 3 个翻译线程、系统报告总内存至少 7 GiB、可用内存至少 2 GiB、满足上述 Vulkan 条件的设备。每进程最多一个翻译会话占用 GPU。多序列会增加内存需求，GPU 缓冲及自检数据另需约 214 MiB，驱动另计。未启用 NPU，未更换量化格式。

从 native 目录运行以下两项验证。构建脚本固定上游源码哈希，不修改上游工作区。涉及 QEMU 或软件 Vulkan 的结果仅验证正确性。

```sh
export QEMU=/absolute/path/to/qemu-aarch64
bash experimental-prefill/test.sh
bash vulkan/verify.sh "$(mktemp -d)" "$GGUF"
```

[完整视频、翻译分数对照与 ARM64 真机回放](../tests/VIDEO.md)

## 1.3.2 推理优化与等价测试

- 每个多线程会话复用独立的 ggml 线程池。先释放上下文，再销毁线程池。不同任务不共享 KV、取消标志或字幕。
- 贪心解码使用 16 路并行比较，遇到同分取最早下标，保留原来的非有限值处理。权重、提示模板、上下文容量、浮点累加顺序、重试和回退逻辑保持原样。
- arm64 根据 HWCAP_ASIMDDP 选择 SDOT。Q4_K 和 Q6_K 在每个 256 元素块内做整数向量乘加，转换浮点前归约。Q8_0 按原始 NEON 的乘积分组重排，避免改变各浮点通道的累加。其他设备保留原内核。更新上游前必须复查源码哈希、范围和等价性。
- 新分配的普通 CPU KV 缓冲区只对内部完整匿名页使用 MADV_DONTNEED，首尾仍清零。在 Android MTE 检查启用或检查失败、系统调用失败等情况下按原方式清零。保持 1024 token 容量，未降低缓存精度。默认模型打开前在 Android 28+ 请求 M_PURGE，在 glibc 上调用 malloc_trim，实际释放量由分配器决定。

从 native 目录执行以下命令。QEMU 覆盖 Cortex-A53 与 max 两条路径，比较的是计算结果，耗时不能用于推算真机速度。

```sh
QEMU=qemu-aarch64 bash test/arm-exact.sh
g++ -O3 -std=c++17 test/exact-argmax.cpp -o out/argmax && out/argmax
```

## Linux 端 JNI 联调

需要 JDK 21 的 jni.h 和 jni_md.h，沿用上述 LLAMA_SRC。默认由 CMake 编译。若已经有同版本、使用上述延迟调度补丁的桌面动态库，可设置 LLAMA_LIB 为其绝对路径以复用。以下程序独立运行，不要将 test/ 中的测试类编入 APK。测试覆盖重复前缀、取消、非法输入、超限后再次生成和关闭后的调用。

```sh
export JAVA_HOME=/absolute/path/to/jdk
export GGUF=/absolute/path/to/hy3.gguf
bash linux.sh
bash test/external.sh "$GGUF"
bash test/external.sh /absolute/path/to/qwen2.5-0.5b-instruct-q4_k_m.gguf chatml
mkdir -p out/tests
java -m jdk.compiler/com.sun.tools.javac.Main -d out/tests test/NativeMt.java
OMP_WAIT_POLICY=PASSIVE java -Xcheck:jni -Djava.library.path=out/linux -cp out/tests app.hibiki.NativeMt "$GGUF" 0 1
```

内部模型的早期演示日志在 test/linux-hy3.log。独立模型通过只读 FD 调用的日志为 test/external-hy.log 和 test/external-qwen.log。Linux 侧用于验证 JNI 行为，没有运行 Android 隔离进程。本次使用的测试权重 SHA-256 为 bae6e591103654ff43ef0de7d1492f6e6df1f955505f6bb2cc52e86fc399a942。测试类的中文要求词只用来检查 JNI 基础行为，与 Android 交付版本可能不同。此结果不表示应用真机质量或性能。
