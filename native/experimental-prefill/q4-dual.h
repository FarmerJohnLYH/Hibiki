#pragma once

// Include after the generated arm-exact.c kernels, with ARMv8-A baseline.
// Licensed as llama.cpp's ggml/src/ggml-cpu/arch/arm/quants.c (../LLAMA-MIT.txt).
// The integer dot products share one unpack of x across two independent columns.
// 256*128*15*63 = 30,965,760 bounds every sum within int32. The two FP32
// lanes retain the exact subtract/add FMA sequence of 1.3.2, block by block.
#include <arm_neon.h>

static inline float32x2_t hibiki_reduce_pair(int32x4_t a, int32x4_t b) {
    const int32x4_t pairs = vpaddq_s32(a, b);
    return vcvt_f32_s32(vpadd_s32(vget_low_s32(pairs),vget_high_s32(pairs)));
}

static inline int32x4_t hibiki_min_dot(const int16_t *bsums, int16x8_t mins) {
    const int16x8_t sums = vpaddq_s16(vld1q_s16(bsums), vld1q_s16(bsums + 8));
    return vmlal_high_s16(vmull_s16(vget_low_s16(sums),vget_low_s16(mins)), sums, mins);
}

__attribute__((target("dotprod"),always_inline))
static inline int32x4_t hibiki_q4_dot32(int8x16_t a, int8x16_t b, const int8_t *y) {
    return vdotq_s32(vdotq_s32(vdupq_n_s32(0),a,vld1q_s8(y)),b,vld1q_s8(y+16));
}

__attribute__((target("dotprod"),noinline))
static void hibiki_sdot_q4_dual(int n, float *out, const block_q4_K *x,
                                const block_q8_K *y0, const block_q8_K *y1) {
    float32x2_t sum = vdup_n_f32(0.f);
    const uint8x16_t mask = vdupq_n_u8(15);
    for (int i=0; i<n/QK_K; ++i) {
        // First eight bytes encode four scales and minima, plus high bits
        // for the last four. Read exactly 12 bytes without type punning.
        uint32_t tail;
        memcpy(&tail, x[i].scales+8, sizeof(tail));
        const uint8x8_t packed = vld1_u8(x[i].scales);
        const uint8x8_t halves = vreinterpret_u8_u32((uint32x2_t){tail,tail>>4});
        const uint8x8_t first = vand_u8(packed,vdup_n_u8(63));
        const uint8x8_t last = vorr_u8(vand_u8(halves,vdup_n_u8(15)),
                                       vand_u8(vshr_n_u8(packed,2),vdup_n_u8(48)));
        const uint32x2x2_t split = vzip_u32(vreinterpret_u32_u8(first),vreinterpret_u32_u8(last));
        const int16x8_t scales = vreinterpretq_s16_u16(vmovl_u8(vreinterpret_u8_u32(split.val[0])));
        const int16x8_t mins = vreinterpretq_s16_u16(vmovl_u8(vreinterpret_u8_u32(split.val[1])));
        const int32x4_t s0 = vmovl_s16(vget_low_s16(scales));
        const int32x4_t s1 = vmovl_high_s16(scales);
        int32x4_t a0=vdupq_n_s32(0), a1=a0, b0=a0, b1=a0;
        // Widen scales once and use MLA by lane, avoiding eight scalar DUPs.
#define HIBIKI_PAIR(j,sc,lane) do { \
    const uint8x16_t x0 = vld1q_u8(x[i].qs+32*(j)); \
    const uint8x16_t x1 = vld1q_u8(x[i].qs+32*(j)+16); \
    const int8x16_t lo0 = vreinterpretq_s8_u8(vandq_u8(x0,mask)); \
    const int8x16_t lo1 = vreinterpretq_s8_u8(vandq_u8(x1,mask)); \
    const int8x16_t hi0 = vreinterpretq_s8_u8(vshrq_n_u8(x0,4)); \
    const int8x16_t hi1 = vreinterpretq_s8_u8(vshrq_n_u8(x1,4)); \
    a0 = vmlaq_laneq_s32(a0,hibiki_q4_dot32(lo0,lo1,y0[i].qs+64*(j)),sc,lane); \
    b0 = vmlaq_laneq_s32(b0,hibiki_q4_dot32(lo0,lo1,y1[i].qs+64*(j)),sc,lane); \
    a1 = vmlaq_laneq_s32(a1,hibiki_q4_dot32(hi0,hi1,y0[i].qs+64*(j)+32),sc,lane+1); \
    b1 = vmlaq_laneq_s32(b1,hibiki_q4_dot32(hi0,hi1,y1[i].qs+64*(j)+32),sc,lane+1); \
} while(0)
        HIBIKI_PAIR(0,s0,0);
        HIBIKI_PAIR(1,s0,2);
        HIBIKI_PAIR(2,s1,0);
        HIBIKI_PAIR(3,s1,2);
#undef HIBIKI_PAIR
        const float32x2_t ds = {y0[i].d, y1[i].d};
        const float32x2_t offset = hibiki_reduce_pair(hibiki_min_dot(y0[i].bsums,mins),
                                                      hibiki_min_dot(y1[i].bsums,mins));
        const float32x2_t dot = hibiki_reduce_pair(vaddq_s32(a0,a1),vaddq_s32(b0,b1));
        sum = vfms_f32(sum, vmul_n_f32(ds,GGML_CPU_FP16_TO_FP32(x[i].dmin)), offset);
        sum = vfma_f32(sum, vmul_n_f32(ds,GGML_CPU_FP16_TO_FP32(x[i].d)), dot);
    }
    vst1_f32(out,sum);
}

