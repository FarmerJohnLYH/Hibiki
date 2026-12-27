#pragma once
#ifdef __cplusplus
extern "C" {
#endif
struct ggml_threadpool;
void hibiki_bind(struct ggml_threadpool *pool, void *session);
void * hibiki_create(void);
void hibiki_release(void *session);
// One thread calls project after activation quantization. 1..4 contiguous
// columns, each 8 Q8_K blocks in, 120818 floats out. On 0 compute ALL columns
// on the CPU then call observe after the thread barrier, including warmup.
int hibiki_project(void *session,const void *weights,const void *activation,float *out,int columns);
void hibiki_observe(void *session,const float *cpu,int columns);
#ifdef __cplusplus
}
#endif
