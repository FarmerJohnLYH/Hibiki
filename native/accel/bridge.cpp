#include "bridge.h"
#include "finish.h"
#include "q6_vk.h"
#include "exact-argmax.h"
#include <algorithm>
#include <atomic>
#include <chrono>
#include <memory>
#include <vector>
#include <new>
#include <cstdio>
#include <cstdlib>
#include <cmath>
#include <cstring>

namespace {
constexpr int rows=120818;
using Clock=std::chrono::steady_clock;
std::atomic_flag in_use=ATOMIC_FLAG_INIT;
std::atomic<bool> unsupported{false};
bool enough_memory() {
    // Avoid allocating a second copy of the head on low-memory devices.
    FILE *in=std::fopen("/proc/meminfo","r");
    if(!in) return false;
    char line[192]; long total=0, available=0;
    while(std::fgets(line,sizeof(line),in)){
        if(std::sscanf(line,"MemTotal: %ld",&total)==1) continue;
        if(std::sscanf(line,"MemAvailable: %ld",&available)==1) break;
    }
    std::fclose(in);
    return total>=7L*1024*1024 && available>=2L*1024*1024;
}
// Widths differ in work and CPU speed. Never extrapolate a win from one
// width to another. Correctness failures disable the entire accelerator.
struct Trial {
    int step=0,slow=0;
    uint64_t used=0;
    double cpu[3]{},vk[3]{},budget=0;
};
constexpr int maxCols=4;
constexpr unsigned allWidths=(1u<<maxCols)-1;
std::atomic<unsigned> rejected{0};

struct Projection {
    const void *weights=nullptr;
    std::unique_ptr<HibikiQ6> gpu;
    std::vector<float> scales,probe;
    Trial trials[maxCols]{};
    int checking=0;
    bool disabled=false;
    Clock::time_point start;
    double elapsed() const {return std::chrono::duration<double>(Clock::now()-start).count();}
    int stop(){
        disabled=true;
        gpu.reset();
        std::vector<float>().swap(scales);
        std::vector<float>().swap(probe);
        return 0;
    }
    int reject(int cols) {
        const unsigned bit=1u<<(cols-1);
        if((rejected.fetch_or(bit)|bit)==allWidths) return stop();
        return 0;
    }
    int run(const void *w,const void *a,float *out,int cols){
        checking=0;
        if(disabled || cols<1 || cols>maxCols || (rejected.load()&(1u<<(cols-1)))) return 0;
        if(!gpu){
            if(!enough_memory()) return stop();
            gpu.reset(new HibikiQ6);
            if(!gpu->init(w,rows)){unsupported.store(true);return stop();}
            weights=w;
            scales.resize(rows*8);
            for(int i=0;i<rows*8;i++){
                __fp16 h;
                std::memcpy(&h,static_cast<const uint8_t*>(w)+210*i+208,2);
                scales[i]=h;
            }
        }
        if(w!=weights) return stop();
        Trial &t=trials[cols-1];
        if(t.step<4 && probe.size()<size_t(rows*cols)) {
            std::vector<float>(rows*cols).swap(probe);
        }
        start=Clock::now();
        const int32_t *blocks=gpu->project(a,cols);
        if(!blocks) return stop();
        float *target=t.step<4?probe.data():out;
        for(int c=0;c<cols;++c){
            const auto *input=static_cast<const uint8_t*>(a)+c*8*292;
            hibiki_finish(target+c*rows,blocks+c*rows*8,scales.data(),input,rows);
            if(!std::isfinite(target[c*rows+first_max(target+c*rows,rows)])) return stop();
        }
        const double cost=elapsed();
        if(t.step<4){
            checking=cols;
            if(t.step)t.vk[t.step-1]=cost;
            start=Clock::now();
            return 0;
        }
        if(cost>t.budget*1.25){if(++t.slow>=8)return reject(cols);}else t.slow=0;
        ++t.used;
        return 1;
    }
    void observe(const float *ref,int cols){
        if(disabled||!checking) return;
        const double cost=elapsed();
        if(cols!=checking || std::memcmp(ref,probe.data(),rows*cols*sizeof(float))!=0){
            unsupported.store(true);
            stop();return;
        }
        checking=0;
        Trial &t=trials[cols-1];
        if(t.step)t.cpu[t.step-1]=cost;
        if(++t.step==4){
            std::sort(t.cpu,t.cpu+3);std::sort(t.vk,t.vk+3);
            t.budget=t.cpu[1];
            if(!(t.vk[1]<0.8*t.budget)) reject(cols);
            for(int j=0;j<maxCols;j++)
                if(trials[j].step<4 && !(rejected.load()&(1u<<j))) return;
            std::vector<float>().swap(probe);
        }
    }
};
}
extern "C" void *hibiki_create(){
    // Set only by the offline adb replay harness. No user text, paths,
    // scores or device identifiers are printed. No force-enable option.
    const char *mode=std::getenv("HIBIKI_MT_BENCH");
    if(mode && std::strcmp(mode,"cpu")==0) return nullptr;
    if(unsupported.load()||rejected.load()==allWidths||in_use.test_and_set()) return nullptr;
    auto *p=new(std::nothrow) Projection;
    if(!p)in_use.clear();
    return p;
}
extern "C" void hibiki_release(void *p){
    if(!p)return;
    auto *session=static_cast<Projection*>(p);
    const char *mode=std::getenv("HIBIKI_MT_BENCH");
    if(mode && std::strcmp(mode,"stats")==0){
        for(int i=0;i<maxCols;i++){
            const Trial &t=session->trials[i];
            std::fprintf(stderr,"Vulkan cols=%d checks=%d accepted_calls=%llu CPU_ms=%.3f GPU_ms=%.3f\n",
                i+1,t.step,static_cast<unsigned long long>(t.used),t.budget*1e3,t.step==4?t.vk[1]*1e3:0.);
        }
    }
    delete session;
    in_use.clear();
}
extern "C" int hibiki_project(void *s,const void *w,const void *a,float *out,int cols){
    auto *p=static_cast<Projection*>(s);
    try{return p->run(w,a,out,cols);}catch(...){return p->stop();}
}
extern "C" void hibiki_observe(void *s,const float *cpu,int cols){
    static_cast<Projection*>(s)->observe(cpu,cols);
}
