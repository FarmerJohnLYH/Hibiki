// JNI entry points for packaged and isolated file-backed models. No network or model discovery.
#include "llama.h"
#include "gguf.h"
#include "ggml-cpu.h"
#include "exact-argmax.h"
#ifdef HIBIKI_VULKAN
#include "accel/bridge.h"
#endif
#include <jni.h>
#include <fcntl.h>
#if defined(__ANDROID__) || defined(__GLIBC__)
#include <malloc.h>
#endif
#include <sys/stat.h>
#include <unistd.h>
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdio>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <unordered_map>
#include <vector>

namespace {
using Error = std::runtime_error;
struct Cancelled {};

void initialize() {
    static std::once_flag once;
    std::call_once(once, [] {
        // Do not put subtitles, paths or generated tokens in logcat.
        llama_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
        llama_backend_init();
    });
}

// The path in the isolated worker is a descriptor number received over Binder.
// Do not reopen /proc/self/fd/N by pathname. Its target belongs to a different UID.
FILE *external_stream(const char *path) {
    const std::string name(path);
    const std::string prefix("/proc/self/fd/");
    if (name.compare(0, prefix.size(), prefix) != 0) {
#ifdef __ANDROID__
        throw Error("MT descriptor required");
#else
        return fopen(path, "rb"); // Desktop test runner only.
#endif
    }
    if (name.size() <= prefix.size() || name.size() - prefix.size() > 9) throw Error("Invalid MT descriptor");
    int source = 0;
    for (size_t i = prefix.size(); i < name.size(); i++) {
        if (name[i] < '0' || name[i] > '9') throw Error("Invalid MT descriptor");
        source = source * 10 + (name[i] - '0');
    }
    int copy = fcntl(source, F_DUPFD_CLOEXEC, 3);
    if (copy < 0) throw Error("Invalid MT descriptor");
    const int flags = fcntl(copy, F_GETFL);
    FILE *fp = flags >= 0 && (flags & O_ACCMODE) == O_RDONLY ? fdopen(copy, "rb") : nullptr;
    if (!fp) {
        ::close(copy);
        throw Error("A read-only MT descriptor is required");
    }
    return fp;
}

// Java bounds the metadata before this second check in an isolated process.
// Only single-file, decoder-only language models can reach context construction.
void inspect_external(FILE *fp) {
    struct stat st{};
    uint32_t magic = 0, version = 0;
    uint64_t nt = 0, nkv = 0;
    if (fstat(fileno(fp), &st) != 0 || !S_ISREG(st.st_mode) ||
            st.st_size < 4096 || st.st_size > (8LL << 30) ||
            fread(&magic, 4, 1, fp) != 1 || magic != 0x46554747u ||
            fread(&version, 4, 1, fp) != 1 || version < 2 || version > 3 ||
            fread(&nt, 8, 1, fp) != 1 || nt < 1 || nt > 8192 ||
            fread(&nkv, 8, 1, fp) != 1 || nkv < 1 || nkv > 4096 ||
            fseeko(fp, 0, SEEK_SET) != 0) throw Error("Invalid GGUF header");
    std::unique_ptr<gguf_context, decltype(&gguf_free)> metadata(
        gguf_init_from_file_ptr(fp, {true, nullptr}), gguf_free);
    const auto *g = metadata.get();
    if (!g || fseeko(fp, 0, SEEK_SET) != 0) throw Error("Invalid GGUF metadata");
    auto string_value = [g](const char *key) {
        const int64_t id = gguf_find_key(g,key);
        return id >= 0 && gguf_get_kv_type(g,id) == GGUF_TYPE_STRING
            ? std::string(gguf_get_val_str(g,id)) : std::string();
    };
    const auto arch = string_value("general.architecture");
    if (arch != "hunyuan-dense" && arch != "qwen2" && arch != "qwen3" &&
            arch != "llama" && arch != "gemma" && arch != "gemma2" && arch != "gemma3")
        throw Error("Unsupported MT architecture");
    const int64_t split = gguf_find_key(g, "split.count");
    if ((split >= 0 && (gguf_get_kv_type(g,split) != GGUF_TYPE_UINT16 || gguf_get_val_u16(g,split) != 1)) ||
            (gguf_find_key(g,"general.type") >= 0 && string_value("general.type") != "model") ||
            gguf_find_key(g,(arch+".pooling_type").c_str()) >= 0)
        throw Error("A single text-generation model is required");
    auto dimension = [g, &arch](const char *key, uint32_t limit) {
        const int64_t id = gguf_find_key(g, (arch + "." + key).c_str());
        if (id < 0 || gguf_get_kv_type(g,id) != GGUF_TYPE_UINT32) throw Error("Missing MT dimension");
        const uint32_t value = gguf_get_val_u32(g,id);
        if (!value || value > limit) throw Error("Unsupported MT dimensions");
    };
    dimension("block_count", 128);
    dimension("embedding_length", 16384);
    dimension("attention.head_count", 256);
    const int64_t vocab = gguf_find_key(g, "tokenizer.ggml.tokens");
    if (vocab < 0 || gguf_get_kv_type(g,vocab) != GGUF_TYPE_ARRAY ||
            gguf_get_arr_type(g,vocab) != GGUF_TYPE_STRING ||
            !gguf_get_arr_n(g,vocab) || gguf_get_arr_n(g,vocab)>524288)
        throw Error("Unsupported tokenizer");
    const size_t total = static_cast<size_t>(st.st_size);
    const size_t start = gguf_get_data_offset(g);
    if (start >= total || start % 32 || start > (128u << 20)) throw Error("Invalid GGUF data offset");
    for (int64_t i=0; i<gguf_get_n_tensors(g); ++i) {
        const size_t off = gguf_get_tensor_offset(g,i);
        const size_t len = gguf_get_tensor_size(g,i);
        if (!len || off > total - start || len > total - start - off)
            throw Error("Incomplete GGUF weights");
    }
}

struct Engine {
    std::atomic<bool> cancelled{false};
    std::mutex generation;
    std::unique_ptr<llama_model, decltype(&llama_model_free)> model{nullptr, llama_model_free};
    // Bound to this session only. Reverse destruction releases ctx before the pool.
#ifdef HIBIKI_VULKAN
    std::unique_ptr<void, decltype(&hibiki_release)> projection{nullptr,hibiki_release};
#endif
    std::unique_ptr<ggml_threadpool, decltype(&ggml_threadpool_free)> pool{nullptr, ggml_threadpool_free};
    std::unique_ptr<llama_context, decltype(&llama_free)> ctx{nullptr, llama_free};
    std::unique_ptr<llama_batch_ext, decltype(&llama_batch_ext_free)> batch{nullptr, llama_batch_ext_free};
    const llama_vocab * vocab = nullptr;
    std::vector<llama_token> prefix;
    int capacity;

