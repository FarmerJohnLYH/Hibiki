#include "q6_vk.h"
#include "q6_spv.h"
#include <vulkan/vulkan.h>
#include <algorithm>
#include <cstring>
#include <new>
#include <memory>

namespace {
constexpr uint32_t rows = 120818, tile = 32768, tiles = (rows + tile - 1)/tile;
constexpr uint32_t weightStride = 8*210, outputStride = 8*4, inputStride = 8*292;
constexpr uint32_t maxCols=4, inputBytes=maxCols*inputStride+4;
#ifdef HIBIKI_VK_SOFTWARE
constexpr uint64_t timeoutNs=30000000000ull; // software SPIR-V only
#else
constexpr uint64_t timeoutNs=2000000000ull;
#endif
struct Buffer {
    VkBuffer handle{};
    VkDeviceMemory mem{};
    void * ptr{};
};
}

struct HibikiQ6::State {
    VkInstance instance{};
    VkPhysicalDevice physical{};
    VkDevice device{};
    VkQueue queue{};
    VkPhysicalDeviceMemoryProperties memory{};
    char name[VK_MAX_PHYSICAL_DEVICE_NAME_SIZE]{};
    Buffer buffers[3]{};
    VkDescriptorSetLayout descLayout{};
    VkDescriptorPool descPool{};
    VkPipelineLayout layout{};
    VkShaderModule shader{};
    VkPipeline pipeline{};
    VkCommandPool commandPool{};
    VkCommandBuffer command{};
    VkFence fence{};

    ~State() {
        if (device) {
            vkDestroyFence(device,fence,nullptr);
            vkDestroyCommandPool(device,commandPool,nullptr);
            vkDestroyPipeline(device,pipeline,nullptr);
            vkDestroyShaderModule(device,shader,nullptr);
            vkDestroyPipelineLayout(device,layout,nullptr);
            vkDestroyDescriptorPool(device,descPool,nullptr);
            vkDestroyDescriptorSetLayout(device,descLayout,nullptr);
            for (auto & b:buffers) {
                if (b.ptr) vkUnmapMemory(device,b.mem);
                vkDestroyBuffer(device,b.handle,nullptr);
                vkFreeMemory(device,b.mem,nullptr);
            }
            vkDestroyDevice(device,nullptr);
        }
        if(instance) vkDestroyInstance(instance,nullptr);
    }

    bool allocate(Buffer & b, VkDeviceSize size) {
        VkBufferCreateInfo info{};
        info.sType=VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
        info.size=size;
        info.usage=VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
        if (vkCreateBuffer(device,&info,nullptr,&b.handle)!=VK_SUCCESS) return false;
        VkMemoryRequirements req;
        vkGetBufferMemoryRequirements(device,b.handle,&req);
        if (req.size > size + (1u<<20)) return false;
        constexpr VkMemoryPropertyFlags required = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT |
            VK_MEMORY_PROPERTY_HOST_COHERENT_BIT | VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT;
        for (unsigned i=0;i<memory.memoryTypeCount;i++) {
            const auto & type=memory.memoryTypes[i];
            if (!(req.memoryTypeBits & (1u<<i)) || (type.propertyFlags&required)!=required ||
                memory.memoryHeaps[type.heapIndex].size < (1ull<<30)) continue;
            VkMemoryAllocateInfo alloc{};
            alloc.sType=VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
            alloc.memoryTypeIndex=i;
            alloc.allocationSize=req.size;
            if (vkAllocateMemory(device,&alloc,nullptr,&b.mem)!=VK_SUCCESS) return false;
            if (vkBindBufferMemory(device,b.handle,b.mem,0)!=VK_SUCCESS) return false;
            return vkMapMemory(device,b.mem,0,size,0,&b.ptr)==VK_SUCCESS;
        }
        return false;
    }

