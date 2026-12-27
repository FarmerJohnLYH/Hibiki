// Standalone verification only. Fixed offset belongs to the SHA-256 pinned GGUF.
#include "q6_vk.h"
#include <chrono>
#include <cstdio>
#include <cstring>
#include <random>
#include <vector>

static int32_t reference(const uint8_t *w, const int8_t *a) {
    // Use the NEON reference's two terms: unsigned dot product and zero correction.
    auto *scales=reinterpret_cast<const int8_t *>(w+192);
    int32_t positive=0, correction=0;
    for(int i=0; i<256; ++i) {
        int lo=w[64*(i/128)+i%64] >> (4*((i/64)%2));
        int hi=w[128+32*(i/128)+i%32] >> (2*((i/32)%4));
        int x=(lo&15)+((hi&3)<<4);
        positive+=x*scales[i/16]*a[i+4];
    }
    for(int i=0;i<16;++i) {
        int16_t sum=0;
        std::memcpy(&sum,a+260+i*2,2);
        correction+=scales[i]*sum;
    }
    return positive-32*correction;
}

int main(int argc,char **argv) {
    if(argc<2||argc>3) return 2;
    constexpr uint32_t rows=120818;
    constexpr size_t blocks=rows*8;
    std::vector<uint8_t> weights(blocks*210);
    auto *f=std::fopen(argv[1],"rb");
    if(!f || std::fseek(f,5098752,SEEK_SET)!=0 ||
       std::fread(weights.data(),1,weights.size(),f)!=weights.size()) return 2;
    std::fclose(f);
    HibikiQ6 vk;
    if(!vk.init(weights.data(),rows)) { std::puts("Unsupported Vulkan device or initialization error");return 77; }
    std::printf("Vulkan device %s\n",vk.deviceName());
    std::mt19937 rng(133);
    int8_t activation[4][8][292]{};
    if (vk.project(activation,0) || vk.project(activation,5) || vk.project(nullptr)) return 1;
    int t=0;
    for(int cols : {1,4,2,3,1}) {
        for(int c=0;c<cols;++c,++t) for(auto &v:activation[c]) {
            for(int i=0;i<16;++i) {
                int16_t sum=0;
                for(int j=0;j<16;++j) {
                    int8_t value=t==0?0:t==1?-128:t==2?127:static_cast<int8_t>(rng());
                    v[4+i*16+j]=value;
                    sum+=value;
                }
                std::memcpy(v+260+i*2,&sum,2);
            }
            float d=(static_cast<int>(rng()%65536)-32768)*1.0e-6f;
            std::memcpy(v,&d,sizeof(d));
        }
        auto start=std::chrono::steady_clock::now();
        auto output=vk.project(activation,cols);
        if(!output){std::puts("Vulkan execution failed");return 1;}
        auto end=std::chrono::steady_clock::now();
        for(int c=0;c<cols;++c) {
            auto out=output+c*blocks;
            for(size_t i=0; i<blocks; ++i) {
                int expected=reference(weights.data()+210*i,activation[c][i%8]);
                if(out[i]!=expected) {
                    std::fprintf(stderr,"column %d block %zu: %d vs %d\n",c,i,out[i],expected);return 1;
                }
            }
            if(argc==3){
                FILE *file=std::fopen(argv[2],t-cols+c?"ab":"wb");
                if(!file||std::fwrite(activation[c],1,sizeof(activation[c]),file)!=sizeof(activation[c])||
                    std::fwrite(out,sizeof(int32_t),blocks,file)!=blocks||std::fclose(file))return 2;
            }
        }
        std::printf("%d columns: %zu matching blocks, dispatch/fence %.3f ms\n",cols,blocks*cols,
            std::chrono::duration<double,std::milli>(end-start).count());
        std::fflush(stdout);
    }
}
