#include <arm-exact.c>
#include "q4-dual.h"
#include <stdlib.h>

static uint32_t seed=0xabcdef13u;
static uint32_t random_word(void) {
    seed^=seed<<13; seed^=seed>>17; seed^=seed<<5;
    return seed;
}

static void fill(void *dst,size_t n) {
    uint8_t *p=dst;
    while (n--) *p++=random_word();
}

static void activation(block_q8_K *p,int style) {
    p->d = (int32_t) random_word() * 0x1p-30f;
    if (style == 0) p->d=-0.f;
    if (style == 1) p->d=0x1p-125f;
    if (style == 2) memset(p->qs,-128,sizeof(p->qs));
    else if (style == 3) memset(p->qs,127,sizeof(p->qs));
    else fill(p->qs,sizeof(p->qs));
    for (int j=0; j<QK_K/16; ++j) {
        int sum=0;
        for (int k=0; k<16; ++k) sum+=p->qs[16*j+k];
        p->bsums[j]=sum;
    }
}

int main(int argc, char **argv) {
    if (argc!=2 || has_sdot!=atoi(argv[1])) return 2;
    enum {N=4096};
    block_q4_K x[32];
    block_q6_K z[32];
    block_q8_0 x8[256],y8[2][256];
    block_q8_K y[4][32];
    for (int row=0; row<N; ++row) {
        int blocks = row%4==0?8 : row%4==1?24 : (row/4)%32+1;
        for (int i=0; i<blocks; ++i) {
            if (row%64==2) memset(x+i,255,sizeof(x[i]));
            else fill(x+i,sizeof(x[i]));
            if (row%64==2) memset(z+i,255,sizeof(z[i]));
            else fill(z+i,sizeof(z[i]));
            z[i].d=random_word()%0x7c00;
            x[i].d=random_word()%0x7c00;
            x[i].dmin=random_word()%0x7c00;
            activation(y[0]+i,row%64);
            activation(y[1]+i,(row+1)%64);
            activation(y[2]+i,(row+2)%64);
            activation(y[3]+i,(row+3)%64);
        }
        const int n=blocks*QK_K;
        float actual[2];
        hibiki_q4_dual(n,actual,x,y[0],y[1]);
        for (int j=0; j<2; ++j) {
            float ref, fallback;
            ggml_vec_dot_q4_K_q8_K(n,&ref,0,x,0,y[j],0,1);
            neon_ggml_vec_dot_q4_K_q8_K(n,&fallback,0,x,0,y[j],0,1);
            if (memcmp(&actual[j],&ref,4) || memcmp(&actual[j],&fallback,4)) {
                fprintf(stderr,"mismatch row=%d n=%d j=%d got=%a ref=%a fallback=%a\n",
                        row,n,j,actual[j],ref,fallback);
                return 1;
            }
        }
        hibiki_q6_dual(n,actual,z,y[0],y[1]);
        for (int j=0; j<2; ++j) {
            float ref, fallback;
            ggml_vec_dot_q6_K_q8_K(n,&ref,0,z,0,y[j],0,1);
            neon_ggml_vec_dot_q6_K_q8_K(n,&fallback,0,z,0,y[j],0,1);
            if (memcmp(&actual[j],&ref,4) || memcmp(&actual[j],&fallback,4)) {
                fprintf(stderr,"Q6 mismatch row=%d n=%d j=%d got=%a ref=%a fallback=%a\n",
                        row,n,j,actual[j],ref,fallback);
                return 1;
            }
        }
        float quad[4];
        hibiki_q4_quad(n,quad,x,y[0],y[1],y[2],y[3]);
        for (int j=0; j<4; ++j) {
            float ref, fallback;
            ggml_vec_dot_q4_K_q8_K(n,&ref,0,x,0,y[j],0,1);
            neon_ggml_vec_dot_q4_K_q8_K(n,&fallback,0,x,0,y[j],0,1);
            if (memcmp(&quad[j],&ref,4) || memcmp(&quad[j],&fallback,4)) {
                fprintf(stderr,"Q4 quad mismatch row=%d n=%d j=%d got=%a ref=%a fallback=%a\n",
                        row,n,j,quad[j],ref,fallback);
                return 1;
            }
        }
        hibiki_q6_quad(n,quad,z,y[0],y[1],y[2],y[3]);
        for (int j=0; j<4; ++j) {
            float ref, fallback;
            ggml_vec_dot_q6_K_q8_K(n,&ref,0,z,0,y[j],0,1);
            neon_ggml_vec_dot_q6_K_q8_K(n,&fallback,0,z,0,y[j],0,1);
            if (memcmp(&quad[j],&ref,4) || memcmp(&quad[j],&fallback,4)) {
                fprintf(stderr,"Q6 quad mismatch row=%d n=%d j=%d got=%a ref=%a fallback=%a\n",
                        row,n,j,quad[j],ref,fallback);
                return 1;
            }
        }
        const int count = row%4<2 ? n/QK8_0 : 1+(row/4)%256;
        for (int i=0;i<count;++i) {
            block_q8_0 *items[3]={x8+i,y8[0]+i,y8[1]+i};
            for (int p=0;p<3;++p) {
                if (row%64==2) memset(items[p]->qs,-128,QK8_0);
                else fill(items[p]->qs,QK8_0);
                items[p]->d=(random_word()%0x7c00)|(random_word()&0x8000);
            }
        }
        hibiki_q8_dual(count*QK8_0,actual,x8,y8[0],y8[1]);
        for (int j=0;j<2;++j) {
            float ref, fallback;
            ggml_vec_dot_q8_0_q8_0(count*QK8_0,&ref,0,x8,0,y8[j],0,1);
            neon_ggml_vec_dot_q8_0_q8_0(count*QK8_0,&fallback,0,x8,0,y8[j],0,1);
            if (memcmp(&actual[j],&ref,4) || memcmp(&actual[j],&fallback,4)) {
                fprintf(stderr,"Q8 mismatch row=%d blocks=%d j=%d got=%a ref=%a fallback=%a\n",
                        row,count,j,actual[j],ref,fallback);
                return 1;
            }
        }
    }
    printf("ASIMDDP=%d Q4_K & Q6_K quad: %d float outputs bitwise equal to single and NEON kernels\n",has_sdot,8*N);
    printf("ASIMDDP=%d Q4_K, Q6_K & Q8_0 dual: %d float outputs bitwise equal to single and NEON kernels\n",
            has_sdot,6*N);
}