    bool init(const void * weights) {
        auto versionFn=reinterpret_cast<PFN_vkEnumerateInstanceVersion>(
            vkGetInstanceProcAddr(nullptr,"vkEnumerateInstanceVersion"));
        uint32_t api=0;
        if(!versionFn || versionFn(&api)!=VK_SUCCESS || api<VK_API_VERSION_1_1) return false;
        VkApplicationInfo app{};
        app.sType=VK_STRUCTURE_TYPE_APPLICATION_INFO;
        app.apiVersion=VK_API_VERSION_1_1;
        VkInstanceCreateInfo ci{};
        ci.sType=VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
        ci.pApplicationInfo=&app;
        if(vkCreateInstance(&ci,nullptr,&instance)!=VK_SUCCESS) return false;
        auto featuresFn=reinterpret_cast<PFN_vkGetPhysicalDeviceFeatures2>(
            vkGetInstanceProcAddr(instance,"vkGetPhysicalDeviceFeatures2"));
        auto propsFn=reinterpret_cast<PFN_vkGetPhysicalDeviceProperties2>(
            vkGetInstanceProcAddr(instance,"vkGetPhysicalDeviceProperties2"));
        uint32_t count=1;
        if(!featuresFn || !propsFn || vkEnumeratePhysicalDevices(instance,&count,&physical)!=VK_SUCCESS ||
            !count) return false;
        const char * ext = VK_KHR_SHADER_INTEGER_DOT_PRODUCT_EXTENSION_NAME;
        if(vkEnumerateDeviceExtensionProperties(physical,nullptr,&count,nullptr)!=VK_SUCCESS ||
           count==0 || count>1024) return false;
        std::unique_ptr<VkExtensionProperties[]> exts(new(std::nothrow) VkExtensionProperties[count]);
        if(!exts || vkEnumerateDeviceExtensionProperties(physical,nullptr,&count,exts.get())!=VK_SUCCESS)
            return false;
        bool found=false;
        for(uint32_t i=0; i<count; ++i) found|=std::strcmp(exts[i].extensionName,ext)==0;
        if(!found) return false;
        VkPhysicalDeviceShaderIntegerDotProductProperties dot{};
        dot.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_INTEGER_DOT_PRODUCT_PROPERTIES;
        VkPhysicalDeviceProperties2 props{};
        props.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2;
        props.pNext=&dot;
        propsFn(physical,&props);
        const auto & p=props.properties;
        if(p.apiVersion<VK_API_VERSION_1_1 || p.limits.maxStorageBufferRange < tile*weightStride ||
           p.limits.maxComputeWorkGroupCount[0] < tile) return false;
#ifndef HIBIKI_VK_SOFTWARE
        if (p.deviceType!=VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU ||
            !dot.integerDotProduct4x8BitPackedSignedAccelerated) return false;
#endif
        std::memcpy(name,p.deviceName,sizeof(name));
        name[sizeof(name)-1]=0;
        VkPhysicalDeviceShaderIntegerDotProductFeatures feature{};
        feature.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_INTEGER_DOT_PRODUCT_FEATURES;
        VkPhysicalDeviceFeatures2 features{};
        features.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2;
        features.pNext=&feature;
        featuresFn(physical,&features);
        if(!feature.shaderIntegerDotProduct) return false;
        VkQueueFamilyProperties families[16];
        count=16;
        vkGetPhysicalDeviceQueueFamilyProperties(physical,&count,families);
        uint32_t family=0;
        while (family<count && !(families[family].queueFlags & VK_QUEUE_COMPUTE_BIT)) ++family;
        if(family==count) return false;
        VkDeviceQueueCreateInfo qi{};
        qi.sType=VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
        qi.queueFamilyIndex=family;
        qi.queueCount=1;
        const float priority=0.5f;
        qi.pQueuePriorities=&priority;
        VkDeviceCreateInfo di{};
        di.sType=VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
        di.pNext=&feature;
        di.queueCreateInfoCount=1;
        di.pQueueCreateInfos=&qi;
        di.enabledExtensionCount=1;
        di.ppEnabledExtensionNames=&ext;
        if(vkCreateDevice(physical,&di,nullptr,&device)!=VK_SUCCESS) return false;
        vkGetDeviceQueue(device,family,0,&queue);
        vkGetPhysicalDeviceMemoryProperties(physical,&memory);
        if(!allocate(buffers[0],rows*weightStride) || !allocate(buffers[1],inputBytes) ||
           !allocate(buffers[2],maxCols*rows*outputStride)) return false;
        std::memcpy(buffers[0].ptr,weights,rows*weightStride);
        return record(family);
    }