    Engine(const char *path, jlong offset, int threads, int nctx, bool external) : capacity(nctx) {
        if (offset < 0 || offset % 32 || nctx < 128 || nctx > 4096 || threads < 1 || threads > 16)
            throw Error("Invalid MT parameters");
        initialize();
        const auto close_file = [](FILE *f) { fclose(f); };
        std::unique_ptr<FILE, decltype(close_file)> file(external ? external_stream(path) : fopen(path, "rb"), close_file);
        char magic[4];
        if (!file || fseeko(file.get(), offset, SEEK_SET) != 0 ||
                fread(magic, 1, 4, file.get()) != 4 || std::string(magic, 4) != "GGUF" ||
                fseeko(file.get(), offset, SEEK_SET) != 0)
            throw Error("Missing MT weights");

        if (external) inspect_external(file.get());
        // ASR has been closed. Release free allocator pages once at the phase
        // boundary before faulting in the model, never on a token or cue.
        if (!external) {
#if defined(__ANDROID__)
            if (__builtin_available(android 28, *)) mallopt(M_PURGE, 0);
#elif defined(__GLIBC__)
            malloc_trim(0);
#endif
        }
        auto mp = llama_model_default_params();
        mp.check_tensors = external;
        mp.n_gpu_layers = 0;
        mp.load_mode = LLAMA_LOAD_MODE_MMAP;
        mp.lazy_mode = LLAMA_LAZY_MODE_OFF;
        // Keep weight pages file-backed instead of creating a second copy in private RAM.
        mp.use_extra_bufts = false;
        model.reset(llama_model_load_from_file_ptr(file.get(), mp));
        if (!model || !(vocab = llama_model_get_vocab(model.get())) || llama_vocab_n_tokens(vocab) < 1)
            throw Error("Could not load MT model");

        if (external && (llama_model_has_encoder(model.get()) || !llama_model_has_decoder(model.get()) ||
                llama_model_is_diffusion(model.get()) || llama_model_is_recurrent(model.get()) ||
                llama_model_is_hybrid(model.get()) || llama_model_n_ctx_train(model.get()) < nctx))
            throw Error("Unsupported MT model");

        auto cp = llama_context_default_params();
        can_batch = !external && !offset && nctx == 1024 && threads >= 3;
        cp.n_seq_max = can_batch ? WIDTH + 1 : 1;
        cp.kv_unified = false;
        cp.n_ctx = nctx * cp.n_seq_max;
        cp.n_batch = cp.n_ubatch = 128;
        cp.n_outputs_max = cp.n_seq_max;
        cp.n_outputs_max_per_seq = 1;
        cp.n_threads = cp.n_threads_batch = threads;
        cp.abort_callback = [](void *p) {
            return static_cast<Engine *>(p)->cancelled.load(std::memory_order_relaxed);
        };
        cp.abort_callback_data = this;
        ctx.reset(llama_init_from_model(model.get(), cp));
        if (!ctx && can_batch) {
            can_batch = false;
            cp.n_seq_max = cp.n_outputs_max = 1;
            cp.n_ctx = nctx;
            ctx.reset(llama_init_from_model(model.get(),cp));
        }
        if (!ctx || !llama_get_memory(ctx.get())) throw Error("MT memory unavailable");
        if (threads > 1) {
            auto params = ggml_threadpool_params_default(threads);
            // Short spin across successive decode steps, sleep during pauses.
            params.poll = 2;
            pool.reset(ggml_threadpool_new(&params));
#ifdef HIBIKI_VULKAN
            if (pool && !external && !offset && llama_vocab_n_tokens(vocab)==120818) {
                if (__builtin_available(android 31, *)) {
                    if (threads>=3) projection.reset(hibiki_create());
                }
                hibiki_bind(pool.get(),projection.get());
            }
#endif
            if (pool) llama_attach_threadpool(ctx.get(), pool.get(), nullptr);
        }
        batch.reset(llama_batch_ext_init(ctx.get()));
        if (!batch) throw Error("MT batch unavailable");
    }

