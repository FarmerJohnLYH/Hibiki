#pragma once
#include <cstdint>

// Single-session, single-caller. Only use with the pinned Hy-MT3 token_embd.weight.
// The mapped result expires on the next project() call or object destruction.
class HibikiQ6 {
    struct State;
    State * s = nullptr;
public:
    HibikiQ6() = default;
    HibikiQ6(const HibikiQ6 &) = delete;
    HibikiQ6 &operator=(const HibikiQ6 &) = delete;
    ~HibikiQ6();
    bool init(const void * weights, uint32_t rows) noexcept;
    // 1..4 contiguous columns, 8 block_q8_K inputs and rows*8 results per column.
    const int32_t * project(const void * activation, uint32_t columns=1) noexcept;
    const char * deviceName() const noexcept;
};