    bool record(uint32_t family) {
        constexpr VkDescriptorType storage = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        VkDescriptorSetLayoutBinding binding[3]{};
        for(unsigned j=0;j<3;j++) binding[j]={j,storage,1,VK_SHADER_STAGE_COMPUTE_BIT,nullptr};
        VkDescriptorSetLayoutCreateInfo li{};
        li.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
        li.bindingCount=3;
        li.pBindings=binding;
        if(vkCreateDescriptorSetLayout(device,&li,nullptr,&descLayout)!=VK_SUCCESS) return false;
        const VkDescriptorPoolSize size{storage,3*tiles};
        VkDescriptorPoolCreateInfo pi{};
        pi.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
        pi.maxSets=tiles;
        pi.poolSizeCount=1;
        pi.pPoolSizes=&size;
        if(vkCreateDescriptorPool(device,&pi,nullptr,&descPool)!=VK_SUCCESS) return false;
        VkPipelineLayoutCreateInfo pl{};
        pl.sType=VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
        pl.setLayoutCount=1;
        pl.pSetLayouts=&descLayout;
        if(vkCreatePipelineLayout(device,&pl,nullptr,&layout)!=VK_SUCCESS) return false;
        VkShaderModuleCreateInfo si{};
        si.sType=VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
        si.codeSize=sizeof(q6_spv);
        si.pCode=q6_spv;
        if(vkCreateShaderModule(device,&si,nullptr,&shader)!=VK_SUCCESS) return false;
        VkComputePipelineCreateInfo pipe{};
        pipe.sType=VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO;
        pipe.layout=layout;
        pipe.stage.sType=VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        pipe.stage.stage=VK_SHADER_STAGE_COMPUTE_BIT;
        pipe.stage.module=shader;
        pipe.stage.pName="main";
        if(vkCreateComputePipelines(device,VK_NULL_HANDLE,1,&pipe,nullptr,&pipeline)!=VK_SUCCESS) return false;
        VkCommandPoolCreateInfo cp{};
        cp.sType=VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
        cp.queueFamilyIndex=family;
        if(vkCreateCommandPool(device,&cp,nullptr,&commandPool)!=VK_SUCCESS) return false;
        VkCommandBufferAllocateInfo ai{};
        ai.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        ai.commandPool=commandPool;
        ai.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        ai.commandBufferCount=1;
        if(vkAllocateCommandBuffers(device,&ai,&command)!=VK_SUCCESS) return false;
        VkFenceCreateInfo fi{};
        fi.sType=VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        if(vkCreateFence(device,&fi,nullptr,&fence)!=VK_SUCCESS) return false;
        VkCommandBufferBeginInfo begin{};
        begin.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
        if(vkBeginCommandBuffer(command,&begin)!=VK_SUCCESS) return false;
        vkCmdBindPipeline(command,VK_PIPELINE_BIND_POINT_COMPUTE,pipeline);
        for(uint32_t i=0;i<rows;i+=tile) {
            uint32_t n=std::min(rows-i,tile);
            VkDescriptorSetAllocateInfo sets{};
            sets.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
            sets.descriptorPool=descPool;
            sets.descriptorSetCount=1;
            sets.pSetLayouts=&descLayout;
            VkDescriptorSet set;
            if(vkAllocateDescriptorSets(device,&sets,&set)!=VK_SUCCESS) return false;
            VkDescriptorBufferInfo range[]={{buffers[0].handle,i*weightStride,n*weightStride},
                {buffers[1].handle,0,inputBytes},{buffers[2].handle,i*outputStride,
                       ((maxCols-1)*rows+n)*outputStride}};
            VkWriteDescriptorSet writes[3]{};
            for(uint32_t j=0;j<3;++j) {
                auto & w=writes[j];
                w.sType=VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
                w.dstSet=set;
                w.dstBinding=j;
                w.descriptorCount=1;
                w.descriptorType=storage;
                w.pBufferInfo=&range[j];
            }
            vkUpdateDescriptorSets(device,3,writes,0,nullptr);
            vkCmdBindDescriptorSets(command,VK_PIPELINE_BIND_POINT_COMPUTE,layout,0,1,&set,0,nullptr);
            vkCmdDispatch(command,n,1,1);
        }
        VkMemoryBarrier barrier{};
        barrier.sType=VK_STRUCTURE_TYPE_MEMORY_BARRIER;
        barrier.srcAccessMask=VK_ACCESS_SHADER_WRITE_BIT;
        barrier.dstAccessMask=VK_ACCESS_HOST_READ_BIT;
        vkCmdPipelineBarrier(command,VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,VK_PIPELINE_STAGE_HOST_BIT,
            0,1,&barrier,0,nullptr,0,nullptr);
        return vkEndCommandBuffer(command)==VK_SUCCESS;
    }

    const int32_t * submit(const void * activation, uint32_t columns) {
        // Coherent host writes before submit are automatically visible on the device.
        std::memcpy(buffers[1].ptr,activation,inputStride*columns);
        std::memcpy(static_cast<uint8_t*>(buffers[1].ptr)+inputStride*maxCols,&columns,4);
        VkSubmitInfo submit{};
        submit.sType=VK_STRUCTURE_TYPE_SUBMIT_INFO;
        submit.commandBufferCount=1;
        submit.pCommandBuffers=&command;
        if(vkResetFences(device,1,&fence)!=VK_SUCCESS ||
            vkQueueSubmit(queue,1,&submit,fence)!=VK_SUCCESS) return nullptr;
        if(vkWaitForFences(device,1,&fence,VK_TRUE,timeoutNs)!=VK_SUCCESS) {
            // Never free resources while the queue might still use them.
            vkDeviceWaitIdle(device);
            return nullptr;
        }
        return static_cast<const int32_t *>(buffers[2].ptr);
    }
};

HibikiQ6::~HibikiQ6() { delete s; }

bool HibikiQ6::init(const void * weights, uint32_t n) noexcept {
    if (s || !weights || n!=rows) return false;
    s=new(std::nothrow) State;
    if (s && s->init(weights)) return true;
    delete s;
    s=nullptr;
    return false;
}

const int32_t * HibikiQ6::project(const void * activation, uint32_t columns) noexcept {
    if(!s || !activation || columns<1 || columns>maxCols) return nullptr;
    const int32_t * out=s->submit(activation,columns);
    if(!out) {
        delete s;
        s=nullptr;
    }
    return out;
}

const char * HibikiQ6::deviceName() const noexcept { return s?s->name:""; }
