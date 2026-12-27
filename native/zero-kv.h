#pragma once
#include <cstring>
#if defined(__linux__)
#include <sys/mman.h>
#include <unistd.h>
#if defined(__ANDROID__) && defined(__aarch64__)
#include <sys/prctl.h>
#endif
#endif

// The pinned ordinary CPU allocator uses posix_memalign on Linux/Android.
// Only discard full pages INSIDE a fresh private, anonymous CPU allocation.
// Never touch mapped weights, imported buffers, allocator metadata or neighbours.
static void init_hibiki_kv(ggml_backend_buffer_t buf, bool no_alloc) {
#if defined(__linux__)
#if defined(__ANDROID__) && defined(__aarch64__)
    // Discarding tagged pages can reset allocation tags under MTE.
    if ((prctl(PR_GET_TAGGED_ADDR_CTRL, 0L, 0L, 0L, 0L) & PR_MTE_TCF_MASK) != 0) {
        ggml_backend_buffer_clear(buf, 0);
        return;
    }
#endif
    const size_t size = ggml_backend_buffer_get_size(buf);
    if (!no_alloc && size >= (1u << 20) &&
            ggml_backend_buffer_get_type(buf) == ggml_backend_cpu_buffer_type()) {
        const long page = sysconf(_SC_PAGESIZE);
        auto * base = static_cast<unsigned char *>(ggml_backend_buffer_get_base(buf));
        if (base && page > 0 && size > 2u * static_cast<size_t>(page)) {
            const size_t lead = (page - reinterpret_cast<uintptr_t>(base) % page) % page;
            const size_t full = (size - lead) / page * page;
            if (madvise(base + lead, full, MADV_DONTNEED) == 0) {
                std::memset(base, 0, lead);
                std::memset(base + lead + full, 0, size - lead - full);
                return;
            }
        }
    }
#endif
    ggml_backend_buffer_clear(buf, 0);
}
