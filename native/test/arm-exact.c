// Build together with the generated kernels so we can verify hardware dispatch.
#include <arm-exact.c>
#include <stdlib.h>

#define CHECK(fn, n, x, y) do { \
    float expected=0, actual=0; \
    neon_##fn(n,&expected,0,x,0,y,0,1); \
    fn(n,&actual,0,x,0,y,0,1); \
    if (memcmp(&expected,&actual,sizeof(float)) != 0) { \
        fprintf(stderr, #fn " mismatch on row %d: %a vs %a\n", row,expected,actual); \
        exit(1); \
    } \
} while (0)

static uint32_t state = 0x131;
static uint32_t next_u32(void) {
    state ^= state << 13;
    state ^= state >> 17;
    state ^= state << 5;
    return state;
}
static void fill(void *p, size_t count) {
    unsigned char *b = p;
    while (count--) *b++ = next_u32();
}
static uint16_t half_scale(void) {
    return next_u32() % 0x4800; // include zero and subnormals, skip infinities and NaNs
}

int main(int argc, char **argv) {
    if (argc!=2 || has_sdot!=atoi(argv[1])) return 2;
    enum { rows = 2048, max_blocks = 32 };
    block_q4_K x4[max_blocks];
    block_q6_K x6[max_blocks];
    block_q8_K y[max_blocks];
    block_q8_0 x8[max_blocks*8], y8[max_blocks*8];
    for (int row=0; row<rows; row++) {
        const int blocks=1+row%max_blocks;
        for (int i=0; i<blocks; i++) {
            fill(&x4[i],sizeof(x4[i]));
            fill(&x6[i],sizeof(x6[i]));
            x4[i].d=half_scale();
            x4[i].dmin=half_scale();
            x6[i].d=half_scale();
            y[i].d=next_u32()*0x1p-32f;
            fill(y[i].qs,sizeof(y[i].qs));
            for (int j=0; j<QK_K/16; j++) {
                int sum=0;
                for (int k=0; k<16; k++) sum+=y[i].qs[16*j+k];
                y[i].bsums[j]=sum;
            }
        }
        const int count=blocks*8-(row/max_blocks)%8; // also exercise odd and single-block tails
        for (int i=0; i<count; i++) {
            fill(x8[i].qs,sizeof(x8[i].qs));
            fill(y8[i].qs,sizeof(y8[i].qs));
            x8[i].d=half_scale();
            y8[i].d=half_scale();
        }
        CHECK(ggml_vec_dot_q4_K_q8_K, blocks*QK_K, x4, y);
        CHECK(ggml_vec_dot_q6_K_q8_K, blocks*QK_K, x6, y);
        CHECK(ggml_vec_dot_q8_0_q8_0, count*QK8_0, x8, y8);
    }
    printf("ASIMDDP=%d, %d ARM rows bit-exact (Q4_K, Q6_K, Q8_0)\n",has_sdot,3*rows);
    return 0;
}