    void check() const {
        if (cancelled.load(std::memory_order_relaxed)) throw Cancelled{};
    }

    using Tokens = std::vector<llama_token>;
    struct Prediction {
        std::string prompt, text;
        Tokens ids;
        int limit = 0, lane = 0, row = 0, generated = 0;
        llama_token token = 0;
        bool done = false;
    };
    // The committed stream is never overwritten by speculation. Its prompt
    // history remains valid on review, cancellation, mismatch or failed decode.
    static constexpr int WIDTH = 4;
    int committed = 0;
    bool can_batch = false;
    std::vector<Prediction> pending;
    size_t cursor = 0;

    Tokens tokenize(const std::string &prompt, int limit) const {
        Tokens ids(capacity);
        const int n = llama_tokenize(vocab, prompt.data(), static_cast<int>(prompt.size()),
                                     ids.data(), capacity, false, true);
        if (n < 1 || limit < 1 || limit > capacity - n) throw Error("MT context limit");
        ids.resize(n);
        return ids;
    }

    static int shared(const Tokens &a, const Tokens &b) {
        int k = 0;
        while (k < static_cast<int>(a.size()) && k+1 < static_cast<int>(b.size()) && a[k] == b[k]) ++k;
        return k;
    }

    int add(int lane, llama_token token, llama_pos pos, bool output) {
        const int idx = llama_batch_ext_add_token(batch.get(),lane,token);
        if (idx < 0 || !llama_batch_ext_set_pos(batch.get(),idx,&pos) ||
                !llama_batch_ext_set_output_logits(batch.get(),idx,output))
            throw Error("Invalid MT batch");
        return idx;
    }