void hibiki_q4_dual(int n,float out[2],const void *vx,const void *vy0,const void *vy1);
void hibiki_q4_dual(int n,float out[2],const void *vx,const void *vy0,const void *vy1) {
    assert(n>0 && n%QK_K==0);
    if (has_sdot) {
        hibiki_sdot_q4_dual(n,out,vx,vy0,vy1);
    } else {
        neon_ggml_vec_dot_q4_K_q8_K(n,out,0,vx,0,vy0,0,1);
        neon_ggml_vec_dot_q4_K_q8_K(n,out+1,0,vx,0,vy1,0,1);
    }
}

// Q6's zero point can be subtracted directly, before SDOT. For each group
// of 16 weights this gives sum((q-32)*y)*scale, equal to the old separate
// correction using bsums. The maximum magnitude is 256*32*128*128.
__attribute__((target("dotprod"),noinline))
static void hibiki_sdot_q6_dual(int n, float *out, const block_q6_K *x,
                                const block_q8_K *y0, const block_q8_K *y1) {
    float32x2_t sum = vdup_n_f32(0.f);
    const int32x4_t zero = vdupq_n_s32(0);
    const uint8x16_t mask = vdupq_n_u8(0x3f);
    const int8x16_t bias = vdupq_n_s8(32);
    for (int i=0; i<n/QK_K; ++i) {
        int32x4_t a0=zero, a1=zero, b0=zero, b1=zero;
        // Each 128-element half has 2 bitplanes in qh and 4 low bits in ql.
        for (int j=0; j<2; ++j) {
            const int16x8_t scales = vmovl_s8(vld1_s8(x[i].scales+8*j));
            const int32x4_t sl = vmovl_s16(vget_low_s16(scales));
            const int32x4_t sh = vmovl_high_s16(scales);
            const uint8x16_t h0 = vld1q_u8(x[i].qh+32*j);
            const uint8x16_t h1 = vld1q_u8(x[i].qh+32*j+16);
#define HIBIKI_Q6_PAIR(k,high) do { \
    const uint8x16_t low = vld1q_u8(x[i].ql+64*j+16*(k)); \
    const uint8x16_t packed = vsliq_n_u8(low,high,4); \
    const uint8x16_t other = vsriq_n_u8(vandq_u8(high,mask),low,4); \
    const int8x16_t lo = vsubq_s8(vreinterpretq_s8_u8(vandq_u8(packed,mask)),bias); \
    const int8x16_t hi = vsubq_s8(vreinterpretq_s8_u8(other),bias); \
    const int start = 128*j+16*(k); \
    a0 = vmlaq_laneq_s32(a0,vdotq_s32(zero,lo,vld1q_s8(y0[i].qs+start)),sl,k); \
    b0 = vmlaq_laneq_s32(b0,vdotq_s32(zero,lo,vld1q_s8(y1[i].qs+start)),sl,k); \
    a1 = vmlaq_laneq_s32(a1,vdotq_s32(zero,hi,vld1q_s8(y0[i].qs+start+64)),sh,k); \
    b1 = vmlaq_laneq_s32(b1,vdotq_s32(zero,hi,vld1q_s8(y1[i].qs+start+64)),sh,k); \
} while(0)
            HIBIKI_Q6_PAIR(0,h0);
            HIBIKI_Q6_PAIR(1,h1);
            HIBIKI_Q6_PAIR(2,vshrq_n_u8(h0,2));
            HIBIKI_Q6_PAIR(3,vshrq_n_u8(h1,2));
#undef HIBIKI_Q6_PAIR
        }
        const float32x2_t ds = {y0[i].d, y1[i].d};
        const float32x2_t dot = hibiki_reduce_pair(vaddq_s32(a0,a1),vaddq_s32(b0,b1));
        sum = vfma_f32(sum, vmul_n_f32(ds,GGML_CPU_FP16_TO_FP32(x[i].d)), dot);
    }
    vst1_f32(out,sum);
}

