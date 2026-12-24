# 翻译模型实测明细

每项使用一组固定权重和模板。自动评测表按两种语言 chrF 之和降序排列，英语专用对照排在最后。相同模型的不同量化版本分开列出。数值为本次实测，详见 [复现方法和限制](README.md)。

## 语义盲评

A 可直接用，B 需要编辑，C 关键错误。每种语言 32 句，每句两次独立 AI 判读，共 64 票。评分为 100 × (A + 0.5 × B) / 64。分数不等于翻译准确率。

| 模型 | 日语 A/B/C | 日语分 | 英语 A/B/C | 英语分 |
|---|---:|---:|---:|---:|
| Hy-MT3 1.8B Q4_K_M（内置） | 51/9/4 | 86.72 | 47/13/4 | 83.59 |
| DXTO Manga JaZh 1.8B Q4_0 | 50/10/4 | 85.94 | 53/11/0 | 91.41 |
| fumetodev Manga 1.8B Q4_K_M | 51/8/5 | 85.94 | 47/10/7 | 81.25 |
| HY-MT1.5 1.8B Q6_K | 52/6/6 | 85.94 | 38/22/4 | 76.56 |
| Hy-MT2 1.8B Q4_K_M | 51/7/6 | 85.16 | 49/15/0 | 88.28 |
| Hy-MT2 1.8B Q6_K | 45/13/6 | 80.47 | 45/15/4 | 82.03 |
| Hy-MT2 1.8B Q8_0 | 45/12/7 | 79.69 | 51/11/2 | 88.28 |
| Sakura 1.5B v1.0 FP16 | 40/19/5 | 77.34 | 25/13/26 | 49.22 |
| Qwen3 8B Q4_K_M | 43/12/9 | 76.56 | 47/15/2 | 85.16 |
| Qwen2.5 7B Q4_K_M | 38/22/4 | 76.56 | 43/16/5 | 79.69 |
| Qwen3 4B Q4_K_M | 39/14/11 | 71.88 | 44/16/4 | 81.25 |
| Orion Qwen3 1.7B Q4_K_M | 34/18/12 | 67.19 | 0/4/60 | 3.13 |
| Qwen2.5 3B Q4_K_M | 32/17/15 | 63.28 | 33/22/9 | 68.75 |
| Gemma 3 4B IT Q4_K_M | 28/20/16 | 59.38 | 35/27/2 | 75.78 |

## 自动评测与 CPU 耗时

耗时均为秒。每种语言的时间依次为 32 句总计、单句平均和第 95 百分位。加载只计算一次，不含下载、JVM 启动、预热和字幕排版。回退计数包含空串或应用标注的原文，统计不到所有无效内容。模型名链接指向逐句输出，权重一栏链接至对应版本。

