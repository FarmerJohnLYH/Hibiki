#pragma once
#include <algorithm>

// Same first maximum as std::max_element, including ties, signed zero and
// unordered comparisons. Independent lanes allow SIMD without fast-math.
inline int first_max(const float * scores, int size) {
    constexpr int width = 16;
    float best[width];
    std::fill_n(best, width, scores[0]);
    int index[width] = {};
    int i = 0;
    for (; i <= size - width; i += width) {
        for (int k = 0; k < width; ++k) {
            const float v = scores[i+k];
            const bool higher = v > best[k];
            best[k] = higher ? v : best[k];
            index[k] = higher ? i+k : index[k];
        }
    }
    int winner = 0;
    for (int k = 0; k < width; ++k) {
        if (best[k] > scores[winner] || (best[k] == scores[winner] && index[k] < winner))
            winner = index[k];
    }
    for (; i < size; ++i) if (scores[i] > scores[winner]) winner = i;
    return winner;
}