void hibiki_q6_dual(int n,float out[2],const void *vx,const void *vy0,const void *vy1);
void hibiki_q6_dual(int n,float out[2],const void *vx,const void *vy0,const void *vy1) {
    assert(n>0 && n%QK_K==0);
    if (has_sdot) {
        hibiki_sdot_q6_dual(n,out,vx,vy0,vy1);
    } else {
        neon_ggml_vec_dot_q6_K_q8_K(n,out,0,vx,0,vy0,0,1);
        neon_ggml_vec_dot_q6_K_q8_K(n,out+1,0,vx,0,vy1,0,1);
    }
}

// Preserve NEON's pair grouping for Q8_0 and the two independent FP32
// accumulation chains per output. X's permutation is reused by both SDOTs.
__attribute__((target("dotprod"),always_inline))
static inline int8x16_t hibiki_q8_lane_order(const int8_t *p) {
    const uint8x16_t order={0,1,8,9,2,3,10,11,4,5,12,13,6,7,14,15};
    return vqtbl1q_s8(vld1q_s8(p),order);
}

__attribute__((target("dotprod"),always_inline))
static inline float32x4_t hibiki_q8_mac(float32x4_t sum, int8x16_t lo, int8x16_t hi,
                                       float scale, const block_q8_0 *y) {
    int32x4_t dot = vdotq_s32(vdupq_n_s32(0), lo, hibiki_q8_lane_order(y->qs));
    dot = vdotq_s32(dot, hi, hibiki_q8_lane_order(y->qs+16));
    return vfmaq_n_f32(sum,vcvtq_f32_s32(dot),scale*GGML_CPU_FP16_TO_FP32(y->d));
}

__attribute__((target("dotprod"),noinline))
static void hibiki_sdot_q8_dual(int n,float *out,const block_q8_0 *x,
                                const block_q8_0 *y0,const block_q8_0 *y1) {
    const int blocks=n/QK8_0;
    float32x4_t a[2]={vdupq_n_f32(0.f),vdupq_n_f32(0.f)};
    float32x4_t b[2]={vdupq_n_f32(0.f),vdupq_n_f32(0.f)};
    int i=0;
    for (; i+1<blocks; i+=2) {
#pragma clang loop unroll(full)
        for (int k=0; k<2; ++k) {
            const int8x16_t lo=hibiki_q8_lane_order(x[i+k].qs);
            const int8x16_t hi=hibiki_q8_lane_order(x[i+k].qs+16);
            const float dx=GGML_CPU_FP16_TO_FP32(x[i+k].d);
            a[k]=hibiki_q8_mac(a[k],lo,hi,dx,y0+i+k);
            b[k]=hibiki_q8_mac(b[k],lo,hi,dx,y1+i+k);
        }
    }
    float sa=vaddvq_f32(a[0])+vaddvq_f32(a[1]);
    float sb=vaddvq_f32(b[0])+vaddvq_f32(b[1]);
    if (i<blocks) {
        // 1.3.2 sums the final odd block as one integer before the FMA.
        const int8x16_t lo=vld1q_s8(x[i].qs);
        const int8x16_t hi=vld1q_s8(x[i].qs+16);
        const float dx=GGML_CPU_FP16_TO_FP32(x[i].d);
        sa += vaddvq_s32(hibiki_q4_dot32(lo,hi,y0[i].qs))*(dx*GGML_CPU_FP16_TO_FP32(y0[i].d));
        sb += vaddvq_s32(hibiki_q4_dot32(lo,hi,y1[i].qs))*(dx*GGML_CPU_FP16_TO_FP32(y1[i].d));
    }
    out[0]=sa;
    out[1]=sb;
}

void hibiki_q8_dual(int n,float out[2],const void *vx,const void *vy0,const void *vy1);
void hibiki_q8_dual(int n,float out[2],const void *vx,const void *vy0,const void *vy1) {
    assert(n>0 && n%QK8_0==0);
    if (has_sdot) {
        hibiki_sdot_q8_dual(n,out,vx,vy0,vy1);
    } else {
        neon_ggml_vec_dot_q8_0_q8_0(n,out,0,vx,0,vy0,0,1);
        neon_ggml_vec_dot_q8_0_q8_0(n,out+1,0,vx,0,vy1,0,1);
    }
}