    void process() {
        check();
        const int rc = llama_process(ctx.get(), LLAMA_PROCESS_TYPE_DECODE, batch.get());
        check();
        if (rc != 0) throw Error("MT inference failed");
    }

    void decode(int lane, const llama_token *tokens, int n, int pos) {
        while (n > 0) {
            const int count = std::min<int>(n, llama_n_batch(ctx.get()));
            llama_batch_ext_clear(batch.get());
            for (int i = 0; i < count; ++i) add(lane, *tokens++, pos++, i+1 == count);
            process();
            n -= count;
        }
    }

    bool pick(int row, llama_token &token, std::string &text, int remaining) {
        check();
        const float *scores = llama_get_logits_ith(ctx.get(),row);
        if (!scores) throw Error("MT logits unavailable");
        token = first_max(scores,llama_vocab_n_tokens(vocab));
        if (!std::isfinite(scores[token])) throw Error("Invalid MT logits");
        if (llama_vocab_is_eog(vocab,token)) return true;
        if (!remaining) throw Error("MT token limit");
        char piece[4096];
        const int len = llama_token_to_piece(vocab,token,piece,sizeof(piece),0,false);
        if (len < 0) throw Error("Invalid MT token");
        text.append(piece,len);
        return false;
    }

    bool matches(const std::string &prompt, int limit) const {
        return cursor < pending.size() && pending[cursor].limit == limit && pending[cursor].prompt == prompt;
    }

    void predict(std::vector<Prediction> &requests) {
        std::lock_guard<std::mutex> lock(generation);
        check();
        if (!can_batch || requests.size() < 2 || requests.size() > WIDTH ||
                matches(requests[0].prompt,requests[0].limit)) return;
        pending.clear();
        cursor = 0;
        try {
            int lane = 0;
            for (auto &p : requests) {
                p.ids = tokenize(p.prompt,p.limit);
                if (p.ids.size() >= 256) return;
                if (lane == committed) ++lane;
                p.lane = lane++;
            }
            const auto mem = llama_get_memory(ctx.get());
            const Tokens *prev = &prefix;
            int src = committed;
            std::vector<uint8_t> snapshot;
            for (auto &p : requests) {
                check();
                const int keep = shared(*prev,p.ids);
                // Preserve the exact original prefill order and chunk shape. The
                // 64-row tiled attention kernel can differ from a short prefill.
                if (keep) {
                    // Copy only occupied KV cells; a full seq_cp would dirty
                    // 64 MiB of private cache pages per lane even on short cues.
                    const size_t size = llama_state_seq_get_size(ctx.get(),src);
                    if (!size || size > (32u<<20)) return;
                    snapshot.resize(size);
                    if (llama_state_seq_get_data(ctx.get(),snapshot.data(),size,src) != size ||
                        llama_state_seq_set_data(ctx.get(),snapshot.data(),size,p.lane) != size) return;
                }
                if (!llama_memory_seq_rm(mem,p.lane,keep,-1) ||
                        llama_memory_seq_pos_max(mem,p.lane) != keep-1 ||
                        (keep && llama_memory_seq_pos_min(mem,p.lane) != 0)) return;
                decode(p.lane,p.ids.data()+keep,int(p.ids.size())-keep,keep);
                p.done = pick(-1,p.token,p.text,p.limit);
                src = p.lane;
                prev = &p.ids;
            }
            // CPU attention switches to split-KV for single-stream lengths
            // above 256. Only group one token per independent short stream.
            for (;;) {
                llama_batch_ext_clear(batch.get());
                int active = 0;
                for (auto &p : requests) {
                    const int pos = int(p.ids.size())+p.generated;
                    p.row = -1;
                    if (p.done || pos >= 256) continue;
                    p.row = add(p.lane,p.token,pos,true);
                    ++active;
                }
                if (!active) break;
                process();
                for (auto &p : requests) if (p.row >= 0) {
                    ++p.generated;
                    p.done = pick(p.row,p.token,p.text,p.limit-p.generated);
                }
            }
            for (auto &p : requests) while (!p.done) {
                decode(p.lane,&p.token,1,int(p.ids.size())+p.generated);
                ++p.generated;
                p.done = pick(-1,p.token,p.text,p.limit-p.generated);
            }
            pending = std::move(requests);
        } catch (const Cancelled &) {
            throw;
        } catch (...) {
            // Optional lookahead failed. The caller still invokes generate()
            // in original order, with any necessary retries in between.
            check();
        }
    }

