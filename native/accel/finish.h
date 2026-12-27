#pragma once
#include <math.h>
#include <stdint.h>
#include <string.h>

// 1.3.2's ARM64 Q6_K dot accumulates eight integer blocks in order, with
// an FP32 multiply followed by FMADD. Never contract the two multiplies.
static inline void hibiki_finish(float *restrict_out, const int32_t *blocks, const float *scales,
                                 const void *activation, int rows) {
    float a[8];
    for (int j=0;j<8;j++) memcpy(a+j,(const unsigned char *)activation+292*j,sizeof(float));
    for (int r=0;r<rows;r++) {
        float value=0;
        for (int j=0;j<8;j++) {
            const float scale=scales[8*r+j]*a[j];
            value=fmaf(scale,(float)blocks[8*r+j],value);
        }
        restrict_out[r]=value;
    }
}