// Four independent columns. Pairwise integer reduction leaves lane k holding
// the exact integer sum for column k. Carry only FP32 across QK_K blocks.
static inline float32x4_t hibiki_reduce_four(int32x4_t a,int32x4_t b,int32x4_t c,int32x4_t d) {
    return vcvtq_f32_s32(vpaddq_s32(vpaddq_s32(a,b),vpaddq_s32(c,d)));
}

__attribute__((target("dotprod"),noinline))
static void hibiki_sdot_q4_quad(int n,float *out,const block_q4_K *x,
                                const block_q8_K *y0,const block_q8_K *y1,
                                const block_q8_K *y2,const block_q8_K *y3) {
    float32x4_t sum=vdupq_n_f32(0.f);
    const uint8x16_t mask=vdupq_n_u8(15);
    for (int i=0; i<n/QK_K; ++i) {
        uint32_t tail;
        memcpy(&tail, x[i].scales+8, sizeof(tail));
        const uint8x8_t packed = vld1_u8(x[i].scales);
        const uint8x8_t halves = vreinterpret_u8_u32((uint32x2_t){tail,tail>>4});
        const uint8x8_t first = vand_u8(packed,vdup_n_u8(63));
        const uint8x8_t last = vorr_u8(vand_u8(halves,vdup_n_u8(15)),
                                       vand_u8(vshr_n_u8(packed,2),vdup_n_u8(48)));
        const uint32x2x2_t split = vzip_u32(vreinterpret_u32_u8(first),vreinterpret_u32_u8(last));
        const int16x8_t scales = vreinterpretq_s16_u16(vmovl_u8(vreinterpret_u8_u32(split.val[0])));
        const int16x8_t mins = vreinterpretq_s16_u16(vmovl_u8(vreinterpret_u8_u32(split.val[1])));
        const int32x4_t s0 = vmovl_s16(vget_low_s16(scales));
        const int32x4_t s1 = vmovl_high_s16(scales);
        int32x4_t a=vdupq_n_s32(0), b=a, c=a, d=a;
#define HIBIKI_Q4_FOUR_MAC(p,q,j,sc,lane) do { \
    a=vmlaq_laneq_s32(a,hibiki_q4_dot32(p,q,y0[i].qs+(j)),sc,lane); \
    b=vmlaq_laneq_s32(b,hibiki_q4_dot32(p,q,y1[i].qs+(j)),sc,lane); \
    c=vmlaq_laneq_s32(c,hibiki_q4_dot32(p,q,y2[i].qs+(j)),sc,lane); \
    d=vmlaq_laneq_s32(d,hibiki_q4_dot32(p,q,y3[i].qs+(j)),sc,lane); \
} while(0)
#define HIBIKI_Q4_FOUR_PAIR(j,sc,lane) do { \
    const uint8x16_t x0 = vld1q_u8(x[i].qs+32*(j)); \
    const uint8x16_t x1 = vld1q_u8(x[i].qs+32*(j)+16); \
    const int8x16_t lo0 = vreinterpretq_s8_u8(vandq_u8(x0,mask)); \
    const int8x16_t lo1 = vreinterpretq_s8_u8(vandq_u8(x1,mask)); \
    const int8x16_t hi0 = vreinterpretq_s8_u8(vshrq_n_u8(x0,4)); \
    const int8x16_t hi1 = vreinterpretq_s8_u8(vshrq_n_u8(x1,4)); \
    HIBIKI_Q4_FOUR_MAC(lo0,lo1,64*(j),sc,lane); \
    HIBIKI_Q4_FOUR_MAC(hi0,hi1,64*(j)+32,sc,lane+1); \
} while(0)
        HIBIKI_Q4_FOUR_PAIR(0,s0,0);
        HIBIKI_Q4_FOUR_PAIR(1,s0,2);
        HIBIKI_Q4_FOUR_PAIR(2,s1,0);
        HIBIKI_Q4_FOUR_PAIR(3,s1,2);
#undef HIBIKI_Q4_FOUR_PAIR
#undef HIBIKI_Q4_FOUR_MAC
        const float32x4_t ds={y0[i].d,y1[i].d,y2[i].d,y3[i].d};
        const float32x4_t offset=hibiki_reduce_four(
            hibiki_min_dot(y0[i].bsums,mins),hibiki_min_dot(y1[i].bsums,mins),
            hibiki_min_dot(y2[i].bsums,mins),hibiki_min_dot(y3[i].bsums,mins));
        sum=vfmsq_f32(sum,vmulq_n_f32(ds,GGML_CPU_FP16_TO_FP32(x[i].dmin)),offset);
        sum=vfmaq_f32(sum,vmulq_n_f32(ds,GGML_CPU_FP16_TO_FP32(x[i].d)),hibiki_reduce_four(a,b,c,d));
    }
    vst1q_f32(out,sum);
}

