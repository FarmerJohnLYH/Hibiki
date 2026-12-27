# Vulkan Q6_K 验证

只验证指定版本 Hy-MT3 的词表投影。其 `token_embd.weight` 从 GGUF 偏移 5098752 处开始，共 120818 行，每行 2048 个元素。每次输入 1 至 4 列，每列由 8 个原始 `block_q8_K` 组成。每个工作组只解包一次权重，每列计算一行的 8 个独立整数结果，采用打包的 4×int8 有符号 OpSDot。每块的绝对值上界为 256×32×128×128，足以放进 int32。浮点缩放与跨块累加保留在 CPU 侧，着色器不执行浮点计算。此测试无法单独证明完整翻译输出一致或推理提速。

在 Linux x86_64 上设置 ANDROID_NDK_HOME 指向 r28c，使用 Python 3、g++ 和带有 Vulkan 驱动的 libvulkan.so.1 运行。

```sh
out=$(mktemp -d)
# 另设 LLAMA_SRC 为 llama.cpp v1.2.0 源码绝对路径、QEMU 为 qemu-aarch64 绝对路径，可追加 ARM 浮点比对
LP_NUM_THREADS=1 bash verify.sh "$out" /absolute/path/to/Hy-MT3.gguf
```

脚本先校验文件 SHA-256，再用 NDK glslc 生成 SPIR-V 并执行 spirv-val，交叉编译独立的 `q6-android` 检查器，同时在主机运行 `q6-host`。在 ARM64 Android 上将检查器和已校验的 GGUF 放到测试机可执行的私有测试目录，从 shell 执行 `./q6-android /absolute/path/to/Hy-MT3.gguf`。固定模型以外的文件不能用作测试输入。

- 设备端要求 Vulkan 1.1+、集成 GPU、VK_KHR_shader_integer_dot_product、4×int8 有符号打包点积硬件加速、至少 1 GiB 的共享堆且支持一致性映射。无支持或初始化失败时检查程序返回 77。
- 仅 Linux 验证启用 HIBIKI_VK_SOFTWARE，允许使用软件实现。Android 构建不能定义此宏。
- 每个实例的三块 Vulkan 缓冲区分别为权重 202974240 字节、输入 9348 字节、结果 15464704 字节，另有驱动、页对齐和管线开销。4 列共享一份权重，初始化后复用缓冲区。权重按 32768 行分成 4 段提交。每次按输出行序在栅栏完成后读取，等待超时会尝试等待设备空闲以安全释放。驱动阻塞时无法保证超时后立即返回。
- Mesa 25.0.7 lavapipe（LLVM 19.1.7）配合 Khronos 验证层，按 1、4、2、3、1 列依次提交。对真实词表使用零向量、全 -128、全 127 和八组固定随机激活。11 列共 10631984 个整数块与 CPU 参考完全一致。将这些整数块传给 QEMU ARM64，保留原有浮点缩放及融合乘加顺序，1328998 个输出分数全部逐位相同。未启用软件测试宏时同一实现被正确拒绝。软件模拟耗时不能代表移动 GPU 性能。
- 应用端对每个列数分别比较前 4 次完整 CPU 输出，跳过首次计时，后三次耗时中位数低于 CPU 的 80% 才启用。后续持续变慢会停用该列宽。如任一列校验不一致，整个进程改用 CPU。`check-bridge.cpp` 使用已知整数结果和模拟的计时，测试各列独立选择、慢速停用、执行失败与末列末项不一致后的回退。
