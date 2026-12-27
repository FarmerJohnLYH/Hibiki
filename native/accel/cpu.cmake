if(NOT (ANDROID AND ANDROID_ABI STREQUAL "arm64-v8a"))
    return()
endif()
set(root "${CMAKE_CURRENT_LIST_DIR}/..")
set(cpu "${LLAMA_SRC}/ggml/src/ggml-cpu/ggml-cpu.c")
file(SHA256 "${cpu}" check)
if(NOT check STREQUAL "27f9516458bd4beaa24945709fd07dbc26c62245cb3245b4dae419f2caa00673")
    message(FATAL_ERROR "Inspect upstream scheduler before applying CPU/Vulkan dispatch")
endif()
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${cpu}")
file(READ "${cpu}" code)
string(REPLACE "// Threadpool def" [=[
#include "bridge.h"
extern int hibiki_has_dot(void);
extern void hibiki_q4_quad(int,float *,const void *,const void *,const void *,const void *,const void *);
extern void hibiki_q6_quad(int,float *,const void *,const void *,const void *,const void *,const void *);
extern void hibiki_q4_dual(int,float *,const void *,const void *,const void *);
extern void hibiki_q8_dual(int,float *,const void *,const void *,const void *);
extern void hibiki_q6_dual(int,float *,const void *,const void *,const void *);
]=] code "${code}")
string(REPLACE "struct ggml_threadpool {" "struct ggml_threadpool { void * hibiki; int gpu_done, hibiki_builtin;" code "${code}")
string(REPLACE "threadpool->n_graph          = 0;" "threadpool->hibiki_builtin = 0; threadpool->hibiki = NULL; threadpool->n_graph = 0;" code "${code}")
string(APPEND code "\nvoid hibiki_bind(struct ggml_threadpool *pool, void *session) { pool->hibiki=session; pool->hibiki_builtin=1; }\n")
# Pair adjacent columns only within one ggml tile. Tail columns use upstream.
string(REPLACE "//for (int64_t ir0 = iir0; ir0 < iir0 + blck_0 && ir0 < ir0_end; ++ir0) {" [=[
                if (params->threadpool->hibiki_builtin && num_rows_per_vec_dot == 1 && dst->type == GGML_TYPE_F32 &&
                    (type==GGML_TYPE_Q4_K || type==GGML_TYPE_Q6_K || type==GGML_TYPE_Q8_0) &&
                    (ne00==2048 || ne00==6144) && ne12==1 && ne13==1 &&
                    ir1+1<ir1_end && ir1+1<iir1+blck_1 && hibiki_has_dot()) {
                    float *d0=(float *)dst_col, *d1=(float *)(dst_col+nb1);
                    if(type!=GGML_TYPE_Q8_0 && ir1+3<ir1_end && ir1+3<iir1+blck_1) {
                        float *d2=(float *)(dst_col+2*nb1), *d3=(float *)(dst_col+3*nb1);
                        const char *a1=src1_col+src1_col_stride;
                        const char *a2=a1+src1_col_stride;
                        const char *a3=a2+src1_col_stride;
                        for(int64_t r=iir0;r<iir0+blck_0_split && r<ir0_end_split;r++){
                            float v[4];
                            if(type==GGML_TYPE_Q4_K)
                                hibiki_q4_quad(ne00,v,src0_row+r*nb01,src1_col,a1,a2,a3);
                            else
                                hibiki_q6_quad(ne00,v,src0_row+r*nb01,src1_col,a1,a2,a3);
                            d0[r]=v[0]; d1[r]=v[1]; d2[r]=v[2]; d3[r]=v[3];
                        }
                        ir1+=3;
                        continue;
                    }
                    for(int64_t r=iir0;r<iir0+blck_0_split && r<ir0_end_split;r++){
                        float v[2];
                        if(type==GGML_TYPE_Q4_K)
                            hibiki_q4_dual(ne00,v,src0_row+r*nb01,src1_col,src1_col+src1_col_stride);
                        else if(type==GGML_TYPE_Q8_0)
                            hibiki_q8_dual(ne00,v,src0_row+r*nb01,src1_col,src1_col+src1_col_stride);
                        else
                            hibiki_q6_dual(ne00,v,src0_row+r*nb01,src1_col,src1_col+src1_col_stride);
                        d0[r]=v[0]; d1[r]=v[1];
                    }
                    ++ir1;
                    continue;
                }
]=] code "${code}")
# Quantization and final floating point scaling stay on the CPU. This hook
# only handles 1–4 output projection columns of the verified built-in model.
string(REPLACE "// This is the size of the first dimension of the result, so we can iterate that way. (see the ASSERT above, these are the same numbers)" [=[
    void *accel=params->threadpool->hibiki;
    const bool test_head=accel && src0->type==GGML_TYPE_Q6_K && src1->type==GGML_TYPE_F32 &&
        dst->type==GGML_TYPE_F32 && !dst->src[2] && ne00==2048 && ne01==120818 &&
        ne02==1 && ne03==1 && ne11>=1 && ne11<=4 && nb1==120818*4 && ne12==1 && ne13==1 && nb01==1680 && nb0==4;
    if(test_head){
        if(!ith) params->threadpool->gpu_done=hibiki_project(accel,src0->data,params->wdata,dst->data,(int)ne11);
        ggml_barrier(params->threadpool);
        if(params->threadpool->gpu_done) return;
    }
]=] code "${code}")
string(REPLACE "    ggml_compute_forward_mul_mat_scale(params, dst);\n}\n\n// ggml_compute_forward_mul_mat_id" [=[
    if(test_head){
        ggml_barrier(params->threadpool);
        if(!ith) hibiki_observe(accel,dst->data,(int)ne11);
    }
    ggml_compute_forward_mul_mat_scale(params, dst);
}

// ggml_compute_forward_mul_mat_id]=] code "${code}")
set(f "${CMAKE_CURRENT_BINARY_DIR}/hibiki-cpu.c")
file(CONFIGURE OUTPUT "${f}" CONTENT "${code}" @ONLY)
set_source_files_properties("${cpu}" TARGET_DIRECTORY ggml-cpu PROPERTIES HEADER_FILE_ONLY ON)
target_sources(ggml-cpu PRIVATE "${f}")
target_include_directories(ggml-cpu PRIVATE "${CMAKE_CURRENT_LIST_DIR}")
set(vk "${root}/vulkan")
set(spirv "${CMAKE_CURRENT_BINARY_DIR}/q6_spv.h")
add_custom_command(OUTPUT "${spirv}"
    COMMAND ${CMAKE_COMMAND} -E env "ANDROID_NDK_HOME=${ANDROID_NDK}" bash "${vk}/shader.sh" "${CMAKE_CURRENT_BINARY_DIR}"
    DEPENDS "${vk}/shader.sh" "${vk}/q6.comp" VERBATIM)
target_sources(hibikimt PRIVATE "${CMAKE_CURRENT_LIST_DIR}/bridge.cpp" "${vk}/q6_vk.cpp" "${spirv}")
target_include_directories(hibikimt PRIVATE "${root}" "${vk}" "${CMAKE_CURRENT_BINARY_DIR}")
target_compile_definitions(hibikimt PRIVATE HIBIKI_VULKAN=1)
target_link_libraries(hibikimt PRIVATE vulkan)