__attribute__((target("dotprod"),noinline))
static void hibiki_sdot_q6_quad(int n,float *out,const block_q6_K *x,
                                const block_q8_K *y0,const block_q8_K *y1,
                                const block_q8_K *y2,const block_q8_K *y3) {
    float32x4_t sum=vdupq_n_f32(0.f);
    const int32x4_t zero=vdupq_n_s32(0);
    const uint8x16_t mask=vdupq_n_u8(0x3f);
    const int8x16_t bias=vdupq_n_s8(32);
    for (int i=0; i<n/QK_K; ++i) {
        int32x4_t a=zero,b=zero,c=zero,d=zero;
        for (int j=0; j<2; ++j) {
            const int16x8_t scales=vmovl_s8(vld1_s8(x[i].scales+8*j));
            const int32x4_t sl=vmovl_s16(vget_low_s16(scales));
            const int32x4_t sh=vmovl_high_s16(scales);
            const uint8x16_t h0=vld1q_u8(x[i].qh+32*j);
            const uint8x16_t h1=vld1q_u8(x[i].qh+32*j+16);
#define HIBIKI_Q6_FOUR_MAC(p,off,sc,k) do { \
    a=vmlaq_laneq_s32(a,vdotq_s32(zero,p,vld1q_s8(y0[i].qs+(off))),sc,k); \
    b=vmlaq_laneq_s32(b,vdotq_s32(zero,p,vld1q_s8(y1[i].qs+(off))),sc,k); \
    c=vmlaq_laneq_s32(c,vdotq_s32(zero,p,vld1q_s8(y2[i].qs+(off))),sc,k); \
    d=vmlaq_laneq_s32(d,vdotq_s32(zero,p,vld1q_s8(y3[i].qs+(off))),sc,k); \
} while(0)
#define HIBIKI_Q6_FOUR_PAIR(k,high) do { \
    const uint8x16_t low = vld1q_u8(x[i].ql+64*j+16*(k)); \
    const uint8x16_t packed = vsliq_n_u8(low,high,4); \
    const uint8x16_t other = vsriq_n_u8(vandq_u8(high,mask),low,4); \
    const int8x16_t lo = vsubq_s8(vreinterpretq_s8_u8(vandq_u8(packed,mask)),bias); \
    const int8x16_t hi = vsubq_s8(vreinterpretq_s8_u8(other),bias); \
    const int start = 128*j+16*(k); \
    HIBIKI_Q6_FOUR_MAC(lo,start,sl,k); \
    HIBIKI_Q6_FOUR_MAC(hi,start+64,sh,k); \
} while(0)
            HIBIKI_Q6_FOUR_PAIR(0,h0);
            HIBIKI_Q6_FOUR_PAIR(1,h1);
            HIBIKI_Q6_FOUR_PAIR(2,vshrq_n_u8(h0,2));
            HIBIKI_Q6_FOUR_PAIR(3,vshrq_n_u8(h1,2));
#undef HIBIKI_Q6_FOUR_PAIR
#undef HIBIKI_Q6_FOUR_MAC
        }
        const float32x4_t ds={y0[i].d,y1[i].d,y2[i].d,y3[i].d};
        sum=vfmaq_f32(sum,vmulq_n_f32(ds,GGML_CPU_FP16_TO_FP32(x[i].d)),hibiki_reduce_four(a,b,c,d));
    }
    vst1q_f32(out,sum);
}

#define HIBIKI_QUAD(name,sdot,dual) \
    void name(int n,float out[4],const void *vx,const void *vy0,const void *vy1, \
              const void *vy2,const void *vy3); \
    void name(int n,float out[4],const void *vx,const void *vy0,const void *vy1, \
              const void *vy2,const void *vy3) { \
        assert(n>0 && n%QK_K==0); \
        if (has_sdot) sdot(n,out,vx,vy0,vy1,vy2,vy3); \
        else { dual(n,out,vx,vy0,vy1); dual(n,out+2,vx,vy2,vy3); } \
    }
HIBIKI_QUAD(hibiki_q4_quad,hibiki_sdot_q4_quad,hibiki_q4_dual)
HIBIKI_QUAD(hibiki_q6_quad,hibiki_sdot_q6_quad,hibiki_q6_dual)
#undef HIBIKI_QUAD
