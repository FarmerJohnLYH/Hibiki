// Consume actual SPIR-V integer results; use ARM64 FMADD with original scale order.
#include <arm-exact.c>
#include "../accel/finish.h"
#include <stdlib.h>

int main(int argc,char **argv){
    if(argc!=3||!has_sdot)return 2;
    const int rows=120818,blocks=8*rows;
    FILE *gguf=fopen(argv[1],"rb");
    FILE *in=fopen(argv[2],"rb");
    block_q6_K *weights=malloc(blocks*sizeof(block_q6_K));
    float *scales=malloc(blocks*sizeof(float));
    int32_t *partial=malloc(blocks*sizeof(int32_t));
    float *out=malloc(rows*sizeof(float));
    block_q8_K activation[8];
    if(!gguf||!in||!weights||!scales||!partial||!out||
       fseek(gguf,5098752,SEEK_SET)||fread(weights,sizeof(block_q6_K),blocks,gguf)!=blocks)return 2;
    for(int k=0;k<blocks;k++)scales[k]=GGML_CPU_FP16_TO_FP32(weights[k].d);
    for(int t=0;t<11;t++){
        if(fread(activation,sizeof(block_q8_K),8,in)!=8 ||
           fread(partial,sizeof(int32_t),blocks,in)!=blocks)return 2;
        hibiki_finish(out,partial,scales,activation,rows);
        for(int i=0;i<rows;i++){
            float ref;
            ggml_vec_dot_q6_K_q8_K(2048,&ref,0,weights+8*i,0,activation,0,1);
            if(memcmp(out+i,&ref,sizeof(float))){
                fprintf(stderr,"mismatch %d %d %a %a\n",t,i,out[i],ref);return 1;
            }
        }
    }
    if(fgetc(in)!=EOF)return 2;
    printf("PASS: %d ARM logits matched bitwise after Vulkan + CPU reduction\n",11*rows);
    return 0;
}