    std::string generate(const std::string &prompt, int limit) {
        std::lock_guard<std::mutex> lock(generation);
        check();
        if (matches(prompt,limit)) {
            auto &p = pending[cursor++];
            committed = p.lane;
            prefix = std::move(p.ids);
            std::string text = std::move(p.text);
            if (cursor == pending.size()) pending.clear();
            return text;
        }
        pending.clear();
        Tokens ids = tokenize(prompt,limit);
        const auto memory = llama_get_memory(ctx.get());
        int keep = shared(prefix,ids);
        if (!keep || !llama_memory_seq_rm(memory,committed,keep,-1) ||
                llama_memory_seq_pos_max(memory,committed) != keep-1 ||
                llama_memory_seq_pos_min(memory,committed) != 0) {
            llama_memory_clear(memory,false);
            keep = 0;
        }
        prefix.clear();
        const int n = int(ids.size());
        decode(committed,ids.data()+keep,n-keep,keep);
        std::string result;
        llama_token token;
        for (int i=0; !pick(-1,token,result,limit-i); ++i) decode(committed,&token,1,n+i);
        prefix = std::move(ids);
        return result;
    }
};

// IDs never refer directly to native addresses. A concurrent cancel/close cannot
// invalidate a running call, and a stale handle cannot target a new engine.
struct Sessions {
    std::mutex lock;
    jlong next = 1;
    std::unordered_map<jlong, std::shared_ptr<Engine>> engines;
};
Sessions &sessions() {
    static Sessions s;
    return s;
}
std::shared_ptr<Engine> get(jlong id, bool remove = false) {
    auto &s = sessions();
    std::lock_guard<std::mutex> lock(s.lock);
    auto it = s.engines.find(id);
    if (it == s.engines.end()) return nullptr;
    auto e = it->second;
    if (remove) s.engines.erase(it);
    return e;
}

void report(JNIEnv *env, const char *type, const char *message) {
    if (env->ExceptionCheck()) return;
    if (jclass cls = env->FindClass(type)) env->ThrowNew(cls, message);
}
void handleFailure(JNIEnv *env) {
    try {
        throw;
    } catch (const Cancelled &) {
        report(env, "java/util/concurrent/CancellationException", "MT cancelled");
    } catch (const Error &e) {
        report(env, "java/lang/IllegalStateException", e.what());
    } catch (...) {
        report(env, "java/lang/IllegalStateException", "MT unavailable");
    }
}
} // namespace