| 模型 | 权重 GB | 加载 | 日 chrF | 日 总计 / 均值 / P95 | 英 chrF | 英 总计 / 均值 / P95 | 回退 日/英 | CPU |
|---|---:|---:|---:|---|---:|---|---|---|
| [Hy-MT2 1.8B Q8_0](results/hy2q8.json) | [1.909](https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF/blob/6c541cd9ceb0f6ae60efb2c29fb597a498203db1/Hy-MT2-1.8B-Q8_0.gguf) | 0.41 | 37.49 | 40.81 / 1.28 / 1.86 | 37.04 | 36.35 / 1.14 / 1.72 | 0/0 | 9V74 |
| [Hy-MT2 1.8B Q6_K](results/hy2q6.json) | [1.475](https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF/blob/6c541cd9ceb0f6ae60efb2c29fb597a498203db1/Hy-MT2-1.8B-Q6_K.gguf) | 0.36 | 37.21 | 25.66 / 0.80 / 1.19 | 36.97 | 24.55 / 0.77 / 1.19 | 0/0 | 9V45 |
| [DXTO Manga JaZh 1.8B Q4_0](results/sakura-small.json) | [1.080](https://huggingface.co/DXTO/HY-MT2-1.8B-Manga-JaZh/blob/2c379b2814d83822bc734dbd871a9b20387b5776/HY-MT2-1.8B-Manga-JaZh-Q4_0.gguf) | 0.29 | 36.41 | 27.93 / 0.87 / 1.14 | 37.29 | 26.07 / 0.81 / 1.71 | 0/0 | 9V45 |
| [fumetodev Manga 1.8B Q4_K_M](results/hymanga.json) | [1.133](https://huggingface.co/fumetodev/Hy-MT2-1.8B-JP-Manga-Finetune-chinese-zh-Hans-v1-GGUF/blob/e5c4591e678ad7a0e46a305a02468d6da4e90fb9/manga-zh-Hans-v1-Q4_K_M.gguf) | 0.37 | 38.30 | 38.92 / 1.22 / 1.68 | 34.56 | 36.15 / 1.13 / 1.85 | 0/0 | 8573C |
| [Qwen3 8B Q4_K_M](results/q3-8.json) | [5.028](https://huggingface.co/unsloth/Qwen3-8B-GGUF/blob/a6adef130ffb23ddaf1a62fec9dced968c9bc482/Qwen3-8B-Q4_K_M.gguf) | 0.71 | 36.82 | 158.12 / 4.94 / 6.56 | 35.37 | 157.39 / 4.92 / 6.74 | 0/0 | 6975P-C |
| [HY-MT1.5 1.8B Q6_K](results/hy15.json) | [1.475](https://huggingface.co/tencent/HY-MT1.5-1.8B-GGUF/blob/265b2e615a7dc9b06c435dc878829ad99a512ba2/HY-MT1.5-1.8B-Q6_K.gguf) | 0.30 | 35.60 | 43.24 / 1.35 / 1.85 | 36.50 | 41.85 / 1.31 / 1.99 | 0/0 | 6975P-C |
| [Hy-MT3 1.8B Q4_K_M（内置）](results/hy3app.json) | [1.348](https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF/blob/02969629feae5b30a9c084179517a5de188f8862/Hy-MT3-1.8B-Q4_K_M.gguf) | 0.25 | 35.86 | 30.20 / 0.94 / 1.42 | 35.11 | 27.52 / 0.86 / 1.29 | 0/0 | 9V74 |
| [Hy-MT3 1.8B Q4_K_M（导入）](results/hy3.json) | [1.348](https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF/blob/02969629feae5b30a9c084179517a5de188f8862/Hy-MT3-1.8B-Q4_K_M.gguf) | 0.44 | 35.86 | 33.22 / 1.04 / 1.37 | 35.11 | 30.83 / 0.96 / 1.46 | 0/0 | 7763 |
| [Hy-MT2 1.8B Q4_K_M](results/hy2.json) | [1.133](https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF/blob/6c541cd9ceb0f6ae60efb2c29fb597a498203db1/Hy-MT2-1.8B-Q4_K_M.gguf) | 0.31 | 37.21 | 19.01 / 0.59 / 0.80 | 33.40 | 18.24 / 0.57 / 0.88 | 0/0 | 9V45 |
| [Qwen2.5 7B Q4_K_M](results/q25-7.json) | [4.683](https://huggingface.co/bartowski/Qwen2.5-7B-Instruct-GGUF/blob/8911e8a47f92bac19d6f5c64a2e2095bd2f7d031/Qwen2.5-7B-Instruct-Q4_K_M.gguf) | 0.65 | 36.14 | 136.95 / 4.28 / 5.55 | 31.32 | 136.18 / 4.26 / 6.02 | 0/0 | 6975P-C |
| [Hy-MT3 1.8B Q8_0](results/hy3q8.json) | [1.909](https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF/blob/02969629feae5b30a9c084179517a5de188f8862/Hy-MT3-1.8B-Q8_0.gguf) | 0.49 | 33.84 | 53.31 / 1.67 / 2.20 | 33.44 | 47.55 / 1.49 / 2.33 | 0/0 | 8370C |
| [Sakura 1.5B v1.0 FP16](results/sakura.json) | [3.560](https://huggingface.co/SakuraLLM/Sakura-1.5B-Qwen2.5-v1.0-GGUF/blob/959df27e558735027e0e56b65cda800871973538/sakura-1.5b-qwen2.5-v1.0-fp16.gguf) | 1.54 | 39.27 | 56.58 / 1.77 / 2.51 | 27.92 | 104.08 / 3.25 / 14.20 | 0/0 | 9V74 |
| [Qwen3 4B Q4_K_M](results/q3-4base.json) | [2.497](https://huggingface.co/ggml-org/Qwen3-4B-GGUF/blob/2f3b082b1356a6123f7ed71e65aea340da25d53c/Qwen3-4B-Q4_K_M.gguf) | 0.54 | 35.74 | 60.23 / 1.88 / 2.29 | 30.34 | 59.95 / 1.87 / 2.37 | 0/0 | 9V74 |
| [Qwen2.5 3B Q4_K_M](results/q25-3.json) | [2.105](https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/blob/7dabda4d13d513e3e842b20f0d435c732f172cbe/qwen2.5-3b-instruct-q4_k_m.gguf) | 0.43 | 34.62 | 64.25 / 2.01 / 2.52 | 30.94 | 61.26 / 1.91 / 2.86 | 0/0 | 6975P-C |
| [Qwen3 4B Instruct 2507 Q4_K_M](results/q3-4.json) | [2.497](https://huggingface.co/unsloth/Qwen3-4B-Instruct-2507-GGUF/blob/a06e946bb6b655725eafa393f4a9745d460374c9/Qwen3-4B-Instruct-2507-Q4_K_M.gguf) | 0.48 | 30.68 | 195.32 / 6.10 / 15.16 | 30.61 | 127.58 / 3.99 / 10.61 | 6/0 | 6975P-C |
| [Gemma 3 4B IT Q4_K_M](results/gemma-4.json) | [2.490](https://huggingface.co/unsloth/gemma-3-4b-it-GGUF/blob/5a3566e716d80f709ed7b79817eaf7733d2a1fce/gemma-3-4b-it-Q4_K_M.gguf) | 0.53 | 31.11 | 87.23 / 2.73 / 3.71 | 28.18 | 87.48 / 2.73 / 3.60 | 0/0 | 6975P-C |
| [Qwen2.5 1.5B Q5_K_M](results/q25-15q5.json) | [1.285](https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/blob/91cad51170dc346986eccefdc2dd33a9da36ead9/qwen2.5-1.5b-instruct-q5_k_m.gguf) | 0.31 | 27.08 | 38.71 / 1.21 / 1.80 | 31.43 | 38.06 / 1.19 / 1.77 | 0/0 | 6973P-C |
| [Qwen3 1.7B Q8_0](results/q3-17q8.json) | [1.834](https://huggingface.co/Qwen/Qwen3-1.7B-GGUF/blob/90862c4b9d2787eaed51d12237eafdfe7c5f6077/Qwen3-1.7B-Q8_0.gguf) | 0.54 | 28.22 | 43.05 / 1.35 / 1.73 | 29.21 | 42.16 / 1.32 / 1.85 | 0/0 | 7763 |
| [Qwen2.5 1.5B Q4_K_M](results/q25-15.json) | [1.117](https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/blob/91cad51170dc346986eccefdc2dd33a9da36ead9/qwen2.5-1.5b-instruct-q4_k_m.gguf) | 0.35 | 27.39 | 24.49 / 0.77 / 1.00 | 29.18 | 24.31 / 0.76 / 1.07 | 0/0 | 9V74 |
| [Interpreter Qwen3 1.7B Q4_K_M](results/interpreter.json) | [1.107](https://huggingface.co/mradermacher/Interpreter-Qwen3-1.7B-GGUF/blob/c035741cae8d93feebec9adaf49f1fbfacf4170c/Interpreter-Qwen3-1.7B.Q4_K_M.gguf) | 0.40 | 24.30 | 38.48 / 1.20 / 1.59 | 32.23 | 38.44 / 1.20 / 1.65 | 0/0 | 8573C |
| [Qwen3 1.7B Q4_K_M](results/q3-17.json) | [1.282](https://huggingface.co/ggml-org/Qwen3-1.7B-GGUF/blob/daeb8e2d528a760970442092f6bf1e55c3b659eb/Qwen3-1.7B-Q4_K_M.gguf) | 0.37 | 29.81 | 23.66 / 0.74 / 2.23 | 26.15 | 20.26 / 0.63 / 0.87 | 0/0 | 9V45 |
| [Llama 3.1 8B Q4_K_M](results/llama-8.json) | [4.921](https://huggingface.co/bartowski/Meta-Llama-3.1-8B-Instruct-GGUF/blob/bf5b95e96dac0462e2a09145ec66cae9a3f12067/Meta-Llama-3.1-8B-Instruct-Q4_K_M.gguf) | 0.91 | 27.03 | 130.97 / 4.09 / 5.86 | 28.76 | 123.82 / 3.87 / 5.91 | 0/0 | 9V74 |
| [Orion Qwen3 1.7B Q4_K_M](results/orion.json) | [1.107](https://huggingface.co/mradermacher/Orion-Qwen3-1.7B-SFT-v2601-GGUF/blob/a6c0577c056289391bfe9dedf83427cb37212cb3/Orion-Qwen3-1.7B-SFT-v2601.Q4_K_M.gguf) | 0.33 | 36.79 | 38.29 / 1.20 / 1.85 | 11.90 | 176.72 / 5.52 / 15.71 | 0/3 | 6975P-C |
| [Qwen2.5 0.5B Q4_K_M](results/q25-05.json) | [0.491](https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/blob/9217f5db79a29953eb74d5343926648285ec7e67/qwen2.5-0.5b-instruct-q4_k_m.gguf) | 0.29 | 20.32 | 13.66 / 0.43 / 0.67 | 26.04 | 11.95 / 0.37 / 0.51 | 0/0 | 9V74 |
| [Qwen3 0.6B Q8_0](results/q3-06.json) | [0.639](https://huggingface.co/Qwen/Qwen3-0.6B-GGUF/blob/23749fefcc72300e3a2ad315e1317431b06b590a/Qwen3-0.6B-Q8_0.gguf) | 0.30 | 22.26 | 16.58 / 0.52 / 1.91 | 21.96 | 10.89 / 0.34 / 0.49 | 2/0 | 9V45 |
| [Llama 3.2 3B Q4_K_M](results/llama-3.json) | [2.019](https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/blob/5ab33fa94d1d04e903623ae72c95d1696f09f9e8/Llama-3.2-3B-Instruct-Q4_K_M.gguf) | 0.63 | 19.93 | 76.32 / 2.38 / 4.34 | 23.13 | 62.77 / 1.96 / 2.93 | 1/0 | 7763 |
| [M2M-100 1.2B](results/m2m12.json) | [4.958](https://huggingface.co/facebook/m2m100_1.2B/tree/7b36184180524c1a1bbfa37f120a608046250b98) | 3.23 | 21.00 | 94.64 / 2.96 / 3.92 | 21.31 | 99.45 / 3.11 / 4.20 | 0/0 | 9V74 |
| [Gemma 3 1B IT Q4_K_M](results/gemma-1.json) | [0.806](https://huggingface.co/unsloth/gemma-3-1b-it-GGUF/blob/f0b45be0aac41bd6a100a4b5734cad5f67255bfb/gemma-3-1b-it-Q4_K_M.gguf) | 0.29 | 18.79 | 22.14 / 0.69 / 1.62 | 21.99 | 16.99 / 0.53 / 0.72 | 0/0 | 9V45 |
| [NLLB-200 distilled 1.3B](results/nllb13.json) | [5.483](https://huggingface.co/facebook/nllb-200-distilled-1.3B/tree/7be3e24664b38ce1cac29b8aeed6911aa0cf0576) | 4.14 | 18.25 | 78.95 / 2.47 / 3.51 | 21.46 | 85.07 / 2.66 / 3.84 | 0/0 | 6975P-C |
| [NLLB-200 distilled 600M](results/nllb06.json) | [2.460](https://huggingface.co/facebook/nllb-200-distilled-600M/tree/f8d333a098d19b4fd9a8b18f94170487ad3f821d) | 2.84 | 16.64 | 37.52 / 1.17 / 1.67 | 19.89 | 39.63 / 1.24 / 1.73 | 0/0 | 6975P-C |
| [M2M-100 418M](results/m2m04.json) | [1.936](https://huggingface.co/facebook/m2m100_418M/tree/55c2e61bbf05dfb8d7abccdc3fae6fc8512fd636) | 1.92 | 15.87 | 34.37 / 1.07 / 1.53 | 16.02 | 35.87 / 1.12 / 1.60 | 0/0 | 8573C |
| [OPUS-MT en-zh](results/opus-en.json) | [0.312](https://huggingface.co/Helsinki-NLP/opus-mt-en-zh/tree/408d9bc410a388e1d9aef112a2daba955b945255) | 0.59 | — | — | 24.79 | 3.78 / 0.12 / 0.16 | —/0 | 6975P-C |
| [Llama 3.2 1B Q4_K_M](results/llama-1.json) | [0.808](https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/blob/067b946cf014b7c697f3654f621d577a3e3afd1c/Llama-3.2-1B-Instruct-Q4_K_M.gguf) | 0.31 | 10.00 | 117.62 / 3.68 / 10.68 | 13.95 | 55.25 / 1.73 / 2.28 | 7/0 | 6975P-C |
| [Gemma 3 270M IT Q8_0](results/gemma-027.json) | [0.292](https://huggingface.co/unsloth/gemma-3-270m-it-GGUF/blob/c90975dbd40c0c7b275fefaae758c3415c906238/gemma-3-270m-it-Q8_0.gguf) | 0.31 | 3.37 | 17.27 / 0.54 / 1.57 | 9.10 | 12.31 / 0.38 / 1.39 | 9/0 | 9V74 |
| [Haidass Translate 143M Q8_0](results/haidass.json) | [0.188](https://huggingface.co/umeiko/Haidass-Translate-143M-GGUF/blob/0763c602a8099460a5fc767ee095abbe13f87332/haidass-translate-143m-q8_0.gguf) | 0.16 | 0.00 | 22.80 / 0.71 / 2.74 | 0.28 | 78.15 / 2.44 / 3.95 | 6/1 | 8573C |

## 没有给出分数的候选

- Hy-MT2 7B Q4_K_M 和 Hy-MT3 7B Q4_K_M 在当前应用的 GGUF 预检中缺少匹配的对话标记。
- Index-Translate 2B Q4_K_M 的架构未被当前引擎接受。
- [预检日志摘要](unsupported.tsv) 保存权重哈希及失败原因。仅表明当前应用不兼容，不评价原模型的能力。