static jlong open_model(JNIEnv *env, jstring path, jlong offset, jint threads, jint nctx, bool external) {
    try {
        if (!path) throw Error("Missing MT path");
        auto release = [=](const char *p) { env->ReleaseStringUTFChars(path, p); };
        std::unique_ptr<const char, decltype(release)> p(env->GetStringUTFChars(path, nullptr), release);
        if (!p) return 0;
        auto e = std::make_shared<Engine>(p.get(), offset, threads, nctx, external);
        auto &s = sessions();
        std::lock_guard<std::mutex> lock(s.lock);
        const jlong id = s.next++;
        s.engines.emplace(id, std::move(e));
        return id;
    } catch (...) { handleFailure(env); return 0; }
}

extern "C" JNIEXPORT jlong JNICALL Java_app_hibiki_NativeMt_open(
        JNIEnv *env, jclass, jstring path, jlong offset, jint threads, jint nctx) {
    return open_model(env, path, offset, threads, nctx, false);
}

extern "C" JNIEXPORT jlong JNICALL Java_app_hibiki_NativeMt_openExternal(
        JNIEnv *env, jclass, jstring path, jint threads, jint nctx) {
    return open_model(env, path, 0, threads, nctx, true);
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_app_hibiki_NativeMt_generate(
        JNIEnv *env, jclass, jlong handle, jbyteArray input, jint maxTokens) {
    try {
        auto e = get(handle);
        if (!e) throw Error("Closed MT session");
        const jsize size = input ? env->GetArrayLength(input) : 0;
        if (size < 1 || size > 65536) throw Error("Invalid MT prompt");
        std::string prompt(size, 0);
        env->GetByteArrayRegion(input, 0, size, reinterpret_cast<jbyte *>(prompt.data()));
        if (env->ExceptionCheck()) return nullptr;
        const auto result = e->generate(prompt, maxTokens);
        const jsize n = static_cast<jsize>(result.size());
        jbyteArray out = env->NewByteArray(n);
        if (out && n) env->SetByteArrayRegion(out, 0, n, reinterpret_cast<const jbyte *>(result.data()));
        return out;
    } catch (...) { handleFailure(env); return nullptr; }
}

extern "C" JNIEXPORT void JNICALL Java_app_hibiki_NativeMt_generateBatch(
        JNIEnv *env, jclass, jlong handle, jobjectArray prompts, jintArray limits) {
    try {
        auto e = get(handle);
        if (!e) throw Error("Closed MT session");
        e->check();
        if (!e->can_batch || !prompts || !limits) return;
        const jsize n = env->GetArrayLength(prompts);
        if (n < 2 || n > Engine::WIDTH || env->GetArrayLength(limits) != n) return;
        jint caps[Engine::WIDTH];
        env->GetIntArrayRegion(limits,0,n,caps);
        if (env->ExceptionCheck()) return;
        std::vector<Engine::Prediction> requests(n);
        for (jsize i=0; i<n; ++i) {
            auto input = static_cast<jbyteArray>(env->GetObjectArrayElement(prompts,i));
            if (env->ExceptionCheck() || !input) return;
            const jsize len = env->GetArrayLength(input);
            if (len < 1 || len > 65536) return;
            auto &p = requests[i];
            p.prompt.resize(len);
            env->GetByteArrayRegion(input,0,len,reinterpret_cast<jbyte *>(p.prompt.data()));
            env->DeleteLocalRef(input);
            if (env->ExceptionCheck()) return;
            p.limit = caps[i];
        }
        e->predict(requests);
    } catch (...) { handleFailure(env); }
}

extern "C" JNIEXPORT void JNICALL Java_app_hibiki_NativeMt_cancel(JNIEnv *env, jclass, jlong id) {
    try { if (auto e = get(id)) e->cancelled.store(true); }
    catch (...) { handleFailure(env); }
}

extern "C" JNIEXPORT void JNICALL Java_app_hibiki_NativeMt_close(JNIEnv *env, jclass, jlong id) {
    try { if (auto e = get(id, true)) e->cancelled.store(true); }
    catch (...) { handleFailure(env); }
}
