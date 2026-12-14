// olbyine：Gx 的 Vulkan 执行器（原生这半边，配合 lyricfx/GxVk.kt）。
// Kotlin 那边把 GL 形状的调用整理成命令流：资源操作（纹理、缓冲、renderbuffer）和完整描述的绘制 / 清屏 / blit。
// 这里按命令建 Vulkan 资源，按状态缓存渲染流程和管线，按帧轮换 uniform 和上传用的缓冲。
// - 输出画进 Kotlin 分配的 HardwareBuffer 环（导入成 VkImage），帧缓冲 0 用负高视口上下翻，离屏目标不翻（内存布局和 GL 一样）；
// - 两帧在路上：提交第 N 帧后等第 N-1 帧，CPU 和 GPU 可以重叠；
// - 着色器由 Kotlin 改写成 Vulkan GLSL，这里用 NDK 自带的 glslang 编成 SPIR-V，结果按内容哈希存进缓存目录。
// 所有调用都在同一条渲染线程（FxVk.handler）上。

#define VK_USE_PLATFORM_ANDROID_KHR 1
#include <jni.h>
#include <android/hardware_buffer.h>
#include <android/hardware_buffer_jni.h>
#include <android/log.h>
#include <vulkan/vulkan.h>

#include <glslang/Public/ShaderLang.h>
#include <SPIRV/GlslangToSpv.h>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdio>
#include <cstring>
#include <functional>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, "GxVk", __VA_ARGS__)

namespace {

// ---- 命令（和 GxOp 一致） ----
enum {
    OP_TEX_IMAGE = 1, OP_TEX_SUB = 2, OP_TEX_PARAM = 3, OP_TEX_MIPMAP = 4, OP_IMAGE_DELETE = 5,
    OP_BUF_DATA = 6, OP_BUF_SUB = 7, OP_BUF_DELETE = 8, OP_RB_STORAGE = 9, OP_PROG_DELETE = 10,
    OP_CLEAR = 11, OP_DRAW = 12, OP_BLIT = 13, OP_MRT = 14,
};
enum { F_RGBA8 = 1, F_R8 = 2, F_RGBA16F = 3, F_DEPTH = 4, F_A8 = 5 };
constexpr int OUTPUT = -1;
constexpr int MAX_COLOR = 4;  // 一趟最多几张颜色附件（多目标输出）

// ---- 用到的 GL 枚举 ----
constexpr int GL_NEAREST = 0x2600, GL_LINEAR = 0x2601;
constexpr int GL_NEAREST_MIPMAP_NEAREST = 0x2700, GL_LINEAR_MIPMAP_NEAREST = 0x2701;
constexpr int GL_NEAREST_MIPMAP_LINEAR = 0x2702, GL_LINEAR_MIPMAP_LINEAR = 0x2703;
constexpr int GL_REPEAT = 0x2901, GL_CLAMP_TO_EDGE = 0x812F, GL_MIRRORED_REPEAT = 0x8370;
constexpr int GL_BYTE = 0x1400, GL_UNSIGNED_BYTE = 0x1401, GL_SHORT = 0x1402, GL_UNSIGNED_SHORT = 0x1403;
constexpr int GL_INT = 0x1404, GL_UNSIGNED_INT = 0x1405, GL_FLOAT = 0x1406, GL_HALF_FLOAT = 0x140B;

constexpr int OUT_FRAMES = 2;
constexpr VkDeviceSize CHUNK = 4u << 20;
constexpr VkDeviceSize UBO_RANGE = 16384;

VkCompareOp compareOp(int f) {
    switch (f) {
        case 0x0200: return VK_COMPARE_OP_NEVER;
        case 0x0201: return VK_COMPARE_OP_LESS;
        case 0x0202: return VK_COMPARE_OP_EQUAL;
        case 0x0203: return VK_COMPARE_OP_LESS_OR_EQUAL;
        case 0x0204: return VK_COMPARE_OP_GREATER;
        case 0x0205: return VK_COMPARE_OP_NOT_EQUAL;
        case 0x0206: return VK_COMPARE_OP_GREATER_OR_EQUAL;
        default: return VK_COMPARE_OP_ALWAYS;
    }
}

VkBlendFactor blendFactor(int f) {
    switch (f) {
        case 0: return VK_BLEND_FACTOR_ZERO;
        case 1: return VK_BLEND_FACTOR_ONE;
        case 0x0300: return VK_BLEND_FACTOR_SRC_COLOR;
        case 0x0301: return VK_BLEND_FACTOR_ONE_MINUS_SRC_COLOR;
        case 0x0302: return VK_BLEND_FACTOR_SRC_ALPHA;
        case 0x0303: return VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
        case 0x0304: return VK_BLEND_FACTOR_DST_ALPHA;
        case 0x0305: return VK_BLEND_FACTOR_ONE_MINUS_DST_ALPHA;
        case 0x0306: return VK_BLEND_FACTOR_DST_COLOR;
        case 0x0307: return VK_BLEND_FACTOR_ONE_MINUS_DST_COLOR;
        case 0x0308: return VK_BLEND_FACTOR_SRC_ALPHA_SATURATE;
        case 0x8001: return VK_BLEND_FACTOR_CONSTANT_COLOR;
        case 0x8002: return VK_BLEND_FACTOR_ONE_MINUS_CONSTANT_COLOR;
        case 0x8003: return VK_BLEND_FACTOR_CONSTANT_ALPHA;
        case 0x8004: return VK_BLEND_FACTOR_ONE_MINUS_CONSTANT_ALPHA;
        default: return VK_BLEND_FACTOR_ONE;
    }
}

VkBlendOp blendOp(int e) {
    switch (e) {
        case 0x800A: return VK_BLEND_OP_SUBTRACT;
        case 0x800B: return VK_BLEND_OP_REVERSE_SUBTRACT;
        case 0x8007: return VK_BLEND_OP_MIN;
        case 0x8008: return VK_BLEND_OP_MAX;
        default: return VK_BLEND_OP_ADD;
    }
}

VkPrimitiveTopology topology(int mode) {
    switch (mode) {
        case 0: return VK_PRIMITIVE_TOPOLOGY_POINT_LIST;
        case 1: return VK_PRIMITIVE_TOPOLOGY_LINE_LIST;
        case 2: case 3: return VK_PRIMITIVE_TOPOLOGY_LINE_STRIP;
        case 5: return VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP;
        case 6: return VK_PRIMITIVE_TOPOLOGY_TRIANGLE_FAN;
        default: return VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
    }
}

VkFormat attribFormat(int size, int type, bool norm) {
    size = size < 1 ? 1 : size > 4 ? 4 : size;
    switch (type) {
        case GL_FLOAT: {
            const VkFormat f[] = {VK_FORMAT_R32_SFLOAT, VK_FORMAT_R32G32_SFLOAT, VK_FORMAT_R32G32B32_SFLOAT, VK_FORMAT_R32G32B32A32_SFLOAT};
            return f[size - 1];
        }
        case GL_HALF_FLOAT: {
            const VkFormat f[] = {VK_FORMAT_R16_SFLOAT, VK_FORMAT_R16G16_SFLOAT, VK_FORMAT_R16G16B16_SFLOAT, VK_FORMAT_R16G16B16A16_SFLOAT};
            return f[size - 1];
        }
        case GL_UNSIGNED_BYTE: {
            const VkFormat n[] = {VK_FORMAT_R8_UNORM, VK_FORMAT_R8G8_UNORM, VK_FORMAT_R8G8B8_UNORM, VK_FORMAT_R8G8B8A8_UNORM};
            const VkFormat s[] = {VK_FORMAT_R8_USCALED, VK_FORMAT_R8G8_USCALED, VK_FORMAT_R8G8B8_USCALED, VK_FORMAT_R8G8B8A8_USCALED};
            return norm ? n[size - 1] : s[size - 1];
        }
        case GL_BYTE: {
            const VkFormat n[] = {VK_FORMAT_R8_SNORM, VK_FORMAT_R8G8_SNORM, VK_FORMAT_R8G8B8_SNORM, VK_FORMAT_R8G8B8A8_SNORM};
            const VkFormat s[] = {VK_FORMAT_R8_SSCALED, VK_FORMAT_R8G8_SSCALED, VK_FORMAT_R8G8B8_SSCALED, VK_FORMAT_R8G8B8A8_SSCALED};
            return norm ? n[size - 1] : s[size - 1];
        }
        case GL_UNSIGNED_SHORT: {
            const VkFormat n[] = {VK_FORMAT_R16_UNORM, VK_FORMAT_R16G16_UNORM, VK_FORMAT_R16G16B16_UNORM, VK_FORMAT_R16G16B16A16_UNORM};
            const VkFormat s[] = {VK_FORMAT_R16_USCALED, VK_FORMAT_R16G16_USCALED, VK_FORMAT_R16G16B16_USCALED, VK_FORMAT_R16G16B16A16_USCALED};
            return norm ? n[size - 1] : s[size - 1];
        }
        case GL_SHORT: {
            const VkFormat n[] = {VK_FORMAT_R16_SNORM, VK_FORMAT_R16G16_SNORM, VK_FORMAT_R16G16B16_SNORM, VK_FORMAT_R16G16B16A16_SNORM};
            const VkFormat s[] = {VK_FORMAT_R16_SSCALED, VK_FORMAT_R16G16_SSCALED, VK_FORMAT_R16G16B16_SSCALED, VK_FORMAT_R16G16B16A16_SSCALED};
            return norm ? n[size - 1] : s[size - 1];
        }
        default: {
            const VkFormat f[] = {VK_FORMAT_R32_SFLOAT, VK_FORMAT_R32G32_SFLOAT, VK_FORMAT_R32G32B32_SFLOAT, VK_FORMAT_R32G32B32A32_SFLOAT};
            return f[size - 1];
        }
    }
}

int typeBytes(int type) {
    switch (type) {
        case GL_BYTE: case GL_UNSIGNED_BYTE: return 1;
        case GL_SHORT: case GL_UNSIGNED_SHORT: case GL_HALF_FLOAT: return 2;
        default: return 4;
    }
}

uint64_t fnv(const void* data, size_t n, uint64_t h = 1469598103934665603ull) {
    auto p = static_cast<const uint8_t*>(data);
    for (size_t i = 0; i < n; i++) { h ^= p[i]; h *= 1099511628211ull; }
    return h;
}

// ---------------------------------------------------------------------------------------------
// glslang

TBuiltInResource makeResources() {
    TBuiltInResource r;
    std::memset(&r, 0, sizeof r);
    int* ints = reinterpret_cast<int*>(&r);
    const size_t n = offsetof(TBuiltInResource, limits) / sizeof(int);
    for (size_t i = 0; i < n; i++) ints[i] = 4096;
    r.minProgramTexelOffset = -8;
    r.maxProgramTexelOffset = 7;
    r.maxSamples = 4;
    r.maxDrawBuffers = 8;
    r.maxClipDistances = 8;
    r.maxCullDistances = 8;
    r.maxCombinedClipAndCullDistances = 8;
    r.maxViewports = 16;
    r.maxDualSourceDrawBuffersEXT = 1;
    r.maxTessGenLevel = 64;
    r.maxPatchVertices = 32;
    r.maxGeometryOutputVertices = 256;
    r.maxMeshViewCountNV = 4;
    r.maxMeshViewCountEXT = 4;
    r.limits.nonInductiveForLoops = true;
    r.limits.whileLoops = true;
    r.limits.doWhileLoops = true;
    r.limits.generalUniformIndexing = true;
    r.limits.generalAttributeMatrixVectorIndexing = true;
    r.limits.generalVaryingIndexing = true;
    r.limits.generalSamplerIndexing = true;
    r.limits.generalVariableIndexing = true;
    r.limits.generalConstantMatrixVectorIndexing = true;
    return r;
}

bool glslangReady = false;

bool compileSpirv(bool vertex, const std::string& src, std::vector<uint32_t>& out, std::string& log) {
    if (!glslangReady) { glslang::InitializeProcess(); glslangReady = true; }
    static const TBuiltInResource res = makeResources();
    const EShLanguage lang = vertex ? EShLangVertex : EShLangFragment;
    glslang::TShader sh(lang);
    const char* s = src.c_str();
    sh.setStrings(&s, 1);
    sh.setEnvInput(glslang::EShSourceGlsl, lang, glslang::EShClientVulkan, 100);
    sh.setEnvClient(glslang::EShClientVulkan, glslang::EShTargetVulkan_1_0);
    sh.setEnvTarget(glslang::EShTargetSpv, glslang::EShTargetSpv_1_0);
    const auto msgs = static_cast<EShMessages>(EShMsgSpvRules | EShMsgVulkanRules);
    if (!sh.parse(&res, 310, false, msgs)) {
        log = std::string(vertex ? "vertex: " : "fragment: ") + sh.getInfoLog();
        return false;
    }
    glslang::TProgram prog;
    prog.addShader(&sh);
    if (!prog.link(msgs)) {
        log = std::string("link: ") + prog.getInfoLog();
        return false;
    }
    glslang::SpvOptions opt;
    opt.disableOptimizer = true;
    glslang::GlslangToSpv(*prog.getIntermediate(lang), out, &opt);
    return !out.empty();
}

// ---------------------------------------------------------------------------------------------
// 设备（所有上下文共用）

struct Device {
    VkInstance instance = VK_NULL_HANDLE;
    VkPhysicalDevice phys = VK_NULL_HANDLE;
    VkDevice dev = VK_NULL_HANDLE;
    VkQueue queue = VK_NULL_HANDLE;
    uint32_t family = 0;
    VkPhysicalDeviceProperties props{};
    VkPhysicalDeviceMemoryProperties mem{};
    VkFormat depthFormat = VK_FORMAT_D16_UNORM;
    bool depthLinear = false;
    bool depthMsSampled = false;
    int maxSamples = 1;
    PFN_vkGetAndroidHardwareBufferPropertiesANDROID getAhbProps = nullptr;
    VkDescriptorSetLayout set0 = VK_NULL_HANDLE;
    std::vector<VkDescriptorSetLayout> set1;
    std::vector<VkPipelineLayout> layouts;
    std::unordered_map<uint64_t, VkSampler> samplers;
    VkPipelineCache pipelineCache = VK_NULL_HANDLE;
    std::unordered_map<uint64_t, std::vector<uint32_t>> spirv;
    std::string cacheDir;
    int refs = 0;
};

Device* gDevice = nullptr;
std::mutex gDeviceLock;

int memoryType(Device* d, uint32_t bits, VkMemoryPropertyFlags want, VkMemoryPropertyFlags prefer = 0) {
    for (int pass = 0; pass < 2; pass++) {
        for (uint32_t i = 0; i < d->mem.memoryTypeCount; i++) {
            if (!(bits & (1u << i))) continue;
            const auto f = d->mem.memoryTypes[i].propertyFlags;
            if ((f & want) != want) continue;
            if (pass == 0 && (f & prefer) != prefer) continue;
            return static_cast<int>(i);
        }
    }
    return -1;
}

constexpr uint32_t MAX_SAMPLER_BINDINGS = 16;

void destroyDevice(Device* d) {
    if (!d) return;
    if (d->dev) {
        vkDeviceWaitIdle(d->dev);
        for (auto& kv : d->samplers) vkDestroySampler(d->dev, kv.second, nullptr);
        for (auto l : d->layouts) vkDestroyPipelineLayout(d->dev, l, nullptr);
        for (auto l : d->set1) vkDestroyDescriptorSetLayout(d->dev, l, nullptr);
        if (d->set0) vkDestroyDescriptorSetLayout(d->dev, d->set0, nullptr);
        if (d->pipelineCache) vkDestroyPipelineCache(d->dev, d->pipelineCache, nullptr);
        vkDestroyDevice(d->dev, nullptr);
    }
    if (d->instance) vkDestroyInstance(d->instance, nullptr);
    delete d;
}

Device* createDevice() {
    uint32_t apiVersion = VK_API_VERSION_1_0;
    auto enumVersion = reinterpret_cast<PFN_vkEnumerateInstanceVersion>(vkGetInstanceProcAddr(nullptr, "vkEnumerateInstanceVersion"));
    if (!enumVersion || enumVersion(&apiVersion) != VK_SUCCESS || apiVersion < VK_API_VERSION_1_1) return nullptr;

    auto* d = new Device();
    VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    app.pApplicationName = "olbyine-lyricfx";
    app.apiVersion = VK_API_VERSION_1_1;
    VkInstanceCreateInfo ici{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    ici.pApplicationInfo = &app;
    if (vkCreateInstance(&ici, nullptr, &d->instance) != VK_SUCCESS) { destroyDevice(d); return nullptr; }

    uint32_t n = 0;
    vkEnumeratePhysicalDevices(d->instance, &n, nullptr);
    if (n == 0) { destroyDevice(d); return nullptr; }
    std::vector<VkPhysicalDevice> devs(n);
    vkEnumeratePhysicalDevices(d->instance, &n, devs.data());

    const char* exts[] = {
        VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME,
        VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME,
    };
    for (auto pd : devs) {
        VkPhysicalDeviceProperties p;
        vkGetPhysicalDeviceProperties(pd, &p);
        if (p.apiVersion < VK_API_VERSION_1_1) continue;
        uint32_t en = 0;
        vkEnumerateDeviceExtensionProperties(pd, nullptr, &en, nullptr);
        std::vector<VkExtensionProperties> ep(en);
        vkEnumerateDeviceExtensionProperties(pd, nullptr, &en, ep.data());
        bool all = true;
        for (auto e : exts) {
            bool found = false;
            for (auto& x : ep) if (std::strcmp(x.extensionName, e) == 0) { found = true; break; }
            all = all && found;
        }
        if (!all) continue;
        uint32_t qn = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(pd, &qn, nullptr);
        std::vector<VkQueueFamilyProperties> qp(qn);
        vkGetPhysicalDeviceQueueFamilyProperties(pd, &qn, qp.data());
        for (uint32_t q = 0; q < qn; q++) {
            if (qp[q].queueFlags & VK_QUEUE_GRAPHICS_BIT) { d->phys = pd; d->family = q; d->props = p; break; }
        }
        if (d->phys) break;
    }
    if (!d->phys) { destroyDevice(d); return nullptr; }
    vkGetPhysicalDeviceMemoryProperties(d->phys, &d->mem);

    VkPhysicalDeviceFeatures have{};
    vkGetPhysicalDeviceFeatures(d->phys, &have);
    VkPhysicalDeviceFeatures want{};
    want.largePoints = have.largePoints;

    const float prio = 1.0f;
    VkDeviceQueueCreateInfo qci{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
    qci.queueFamilyIndex = d->family;
    qci.queueCount = 1;
    qci.pQueuePriorities = &prio;
    VkDeviceCreateInfo dci{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
    dci.queueCreateInfoCount = 1;
    dci.pQueueCreateInfos = &qci;
    dci.enabledExtensionCount = 2;
    dci.ppEnabledExtensionNames = exts;
    dci.pEnabledFeatures = &want;
    if (vkCreateDevice(d->phys, &dci, nullptr, &d->dev) != VK_SUCCESS) { destroyDevice(d); return nullptr; }
    vkGetDeviceQueue(d->dev, d->family, 0, &d->queue);
    d->getAhbProps = reinterpret_cast<PFN_vkGetAndroidHardwareBufferPropertiesANDROID>(
        vkGetDeviceProcAddr(d->dev, "vkGetAndroidHardwareBufferPropertiesANDROID"));
    if (!d->getAhbProps) { destroyDevice(d); return nullptr; }

    // 深度格式：能当附件又能取样的（不带模板的，屏障和视图只管深度这一面；规范保证 D16 一定能用）
    // 先挑精度够（32 位浮点 / 24 位）又能线性过滤的：阴影图靠线性过滤做 2×2 比较平滑（和 GL 的 DEPTH_COMPONENT24 一样），
    // 退成最近邻时墙面会出条纹；都不能过滤再退而求其次，16 位放最后（描边按深度二阶差分找边，16 位的台阶会被描成线）。
    const VkFormat depthCandidates[] = {VK_FORMAT_D32_SFLOAT, VK_FORMAT_X8_D24_UNORM_PACK32};  // 不要带模板的：屏障和视图只管深度这一面
    const auto need = VK_FORMAT_FEATURE_DEPTH_STENCIL_ATTACHMENT_BIT | VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT;
    bool picked = false;
    for (int pass = 0; pass < 2 && !picked; pass++) {
        for (auto f : depthCandidates) {
            VkFormatProperties fp;
            vkGetPhysicalDeviceFormatProperties(d->phys, f, &fp);
            const bool linear = (fp.optimalTilingFeatures & VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT) != 0;
            if ((fp.optimalTilingFeatures & need) == need && (linear || pass == 1)) {
                d->depthFormat = f;
                d->depthLinear = linear;
                picked = true;
                break;
            }
        }
    }
    if (!picked) {
        VkFormatProperties fp;
        vkGetPhysicalDeviceFormatProperties(d->phys, VK_FORMAT_D16_UNORM, &fp);
        d->depthFormat = VK_FORMAT_D16_UNORM;
        d->depthLinear = (fp.optimalTilingFeatures & VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT) != 0;
    }
    const auto& lim = d->props.limits;
    const VkSampleCountFlags counts = lim.framebufferColorSampleCounts & lim.framebufferDepthSampleCounts;
    d->maxSamples = (counts & VK_SAMPLE_COUNT_4_BIT) ? 4 : (counts & VK_SAMPLE_COUNT_2_BIT) ? 2 : 1;
    d->depthMsSampled = (lim.sampledImageDepthSampleCounts & VK_SAMPLE_COUNT_4_BIT) != 0;

    // 描述符布局：set 0 = 两个动态 uniform 缓冲（顶点 / 片元），set 1 = n 个纹理
    VkDescriptorSetLayoutBinding ub[2]{};
    ub[0].binding = 0;
    ub[0].descriptorType = VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC;
    ub[0].descriptorCount = 1;
    ub[0].stageFlags = VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT;
    ub[1] = ub[0];
    ub[1].binding = 1;
    VkDescriptorSetLayoutCreateInfo lci{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
    lci.bindingCount = 2;
    lci.pBindings = ub;
    if (vkCreateDescriptorSetLayout(d->dev, &lci, nullptr, &d->set0) != VK_SUCCESS) { destroyDevice(d); return nullptr; }
    for (uint32_t k = 0; k <= MAX_SAMPLER_BINDINGS; k++) {
        std::vector<VkDescriptorSetLayoutBinding> sb(k);
        for (uint32_t b = 0; b < k; b++) {
            sb[b] = {};
            sb[b].binding = b;
            sb[b].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
            sb[b].descriptorCount = 1;
            sb[b].stageFlags = VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT;
        }
        VkDescriptorSetLayoutCreateInfo sci{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        sci.bindingCount = k;
        sci.pBindings = sb.data();
        VkDescriptorSetLayout l;
        if (vkCreateDescriptorSetLayout(d->dev, &sci, nullptr, &l) != VK_SUCCESS) { destroyDevice(d); return nullptr; }
        d->set1.push_back(l);
        VkDescriptorSetLayout sets[2] = {d->set0, l};
        VkPushConstantRange pc{VK_SHADER_STAGE_FRAGMENT_BIT, 0, 16};
        VkPipelineLayoutCreateInfo pci{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
        pci.setLayoutCount = 2;
        pci.pSetLayouts = sets;
        pci.pushConstantRangeCount = 1;
        pci.pPushConstantRanges = &pc;
        VkPipelineLayout pl;
        if (vkCreatePipelineLayout(d->dev, &pci, nullptr, &pl) != VK_SUCCESS) { destroyDevice(d); return nullptr; }
        d->layouts.push_back(pl);
    }
    VkPipelineCacheCreateInfo pcc{VK_STRUCTURE_TYPE_PIPELINE_CACHE_CREATE_INFO};
    vkCreatePipelineCache(d->dev, &pcc, nullptr, &d->pipelineCache);
    return d;
}

/** 编成 SPIR-V：先查内存，再查磁盘缓存，最后才真的编。 */
bool shaderModule(Device* d, bool vertex, const std::string& src, VkShaderModule& out, std::string& log) {
    uint64_t key = fnv(src.data(), src.size());
    key = fnv(vertex ? "v1" : "f1", 2, key);
    std::vector<uint32_t>* code = nullptr;
    auto it = d->spirv.find(key);
    if (it != d->spirv.end()) code = &it->second;
    char path[512] = {0};
    if (!code && !d->cacheDir.empty()) {
        std::snprintf(path, sizeof path, "%s/gxspv-%016llx.spv", d->cacheDir.c_str(), static_cast<unsigned long long>(key));
        if (FILE* f = std::fopen(path, "rb")) {
            std::fseek(f, 0, SEEK_END);
            const long len = std::ftell(f);
            std::fseek(f, 0, SEEK_SET);
            if (len > 20 && len % 4 == 0) {
                std::vector<uint32_t> words(static_cast<size_t>(len) / 4);
                if (std::fread(words.data(), 1, static_cast<size_t>(len), f) == static_cast<size_t>(len) && words[0] == 0x07230203u) {
                    code = &(d->spirv[key] = std::move(words));
                }
            }
            std::fclose(f);
        }
    }
    if (!code) {
        std::vector<uint32_t> words;
        if (!compileSpirv(vertex, src, words, log)) return false;
        code = &(d->spirv[key] = std::move(words));
        if (path[0]) {
            if (FILE* f = std::fopen(path, "wb")) {
                std::fwrite(code->data(), 4, code->size(), f);
                std::fclose(f);
            }
        }
    }
    VkShaderModuleCreateInfo ci{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
    ci.codeSize = code->size() * 4;
    ci.pCode = code->data();
    if (vkCreateShaderModule(d->dev, &ci, nullptr, &out) != VK_SUCCESS) { log = "vkCreateShaderModule failed"; return false; }
    return true;
}

// ---------------------------------------------------------------------------------------------
// 上下文

struct TexParams {
    int minF = GL_NEAREST_MIPMAP_LINEAR, magF = GL_LINEAR, wrapS = GL_REPEAT, wrapT = GL_REPEAT, compare = 0, func = 0x0203;
};

struct Image {
    VkImage image = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkImageView view = VK_NULL_HANDLE;
    VkFormat format = VK_FORMAT_UNDEFINED;
    int gfmt = 0, w = 1, h = 1, levels = 1, samples = 1;
    bool depth = false;
    bool output = false;
    bool sampled = true;
    VkImageLayout layout = VK_IMAGE_LAYOUT_UNDEFINED;
    uint64_t serial = 0;
};

struct Backing {
    VkBuffer buf = VK_NULL_HANDLE;
    VkDeviceMemory mem = VK_NULL_HANDLE;
    uint8_t* map = nullptr;
    VkDeviceSize size = 0;
    uint64_t lastUse = 0;
};

struct Buf {
    std::vector<Backing> backs;
    int cur = -1;
    VkDeviceSize size = 0;
};

struct Program {
    VkShaderModule vs = VK_NULL_HANDLE, fs = VK_NULL_HANDLE;
    uint32_t samplers = 0, vsUbo = 0, fsUbo = 0;
    std::vector<uint8_t> vsData, fsData;
    uint64_t placedSerial = 0;
    int placedChunk = -1;
    uint32_t vsOff = 0, fsOff = 0;
    uint64_t uid = 0;
};

struct Chunk {
    VkBuffer buf = VK_NULL_HANDLE;
    VkDeviceMemory mem = VK_NULL_HANDLE;
    uint8_t* map = nullptr;
    VkDeviceSize size = 0;
    VkDescriptorSet set0 = VK_NULL_HANDLE;
};

struct Frame {
    VkCommandBuffer cmd = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    bool recording = false;
    bool submitted = false;
    uint64_t serial = 0;
    int outSlot = -1;
    std::vector<Chunk> chunks;
    size_t chunk = 0;
    VkDeviceSize off = 0;
    std::vector<VkDescriptorPool> pools;
    size_t pool = 0;
    std::unordered_map<std::string, VkDescriptorSet> sets;
    std::vector<std::function<void()>> garbage;
};

struct Ctx {
    Device* d = nullptr;
    int width = 1, height = 1;
    std::vector<Image> outputs;
    std::vector<AHardwareBuffer*> ahbs;
    std::unordered_map<int, Image*> images;
    std::unordered_map<int, TexParams> params;
    std::unordered_map<int, Buf> bufs;
    std::unordered_map<int, Program*> progs;
    Frame frames[OUT_FRAMES];
    VkCommandPool pool = VK_NULL_HANDLE;
    std::vector<VkDescriptorPool> persistentPools;
    uint64_t serial = 1;
    uint64_t completed = 0;
    uint64_t nextSerial = 1;
    uint64_t nextUid = 1;
    int outSlot = 0;
    bool outputTouched = false;
    bool failed = false;

    // 渲染流程
    bool inPass = false;
    int passColor = 0, passDepth = 0;
    int passW = 0, passH = 0;
    bool passFlip = false;
    VkFormat passCFmt = VK_FORMAT_UNDEFINED, passDFmt = VK_FORMAT_UNDEFINED;
    // 这一趟的全部颜色附件格式（多目标输出时不止一张；passCFmt 是第一张）
    VkFormat passCFmts[MAX_COLOR] = {};
    int passCCount = 0;
    // 多目标输出：编号 -> 依次的颜色附件
    std::unordered_map<int, std::vector<int>> mrts;
    int passSamples = 1;
    VkPipeline boundPipeline = VK_NULL_HANDLE;
    std::unordered_map<uint64_t, VkRenderPass> renderPasses;
    std::unordered_map<std::string, VkFramebuffer> framebuffers;
    std::unordered_map<std::string, VkPipeline> pipelines;

    // 杂项
    Backing zero;
    Image* dummy = nullptr;
    Image* scratch = nullptr;
    VkShaderModule fullVs = VK_NULL_HANDLE, copyFs = VK_NULL_HANDLE, depthFs = VK_NULL_HANDLE;
};

Frame& cur(Ctx& c) { return c.frames[c.serial % OUT_FRAMES]; }

VkCommandBuffer cmd(Ctx& c) {
    Frame& f = cur(c);
    if (!f.recording) {
        VkCommandBufferBeginInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        vkBeginCommandBuffer(f.cmd, &bi);
        f.recording = true;
        f.serial = c.serial;
    }
    return f.cmd;
}

void later(Ctx& c, std::function<void()> fn) { cur(c).garbage.push_back(std::move(fn)); }

// ---- 缓冲 ----

bool makeBacking(Ctx& c, VkDeviceSize size, VkBufferUsageFlags usage, Backing& b) {
    Device* d = c.d;
    VkBufferCreateInfo bci{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
    bci.size = size < 16 ? 16 : size;
    bci.usage = usage;
    if (vkCreateBuffer(d->dev, &bci, nullptr, &b.buf) != VK_SUCCESS) return false;
    VkMemoryRequirements req;
    vkGetBufferMemoryRequirements(d->dev, b.buf, &req);
    const int mt = memoryType(d, req.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT,
                              VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    if (mt < 0) { vkDestroyBuffer(d->dev, b.buf, nullptr); b.buf = VK_NULL_HANDLE; return false; }
    VkMemoryAllocateInfo mai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    mai.allocationSize = req.size;
    mai.memoryTypeIndex = static_cast<uint32_t>(mt);
    if (vkAllocateMemory(d->dev, &mai, nullptr, &b.mem) != VK_SUCCESS) { vkDestroyBuffer(d->dev, b.buf, nullptr); b.buf = VK_NULL_HANDLE; return false; }
    vkBindBufferMemory(d->dev, b.buf, b.mem, 0);
    void* p = nullptr;
    vkMapMemory(d->dev, b.mem, 0, VK_WHOLE_SIZE, 0, &p);
    b.map = static_cast<uint8_t*>(p);
    b.size = bci.size;
    return true;
}

void freeBacking(Device* d, Backing& b) {
    if (b.mem) { vkUnmapMemory(d->dev, b.mem); vkFreeMemory(d->dev, b.mem, nullptr); }
    if (b.buf) vkDestroyBuffer(d->dev, b.buf, nullptr);
    b = Backing{};
}

bool inUse(Ctx& c, const Backing& b) { return b.lastUse > c.completed; }

/** 写之前挑一块没在用的后备；[keep] 为真时把旧内容拷过去（局部更新）。 */
Backing* writable(Ctx& c, Buf& b, VkDeviceSize size, bool keep) {
    Backing* old = b.cur >= 0 ? &b.backs[static_cast<size_t>(b.cur)] : nullptr;
    if (old && old->size >= size && !inUse(c, *old)) return old;
    int pick = -1;
    for (size_t i = 0; i < b.backs.size(); i++) {
        if (static_cast<int>(i) == b.cur) continue;
        if (b.backs[i].size >= size && !inUse(c, b.backs[i])) { pick = static_cast<int>(i); break; }
    }
    if (pick < 0) {
        Backing nb;
        if (!makeBacking(c, size, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT | VK_BUFFER_USAGE_INDEX_BUFFER_BIT, nb)) return nullptr;
        b.backs.push_back(nb);
        pick = static_cast<int>(b.backs.size()) - 1;
        old = b.cur >= 0 ? &b.backs[static_cast<size_t>(b.cur)] : nullptr;
    }
    Backing* nb = &b.backs[static_cast<size_t>(pick)];
    if (keep && old && old != nb) std::memcpy(nb->map, old->map, static_cast<size_t>(std::min(old->size, nb->size)));
    b.cur = pick;
    return nb;
}

// ---- 每帧的环形缓冲（uniform 和上传暂存共用） ----

bool newChunk(Ctx& c, Frame& f, VkDeviceSize size) {
    Chunk ch;
    Backing b;
    if (!makeBacking(c, size, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT | VK_BUFFER_USAGE_TRANSFER_SRC_BIT, b)) return false;
    ch.buf = b.buf; ch.mem = b.mem; ch.map = b.map; ch.size = b.size;
    // set 0：两个绑定都指向这块
    VkDescriptorSetAllocateInfo ai{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
    ai.descriptorSetCount = 1;
    ai.pSetLayouts = &c.d->set0;
    bool ok = false;
    for (auto p : c.persistentPools) {
        ai.descriptorPool = p;
        if (vkAllocateDescriptorSets(c.d->dev, &ai, &ch.set0) == VK_SUCCESS) { ok = true; break; }
    }
    if (!ok) {
        VkDescriptorPoolSize ps{VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC, 128};
        VkDescriptorPoolCreateInfo pci{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
        pci.maxSets = 64;
        pci.poolSizeCount = 1;
        pci.pPoolSizes = &ps;
        VkDescriptorPool np;
        if (vkCreateDescriptorPool(c.d->dev, &pci, nullptr, &np) != VK_SUCCESS) return false;
        c.persistentPools.push_back(np);
        ai.descriptorPool = np;
        if (vkAllocateDescriptorSets(c.d->dev, &ai, &ch.set0) != VK_SUCCESS) return false;
    }
    VkDescriptorBufferInfo bi[2] = {{ch.buf, 0, UBO_RANGE}, {ch.buf, 0, UBO_RANGE}};
    VkWriteDescriptorSet w[2]{};
    for (int k = 0; k < 2; k++) {
        w[k].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        w[k].dstSet = ch.set0;
        w[k].dstBinding = static_cast<uint32_t>(k);
        w[k].descriptorCount = 1;
        w[k].descriptorType = VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC;
        w[k].pBufferInfo = &bi[k];
    }
    vkUpdateDescriptorSets(c.d->dev, 2, w, 0, nullptr);
    f.chunks.push_back(ch);
    return true;
}

/** 在本帧的环里拿 [size] 字节；[ubo] 时末尾要留够 UBO_RANGE。 */
bool ringAlloc(Ctx& c, VkDeviceSize size, VkDeviceSize align, bool ubo, int& chunkOut, VkDeviceSize& offOut) {
    Frame& f = cur(c);
    const VkDeviceSize need = ubo ? size + UBO_RANGE : size;
    while (true) {
        if (f.chunk < f.chunks.size()) {
            Chunk& ch = f.chunks[f.chunk];
            VkDeviceSize o = (f.off + align - 1) / align * align;
            if (o + need <= ch.size) {
                chunkOut = static_cast<int>(f.chunk);
                offOut = o;
                f.off = o + size;
                return true;
            }
            f.chunk++;
            f.off = 0;
            continue;
        }
        if (!newChunk(c, f, std::max(CHUNK, need + align))) return false;
    }
}

// ---- 图像 ----

VkFormat vkFormat(Device* d, int gfmt) {
    switch (gfmt) {
        case F_R8: case F_A8: return VK_FORMAT_R8_UNORM;
        case F_RGBA16F: return VK_FORMAT_R16G16B16A16_SFLOAT;
        case F_DEPTH: return d->depthFormat;
        default: return VK_FORMAT_R8G8B8A8_UNORM;
    }
}

void barrier(Ctx& c, Image* im, VkImageLayout to, uint32_t baseLevel = 0, uint32_t levels = VK_REMAINING_MIP_LEVELS,
             VkImageLayout from = VK_IMAGE_LAYOUT_MAX_ENUM) {
    VkImageMemoryBarrier b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    b.srcAccessMask = VK_ACCESS_MEMORY_WRITE_BIT;
    b.dstAccessMask = VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT;
    b.oldLayout = from == VK_IMAGE_LAYOUT_MAX_ENUM ? im->layout : from;
    b.newLayout = to;
    b.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.image = im->image;
    b.subresourceRange.aspectMask = im->depth ? VK_IMAGE_ASPECT_DEPTH_BIT : VK_IMAGE_ASPECT_COLOR_BIT;
    b.subresourceRange.baseMipLevel = baseLevel;
    b.subresourceRange.levelCount = levels;
    b.subresourceRange.layerCount = 1;
    vkCmdPipelineBarrier(cmd(c), VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0, 0, nullptr, 0, nullptr, 1, &b);
    if (baseLevel == 0 && levels == VK_REMAINING_MIP_LEVELS) im->layout = to;
}

void toLayout(Ctx& c, Image* im, VkImageLayout to) {
    if (im->layout == to) return;
    barrier(c, im, to);
}

void destroyImage(Ctx& c, Image* im, bool deferred) {
    if (!im) return;
    // 引用这张图的帧缓冲一起拆
    const std::string tag = "#" + std::to_string(im->serial) + "#";
    for (auto it = c.framebuffers.begin(); it != c.framebuffers.end();) {
        if (it->first.find(tag) != std::string::npos) {
            VkFramebuffer fb = it->second;
            Device* d = c.d;
            if (deferred) later(c, [d, fb] { vkDestroyFramebuffer(d->dev, fb, nullptr); });
            else vkDestroyFramebuffer(d->dev, fb, nullptr);
            it = c.framebuffers.erase(it);
        } else {
            ++it;
        }
    }
    Device* d = c.d;
    VkImageView v = im->view;
    VkImage i = im->image;
    VkDeviceMemory m = im->memory;
    auto fn = [d, v, i, m] {
        if (v) vkDestroyImageView(d->dev, v, nullptr);
        if (i) vkDestroyImage(d->dev, i, nullptr);
        if (m) vkFreeMemory(d->dev, m, nullptr);
    };
    if (deferred) later(c, fn); else fn();
    delete im;
}

Image* createImage(Ctx& c, int gfmt, int w, int h, int levels, int samples) {
    Device* d = c.d;
    auto* im = new Image();
    im->gfmt = gfmt;
    im->format = vkFormat(d, gfmt);
    im->depth = gfmt == F_DEPTH;
    im->w = w < 1 ? 1 : w;
    im->h = h < 1 ? 1 : h;
    im->levels = levels;
    im->samples = samples;
    im->serial = c.nextSerial++;
    VkImageCreateInfo ici{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    ici.imageType = VK_IMAGE_TYPE_2D;
    ici.format = im->format;
    ici.extent = {static_cast<uint32_t>(im->w), static_cast<uint32_t>(im->h), 1};
    ici.mipLevels = static_cast<uint32_t>(levels);
    ici.arrayLayers = 1;
    ici.samples = static_cast<VkSampleCountFlagBits>(samples);
    ici.tiling = VK_IMAGE_TILING_OPTIMAL;
    if (im->depth) {
        ici.usage = VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
        if (samples == 1 || d->depthMsSampled) ici.usage |= VK_IMAGE_USAGE_SAMPLED_BIT; else im->sampled = false;
    } else if (samples > 1) {
        ici.usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
        im->sampled = false;
    } else {
        ici.usage = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
    }
    ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    if (vkCreateImage(d->dev, &ici, nullptr, &im->image) != VK_SUCCESS) { delete im; return nullptr; }
    VkMemoryRequirements req;
    vkGetImageMemoryRequirements(d->dev, im->image, &req);
    const int mt = memoryType(d, req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    VkMemoryAllocateInfo mai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    mai.allocationSize = req.size;
    mai.memoryTypeIndex = static_cast<uint32_t>(mt < 0 ? 0 : mt);
    if (mt < 0 || vkAllocateMemory(d->dev, &mai, nullptr, &im->memory) != VK_SUCCESS) {
        vkDestroyImage(d->dev, im->image, nullptr);
        delete im;
        return nullptr;
    }
    vkBindImageMemory(d->dev, im->image, im->memory, 0);
    VkImageViewCreateInfo vci{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
    vci.image = im->image;
    vci.viewType = VK_IMAGE_VIEW_TYPE_2D;
    vci.format = im->format;
    if (gfmt == F_A8) vci.components = {VK_COMPONENT_SWIZZLE_ZERO, VK_COMPONENT_SWIZZLE_ZERO, VK_COMPONENT_SWIZZLE_ZERO, VK_COMPONENT_SWIZZLE_R};
    vci.subresourceRange.aspectMask = im->depth ? VK_IMAGE_ASPECT_DEPTH_BIT : VK_IMAGE_ASPECT_COLOR_BIT;
    vci.subresourceRange.levelCount = static_cast<uint32_t>(levels);
    vci.subresourceRange.layerCount = 1;
    if (vkCreateImageView(d->dev, &vci, nullptr, &im->view) != VK_SUCCESS) {
        vkDestroyImage(d->dev, im->image, nullptr);
        vkFreeMemory(d->dev, im->memory, nullptr);
        delete im;
        return nullptr;
    }
    // 新图清成 0（深度清成 1），免得读到垃圾
    if (samples == 1) {
        barrier(c, im, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
        VkImageSubresourceRange r{};
        r.aspectMask = im->depth ? VK_IMAGE_ASPECT_DEPTH_BIT : VK_IMAGE_ASPECT_COLOR_BIT;
        r.levelCount = static_cast<uint32_t>(levels);
        r.layerCount = 1;
        if (im->depth) {
            VkClearDepthStencilValue v{1.0f, 0};
            vkCmdClearDepthStencilImage(cmd(c), im->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, &v, 1, &r);
        } else {
            VkClearColorValue v{};
            vkCmdClearColorImage(cmd(c), im->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, &v, 1, &r);
        }
    }
    return im;
}

VkSampler samplerFor(Ctx& c, const TexParams& p, bool depth) {
    Device* d = c.d;
    int minF = p.minF, magF = p.magF;
    if (depth && !d->depthLinear) {
        // 有些设备的深度格式不能线性过滤
        minF = GL_NEAREST;
        magF = GL_NEAREST;
    }
    const int key[] = {minF, magF, p.wrapS, p.wrapT, p.compare, p.func};
    const uint64_t h = fnv(key, sizeof key);
    auto it = d->samplers.find(h);
    if (it != d->samplers.end()) return it->second;
    auto wrap = [](int w) {
        switch (w) {
            case GL_CLAMP_TO_EDGE: return VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
            case GL_MIRRORED_REPEAT: return VK_SAMPLER_ADDRESS_MODE_MIRRORED_REPEAT;
            default: return VK_SAMPLER_ADDRESS_MODE_REPEAT;
        }
    };
    VkSamplerCreateInfo sci{VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
    sci.magFilter = magF == GL_NEAREST ? VK_FILTER_NEAREST : VK_FILTER_LINEAR;
    const bool mips = minF == GL_NEAREST_MIPMAP_NEAREST || minF == GL_LINEAR_MIPMAP_NEAREST || minF == GL_NEAREST_MIPMAP_LINEAR || minF == GL_LINEAR_MIPMAP_LINEAR;
    sci.minFilter = (minF == GL_NEAREST || minF == GL_NEAREST_MIPMAP_NEAREST || minF == GL_NEAREST_MIPMAP_LINEAR) ? VK_FILTER_NEAREST : VK_FILTER_LINEAR;
    sci.mipmapMode = (minF == GL_NEAREST_MIPMAP_LINEAR || minF == GL_LINEAR_MIPMAP_LINEAR) ? VK_SAMPLER_MIPMAP_MODE_LINEAR : VK_SAMPLER_MIPMAP_MODE_NEAREST;
    sci.addressModeU = wrap(p.wrapS);
    sci.addressModeV = wrap(p.wrapT);
    sci.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    sci.minLod = 0;
    sci.maxLod = mips ? 16.0f : 0.25f;
    sci.compareEnable = p.compare ? VK_TRUE : VK_FALSE;
    sci.compareOp = compareOp(p.func);
    sci.borderColor = VK_BORDER_COLOR_FLOAT_TRANSPARENT_BLACK;
    VkSampler s = VK_NULL_HANDLE;
    vkCreateSampler(d->dev, &sci, nullptr, &s);
    d->samplers[h] = s;
    return s;
}

// ---- 渲染流程 ----

VkRenderPass renderPass(Ctx& c, const VkFormat* cfs, int ncf, VkFormat df, int samples, VkAttachmentLoadOp cl, VkAttachmentLoadOp dl) {
    int32_t kv[MAX_COLOR + 5] = {};
    kv[0] = ncf;
    for (int k = 0; k < ncf; k++) kv[1 + k] = static_cast<int32_t>(cfs[k]);
    kv[MAX_COLOR + 1] = static_cast<int32_t>(df);
    kv[MAX_COLOR + 2] = samples;
    kv[MAX_COLOR + 3] = static_cast<int32_t>(cl);
    kv[MAX_COLOR + 4] = static_cast<int32_t>(dl);
    const uint64_t key = fnv(kv, sizeof kv);
    auto it = c.renderPasses.find(key);
    if (it != c.renderPasses.end()) return it->second;
    VkAttachmentDescription att[MAX_COLOR + 1]{};
    VkAttachmentReference cref[MAX_COLOR]{};
    VkAttachmentReference dref{0, VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL};
    uint32_t n = 0;
    VkSubpassDescription sp{};
    sp.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
    for (int k = 0; k < ncf; k++) {
        att[n].format = cfs[k];
        att[n].samples = static_cast<VkSampleCountFlagBits>(samples);
        att[n].loadOp = cl;
        att[n].storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        att[n].stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        att[n].stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        att[n].initialLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
        att[n].finalLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
        cref[k] = {n++, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
    }
    if (ncf > 0) {
        sp.colorAttachmentCount = static_cast<uint32_t>(ncf);
        sp.pColorAttachments = cref;
    }
    if (df != VK_FORMAT_UNDEFINED) {
        att[n].format = df;
        att[n].samples = static_cast<VkSampleCountFlagBits>(samples);
        att[n].loadOp = dl;
        att[n].storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        att[n].stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        att[n].stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        att[n].initialLayout = VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL;
        att[n].finalLayout = VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL;
        dref.attachment = n++;
        sp.pDepthStencilAttachment = &dref;
    }
    VkRenderPassCreateInfo rci{VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO};
    rci.attachmentCount = n;
    rci.pAttachments = att;
    rci.subpassCount = 1;
    rci.pSubpasses = &sp;
    VkRenderPass rp = VK_NULL_HANDLE;
    if (vkCreateRenderPass(c.d->dev, &rci, nullptr, &rp) != VK_SUCCESS) return VK_NULL_HANDLE;
    c.renderPasses[key] = rp;
    return rp;
}

Image* imageFor(Ctx& c, int key) {
    if (key == OUTPUT) return &c.outputs[static_cast<size_t>(c.outSlot)];
    if (key == 0) return nullptr;
    auto it = c.images.find(key);
    return it == c.images.end() ? nullptr : it->second;
}

/** 输出图这一帧第一次用：从外部队列族接回来（内容不要了）。 */
void acquireOutput(Ctx& c) {
    if (c.outputTouched) return;
    c.outputTouched = true;
    Image* im = &c.outputs[static_cast<size_t>(c.outSlot)];
    VkImageMemoryBarrier b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    b.srcAccessMask = 0;
    b.dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_COLOR_ATTACHMENT_READ_BIT;
    b.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    b.newLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
    b.srcQueueFamilyIndex = VK_QUEUE_FAMILY_FOREIGN_EXT;
    b.dstQueueFamilyIndex = c.d->family;
    b.image = im->image;
    b.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    vkCmdPipelineBarrier(cmd(c), VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, 0, 0, nullptr, 0, nullptr, 1, &b);
    im->layout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
}

void endPass(Ctx& c) {
    if (!c.inPass) return;
    VkCommandBuffer cb = cmd(c);
    vkCmdEndRenderPass(cb);
    VkMemoryBarrier mb{VK_STRUCTURE_TYPE_MEMORY_BARRIER};
    mb.srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT;
    mb.dstAccessMask = VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT;
    vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT,
                         VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0, 1, &mb, 0, nullptr, 0, nullptr);
    c.inPass = false;
    c.boundPipeline = VK_NULL_HANDLE;
}

struct ClearReq {
    bool color = false, depth = false;
    float rgba[4] = {0, 0, 0, 0};
    float z = 1.0f;
};

/** 颜色目标编号 -> 依次的颜色附件（多目标输出编号展开成几张，普通编号就一张）。 */
int colorImages(Ctx& c, int color, Image** out) {
    auto m = c.mrts.find(color);
    if (m == c.mrts.end()) {
        Image* ci = imageFor(c, color);
        if (ci && ci->depth) ci = nullptr;
        out[0] = ci;
        return ci ? 1 : 0;
    }
    int n = 0;
    for (int id : m->second) {
        Image* ci = imageFor(c, id);
        if (!ci || ci->depth || ci->output) continue;
        if (n > 0 && (ci->w != out[0]->w || ci->h != out[0]->h || ci->samples != out[0]->samples)) continue;
        out[n++] = ci;
        if (n == MAX_COLOR) break;
    }
    return n;
}

/** 这一趟有没有把 [id] 当附件（取样它就得先结束这一趟）。 */
bool passUses(Ctx& c, int id) {
    if (!c.inPass || id == 0) return false;
    if (id == c.passColor || id == c.passDepth) return true;
    auto m = c.mrts.find(c.passColor);
    if (m == c.mrts.end()) return false;
    for (int x : m->second) if (x == id) return true;
    return false;
}

bool beginPass(Ctx& c, int color, int depth, const ClearReq* clr) {
    endPass(c);
    Image* cis[MAX_COLOR] = {};
    const int nc = colorImages(c, color, cis);
    Image* ci = nc > 0 ? cis[0] : nullptr;
    Image* di = imageFor(c, depth);
    if (di && !di->depth) di = nullptr;
    if (!ci && !di) return false;
    if (ci && di && (ci->w != di->w || ci->h != di->h || ci->samples != di->samples)) di = nullptr;
    VkAttachmentLoadOp cl = VK_ATTACHMENT_LOAD_OP_LOAD, dl = VK_ATTACHMENT_LOAD_OP_LOAD;
    if (ci) {
        // 输出图这一帧第一次画：内容不要了，没人清屏就清成透明
        bool allFresh = true, outFresh = false;
        for (int k = 0; k < nc; k++) {
            Image* im = cis[k];
            const bool fresh = im->output ? !c.outputTouched : im->layout == VK_IMAGE_LAYOUT_UNDEFINED;
            if (im->output) { outFresh = fresh; acquireOutput(c); }
            if (!fresh) allFresh = false;
            toLayout(c, im, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
        }
        if ((clr && clr->color) || outFresh) cl = VK_ATTACHMENT_LOAD_OP_CLEAR;
        else if (allFresh) cl = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
    }
    if (di) {
        const bool fresh = di->layout == VK_IMAGE_LAYOUT_UNDEFINED;
        toLayout(c, di, VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
        if (clr && clr->depth) dl = VK_ATTACHMENT_LOAD_OP_CLEAR;
        else if (fresh) dl = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
    }
    VkFormat cfs[MAX_COLOR] = {};
    for (int k = 0; k < nc; k++) cfs[k] = cis[k]->format;
    const VkFormat df = di ? di->format : VK_FORMAT_UNDEFINED;
    const int samples = ci ? ci->samples : di->samples;
    const int w = ci ? ci->w : di->w;
    const int h = ci ? ci->h : di->h;
    VkRenderPass rp = renderPass(c, cfs, nc, df, samples, cl, dl);
    VkRenderPass compat = renderPass(c, cfs, nc, df, samples, VK_ATTACHMENT_LOAD_OP_LOAD, VK_ATTACHMENT_LOAD_OP_LOAD);
    if (!rp || !compat) return false;
    // 键里每张图的序号两边都带 #，拆图时按 "#序号#" 找得到
    std::string fkey = std::to_string(nc) + ":#";
    for (int k = 0; k < nc; k++) fkey += std::to_string(cis[k]->serial) + "#";
    fkey += std::to_string(di ? di->serial : 0) + "#";
    VkFramebuffer fb;
    auto it = c.framebuffers.find(fkey);
    if (it != c.framebuffers.end()) {
        fb = it->second;
    } else {
        VkImageView views[MAX_COLOR + 1];
        uint32_t n = 0;
        for (int k = 0; k < nc; k++) views[n++] = cis[k]->view;
        if (di) views[n++] = di->view;
        VkFramebufferCreateInfo fci{VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO};
        fci.renderPass = compat;
        fci.attachmentCount = n;
        fci.pAttachments = views;
        fci.width = static_cast<uint32_t>(w);
        fci.height = static_cast<uint32_t>(h);
        fci.layers = 1;
        if (vkCreateFramebuffer(c.d->dev, &fci, nullptr, &fb) != VK_SUCCESS) return false;
        c.framebuffers[fkey] = fb;
    }
    VkClearValue cv[MAX_COLOR + 1]{};
    uint32_t n = 0;
    for (int k = 0; k < nc; k++) {
        if (clr) std::memcpy(cv[n].color.float32, clr->rgba, sizeof clr->rgba);
        n++;
    }
    if (di) {
        cv[n].depthStencil = {clr ? clr->z : 1.0f, 0};
        n++;
    }
    VkRenderPassBeginInfo bi{VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO};
    bi.renderPass = rp;
    bi.framebuffer = fb;
    bi.renderArea = {{0, 0}, {static_cast<uint32_t>(w), static_cast<uint32_t>(h)}};
    bi.clearValueCount = n;
    bi.pClearValues = cv;
    vkCmdBeginRenderPass(cmd(c), &bi, VK_SUBPASS_CONTENTS_INLINE);
    c.inPass = true;
    c.passColor = color;
    c.passDepth = depth;
    c.passW = w;
    c.passH = h;
    c.passFlip = ci && ci->output;
    c.passCFmt = ci ? cfs[0] : VK_FORMAT_UNDEFINED;
    for (int k = 0; k < MAX_COLOR; k++) c.passCFmts[k] = k < nc ? cfs[k] : VK_FORMAT_UNDEFINED;
    c.passCCount = nc;
    c.passDFmt = df;
    c.passSamples = samples;
    c.boundPipeline = VK_NULL_HANDLE;
    return true;
}

/** GL 的矩形（左下原点）换成这一趟的 Vulkan 矩形。 */
VkRect2D glRect(Ctx& c, int x, int y, int w, int h) {
    int top = c.passFlip ? c.passH - (y + h) : y;
    int x0 = std::max(0, x), y0 = std::max(0, top);
    int x1 = std::min(c.passW, x + w), y1 = std::min(c.passH, top + h);
    if (x1 < x0) x1 = x0;
    if (y1 < y0) y1 = y0;
    return {{x0, y0}, {static_cast<uint32_t>(x1 - x0), static_cast<uint32_t>(y1 - y0)}};
}

void setViewport(Ctx& c, const int* vp) {
    VkViewport v;
    v.x = static_cast<float>(vp[0]);
    v.width = static_cast<float>(vp[2]);
    if (c.passFlip) {
        v.y = static_cast<float>(c.passH - vp[1]);
        v.height = -static_cast<float>(vp[3]);
    } else {
        v.y = static_cast<float>(vp[1]);
        v.height = static_cast<float>(vp[3]);
    }
    v.minDepth = 0;
    v.maxDepth = 1;
    vkCmdSetViewport(cmd(c), 0, 1, &v);
}

void pushFlip(Ctx& c, VkPipelineLayout layout) {
    float pc[4] = {c.passFlip ? static_cast<float>(c.passH) : 0.0f, c.passFlip ? -1.0f : 1.0f, 0, 0};
    vkCmdPushConstants(cmd(c), layout, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof pc, pc);
}

// ---- 管线 ----

struct InputDesc {
    int loc;
    VkFormat format;
    uint32_t stride;
    bool instance;
};

VkPipeline pipeline(Ctx& c, Program* p, VkShaderModule vs, VkShaderModule fs, uint32_t samplerCount, int mode, bool blend,
                    int srcRGB, int dstRGB, int srcA, int dstA, int eqRGB, int eqA, bool depthTest, bool depthWrite, int depthFunc,
                    bool cull, const InputDesc* inputs, int nInputs) {
    struct Key {
        uint64_t uid;
        int32_t cf[MAX_COLOR], ncf, df, samples, mode, blend, srcRGB, dstRGB, srcA, dstA, eqRGB, eqA, dt, dw, func, cull, flip, n;
    } k;
    std::memset(&k, 0, sizeof k);
    k.uid = p ? p->uid : ((uint64_t)(fs) ^ ((uint64_t)(vs) << 1) ^ 0x8000000000000000ull);  // 句柄在 32 位上是整数，在 64 位上是指针
    for (int q = 0; q < MAX_COLOR; q++) k.cf[q] = c.passCFmts[q];
    k.ncf = c.passCCount; k.df = c.passDFmt; k.samples = c.passSamples; k.mode = mode; k.blend = blend;
    k.srcRGB = srcRGB; k.dstRGB = dstRGB; k.srcA = srcA; k.dstA = dstA; k.eqRGB = eqRGB; k.eqA = eqA;
    k.dt = depthTest; k.dw = depthWrite; k.func = depthFunc; k.cull = cull; k.flip = c.passFlip; k.n = nInputs;
    std::string key(reinterpret_cast<const char*>(&k), sizeof k);
    for (int i = 0; i < nInputs; i++) {
        const int32_t v[4] = {inputs[i].loc, inputs[i].format, static_cast<int32_t>(inputs[i].stride), inputs[i].instance};
        key.append(reinterpret_cast<const char*>(v), sizeof v);
    }
    auto it = c.pipelines.find(key);
    if (it != c.pipelines.end()) return it->second;

    VkPipelineShaderStageCreateInfo st[2]{};
    st[0].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    st[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
    st[0].module = vs;
    st[0].pName = "main";
    st[1] = st[0];
    st[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
    st[1].module = fs;

    std::vector<VkVertexInputBindingDescription> binds(static_cast<size_t>(nInputs));
    std::vector<VkVertexInputAttributeDescription> attrs(static_cast<size_t>(nInputs));
    for (int i = 0; i < nInputs; i++) {
        binds[i] = {static_cast<uint32_t>(i), inputs[i].stride, inputs[i].instance ? VK_VERTEX_INPUT_RATE_INSTANCE : VK_VERTEX_INPUT_RATE_VERTEX};
        attrs[i] = {static_cast<uint32_t>(inputs[i].loc), static_cast<uint32_t>(i), inputs[i].format, 0};
    }
    VkPipelineVertexInputStateCreateInfo vi{VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO};
    vi.vertexBindingDescriptionCount = static_cast<uint32_t>(nInputs);
    vi.pVertexBindingDescriptions = binds.data();
    vi.vertexAttributeDescriptionCount = static_cast<uint32_t>(nInputs);
    vi.pVertexAttributeDescriptions = attrs.data();
    VkPipelineInputAssemblyStateCreateInfo ia{VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO};
    ia.topology = topology(mode);
    VkPipelineViewportStateCreateInfo vp{VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO};
    vp.viewportCount = 1;
    vp.scissorCount = 1;
    VkPipelineRasterizationStateCreateInfo rs{VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO};
    rs.polygonMode = VK_POLYGON_MODE_FILL;
    rs.cullMode = cull ? VK_CULL_MODE_BACK_BIT : VK_CULL_MODE_NONE;
    // GL 的逆时针为正面：翻转的目标上照搬，不翻的目标上反过来
    rs.frontFace = c.passFlip ? VK_FRONT_FACE_COUNTER_CLOCKWISE : VK_FRONT_FACE_CLOCKWISE;
    rs.lineWidth = 1.0f;
    VkPipelineMultisampleStateCreateInfo ms{VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO};
    ms.rasterizationSamples = static_cast<VkSampleCountFlagBits>(c.passSamples);
    VkPipelineDepthStencilStateCreateInfo ds{VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO};
    ds.depthTestEnable = depthTest && c.passDFmt != VK_FORMAT_UNDEFINED;
    ds.depthWriteEnable = depthTest && depthWrite && c.passDFmt != VK_FORMAT_UNDEFINED;
    ds.depthCompareOp = compareOp(depthFunc);
    VkPipelineColorBlendAttachmentState cba{};
    cba.blendEnable = blend;
    cba.srcColorBlendFactor = blendFactor(srcRGB);
    cba.dstColorBlendFactor = blendFactor(dstRGB);
    cba.colorBlendOp = blendOp(eqRGB);
    cba.srcAlphaBlendFactor = blendFactor(srcA);
    cba.dstAlphaBlendFactor = blendFactor(dstA);
    cba.alphaBlendOp = blendOp(eqA);
    cba.colorWriteMask = 0xF;
    VkPipelineColorBlendAttachmentState cbas[MAX_COLOR];
    for (int q = 0; q < MAX_COLOR; q++) cbas[q] = cba;
    VkPipelineColorBlendStateCreateInfo cb{VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO};
    cb.attachmentCount = static_cast<uint32_t>(c.passCCount);
    cb.pAttachments = cbas;
    const VkDynamicState dyn[] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR};
    VkPipelineDynamicStateCreateInfo dy{VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO};
    dy.dynamicStateCount = 2;
    dy.pDynamicStates = dyn;
    VkGraphicsPipelineCreateInfo gci{VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO};
    gci.stageCount = 2;
    gci.pStages = st;
    gci.pVertexInputState = &vi;
    gci.pInputAssemblyState = &ia;
    gci.pViewportState = &vp;
    gci.pRasterizationState = &rs;
    gci.pMultisampleState = &ms;
    gci.pDepthStencilState = &ds;
    gci.pColorBlendState = &cb;
    gci.pDynamicState = &dy;
    gci.layout = c.d->layouts[samplerCount];
    gci.renderPass = renderPass(c, c.passCFmts, c.passCCount, c.passDFmt, c.passSamples, VK_ATTACHMENT_LOAD_OP_LOAD, VK_ATTACHMENT_LOAD_OP_LOAD);
    VkPipeline pl = VK_NULL_HANDLE;
    if (vkCreateGraphicsPipelines(c.d->dev, c.d->pipelineCache, 1, &gci, nullptr, &pl) != VK_SUCCESS) {
        LOGW("pipeline creation failed (mode %d, inputs %d)", mode, nInputs);
        pl = VK_NULL_HANDLE;
    }
    c.pipelines[key] = pl;
    return pl;
}

// ---- 纹理描述符 ----

VkDescriptorSet textureSet(Ctx& c, uint32_t n, Image* const* imgs, const VkSampler* samplers) {
    Frame& f = cur(c);
    std::string key(reinterpret_cast<const char*>(&n), sizeof n);
    for (uint32_t i = 0; i < n; i++) {
        key.append(reinterpret_cast<const char*>(&imgs[i]->view), sizeof(VkImageView));
        key.append(reinterpret_cast<const char*>(&samplers[i]), sizeof(VkSampler));
    }
    auto it = f.sets.find(key);
    if (it != f.sets.end()) return it->second;
    VkDescriptorSetAllocateInfo ai{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
    ai.descriptorSetCount = 1;
    ai.pSetLayouts = &c.d->set1[n];
    VkDescriptorSet set = VK_NULL_HANDLE;
    while (true) {
        if (f.pool < f.pools.size()) {
            ai.descriptorPool = f.pools[f.pool];
            if (vkAllocateDescriptorSets(c.d->dev, &ai, &set) == VK_SUCCESS) break;
            f.pool++;
            continue;
        }
        VkDescriptorPoolSize ps{VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 4096};
        VkDescriptorPoolCreateInfo pci{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
        pci.maxSets = 512;
        pci.poolSizeCount = 1;
        pci.pPoolSizes = &ps;
        VkDescriptorPool np;
        if (vkCreateDescriptorPool(c.d->dev, &pci, nullptr, &np) != VK_SUCCESS) return VK_NULL_HANDLE;
        f.pools.push_back(np);
    }
    std::vector<VkDescriptorImageInfo> ii(n);
    std::vector<VkWriteDescriptorSet> w(n);
    for (uint32_t i = 0; i < n; i++) {
        ii[i] = {samplers[i], imgs[i]->view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
        w[i] = {VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
        w[i].dstSet = set;
        w[i].dstBinding = i;
        w[i].descriptorCount = 1;
        w[i].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
        w[i].pImageInfo = &ii[i];
    }
    if (n) vkUpdateDescriptorSets(c.d->dev, n, w.data(), 0, nullptr);
    f.sets[key] = set;
    return set;
}

// ---- 命令流读取 ----

struct Reader {
    const uint8_t* p;
    const uint8_t* end;
    bool ok = true;
    int32_t i() {
        if (end - p < 4) { ok = false; return 0; }
        int32_t v;
        std::memcpy(&v, p, 4);
        p += 4;
        return v;
    }
    float f() {
        if (end - p < 4) { ok = false; return 0; }
        float v;
        std::memcpy(&v, p, 4);
        p += 4;
        return v;
    }
    const uint8_t* bytes(size_t n) {
        const size_t n4 = (n + 3) & ~static_cast<size_t>(3);
        if (static_cast<size_t>(end - p) < n4) { ok = false; return nullptr; }
        const uint8_t* r = p;
        p += n4;
        return r;
    }
};

// ---- 上传 ----

bool upload(Ctx& c, Image* im, int x, int y, int w, int h, int rowLen, const uint8_t* data, size_t len) {
    if (!data || len == 0 || im->samples > 1) return true;
    int chunk;
    VkDeviceSize off;
    if (!ringAlloc(c, len, 16, false, chunk, off)) return false;
    Chunk& ch = cur(c).chunks[static_cast<size_t>(chunk)];
    std::memcpy(ch.map + off, data, len);
    endPass(c);
    toLayout(c, im, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
    VkBufferImageCopy r{};
    r.bufferOffset = off;
    r.bufferRowLength = static_cast<uint32_t>(rowLen > w ? rowLen : 0);
    r.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
    r.imageOffset = {x, y, 0};
    r.imageExtent = {static_cast<uint32_t>(w), static_cast<uint32_t>(h), 1};
    vkCmdCopyBufferToImage(cmd(c), ch.buf, im->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &r);
    toLayout(c, im, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
    return true;
}

bool genMips(Ctx& c, int id) {
    auto it = c.images.find(id);
    if (it == c.images.end()) return true;
    Image* im = it->second;
    if (im->depth || im->samples > 1 || im->output) return true;
    endPass(c);
    int levels = 1;
    for (int s = std::max(im->w, im->h); s > 1; s >>= 1) levels++;
    if (levels == 1) return true;
    if (im->levels != levels) {
        // 换成带完整 mip 链的图，把第 0 层拷过去
        Image* ni = createImage(c, im->gfmt, im->w, im->h, levels, 1);
        if (!ni) return false;
        toLayout(c, im, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
        barrier(c, ni, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
        VkImageCopy cp{};
        cp.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        cp.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        cp.extent = {static_cast<uint32_t>(im->w), static_cast<uint32_t>(im->h), 1};
        vkCmdCopyImage(cmd(c), im->image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, ni->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &cp);
        destroyImage(c, im, true);
        it->second = ni;
        im = ni;
    } else {
        toLayout(c, im, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
    }
    // 现在全部层都在 TRANSFER_DST
    int w = im->w, h = im->h;
    for (int l = 1; l < levels; l++) {
        barrier(c, im, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, static_cast<uint32_t>(l - 1), 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
        const int nw = std::max(1, w / 2), nh = std::max(1, h / 2);
        VkImageBlit b{};
        b.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, static_cast<uint32_t>(l - 1), 0, 1};
        b.srcOffsets[1] = {w, h, 1};
        b.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, static_cast<uint32_t>(l), 0, 1};
        b.dstOffsets[1] = {nw, nh, 1};
        vkCmdBlitImage(cmd(c), im->image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, im->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &b, VK_FILTER_LINEAR);
        w = nw;
        h = nh;
    }
    // 0..L-2 层在 TRANSFER_SRC，最后一层在 TRANSFER_DST
    barrier(c, im, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, 0, static_cast<uint32_t>(levels - 1), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
    barrier(c, im, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, static_cast<uint32_t>(levels - 1), 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
    im->layout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    return true;
}

// ---- 内置的全屏拷贝 / 深度解析 ----

const char* FULL_VS =
    "#version 310 es\n"
    "layout(location = 0) out highp vec2 vUv;\n"
    "void main() {\n"
    "    highp vec2 p = vec2(float((gl_VertexIndex << 1) & 2), float(gl_VertexIndex & 2));\n"
    "    vUv = p;\n"
    "    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);\n"
    "}\n";

const char* COPY_FS =
    "#version 310 es\n"
    "precision highp float;\n"
    "layout(set = 1, binding = 0) uniform highp sampler2D uSrc;\n"
    "layout(location = 0) in highp vec2 vUv;\n"
    "layout(location = 0) out vec4 outColor;\n"
    "void main() { outColor = texture(uSrc, vUv); }\n";

const char* DEPTH_FS =
    "#version 310 es\n"
    "precision highp float;\n"
    "layout(set = 1, binding = 0) uniform highp sampler2DMS uSrc;\n"
    "void main() { gl_FragDepth = texelFetch(uSrc, ivec2(gl_FragCoord.xy), 0).r; }\n";

/** 把 [src]（单采样）铺满当前的 [target] 趟（输出面时上下翻）。 */
bool drawCopy(Ctx& c, Image* src, int target, int depthTarget, VkShaderModule fs, int dx0, int dy0, int dx1, int dy1, bool linear) {
    if (!c.fullVs || !fs) return false;
    endPass(c);
    toLayout(c, src, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
    if (!beginPass(c, target, depthTarget, nullptr)) return false;
    const bool depthOnly = c.passCFmt == VK_FORMAT_UNDEFINED;
    VkPipeline pl = pipeline(c, nullptr, c.fullVs, fs, 1, 4, false, 1, 0, 1, 0, 0x8006, 0x8006, depthOnly, depthOnly, 0x0207, false, nullptr, 0);
    if (!pl) return false;
    VkCommandBuffer cb = cmd(c);
    vkCmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, pl);
    c.boundPipeline = pl;
    const int vp[4] = {std::min(dx0, dx1), std::min(dy0, dy1), std::abs(dx1 - dx0), std::abs(dy1 - dy0)};
    if (vp[2] <= 0 || vp[3] <= 0) return true;
    setViewport(c, vp);
    VkRect2D sc = glRect(c, vp[0], vp[1], vp[2], vp[3]);
    vkCmdSetScissor(cb, 0, 1, &sc);
    TexParams tp;
    tp.minF = linear ? GL_LINEAR : GL_NEAREST;
    tp.magF = tp.minF;
    tp.wrapS = tp.wrapT = GL_CLAMP_TO_EDGE;
    VkSampler s = samplerFor(c, tp, src->depth);
    VkDescriptorSet set = textureSet(c, 1, &src, &s);
    if (!set) return false;
    vkCmdBindDescriptorSets(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, c.d->layouts[1], 1, 1, &set, 0, nullptr);
    pushFlip(c, c.d->layouts[1]);
    vkCmdDraw(cb, 3, 1, 0, 0);
    return true;
}

// ---- 命令处理 ----

bool doTexImage(Ctx& c, Reader& r) {
    const int id = r.i(), fmt = r.i(), w = r.i(), h = r.i(), rowLen = r.i(), len = r.i();
    const uint8_t* data = len > 0 ? r.bytes(static_cast<size_t>(len)) : nullptr;
    if (!r.ok) return false;
    Image* im = nullptr;
    auto it = c.images.find(id);
    if (it != c.images.end()) im = it->second;
    if (!im || im->w != w || im->h != h || im->gfmt != fmt || im->samples != 1) {
        endPass(c);
        if (im) destroyImage(c, im, true);
        im = createImage(c, fmt, w, h, 1, 1);
        if (!im) { c.images.erase(id); return false; }
        c.images[id] = im;
    }
    if (data) {
        const int bpp = (fmt == F_R8 || fmt == F_A8) ? 1 : 4;
        size_t need = static_cast<size_t>(std::max(rowLen, w)) * static_cast<size_t>(h - 1) * bpp + static_cast<size_t>(w) * bpp;
        if (need > static_cast<size_t>(len)) need = static_cast<size_t>(len);
        return upload(c, im, 0, 0, w, h, rowLen, data, need);
    }
    return true;
}

bool doTexSub(Ctx& c, Reader& r) {
    const int id = r.i(), x = r.i(), y = r.i(), w = r.i(), h = r.i(), rowLen = r.i(), len = r.i();
    const uint8_t* data = r.bytes(static_cast<size_t>(len));
    if (!r.ok) return false;
    Image* im = imageFor(c, id);
    if (!im || im->output) return true;
    if (x < 0 || y < 0 || x + w > im->w || y + h > im->h) return true;
    return upload(c, im, x, y, w, h, rowLen, data, static_cast<size_t>(len));
}

bool doBufData(Ctx& c, Reader& r) {
    const int id = r.i(), size = r.i(), len = r.i();
    const uint8_t* data = len > 0 ? r.bytes(static_cast<size_t>(len)) : nullptr;
    if (!r.ok) return false;
    Buf& b = c.bufs[id];
    b.size = static_cast<VkDeviceSize>(size < 4 ? 4 : size);
    Backing* bk = writable(c, b, b.size, false);
    if (!bk) return false;
    if (data) std::memcpy(bk->map, data, std::min(static_cast<size_t>(len), static_cast<size_t>(bk->size)));
    else std::memset(bk->map, 0, static_cast<size_t>(b.size));
    return true;
}

bool doBufSub(Ctx& c, Reader& r) {
    const int id = r.i(), off = r.i(), size = r.i();
    const uint8_t* data = r.bytes(static_cast<size_t>(size));
    if (!r.ok) return false;
    auto it = c.bufs.find(id);
    if (it == c.bufs.end() || it->second.cur < 0) return true;
    Buf& b = it->second;
    if (off < 0 || static_cast<VkDeviceSize>(off) + static_cast<VkDeviceSize>(size) > b.size) return true;
    const bool whole = off == 0 && static_cast<VkDeviceSize>(size) >= b.size;
    Backing* bk = writable(c, b, b.size, !whole);
    if (!bk) return false;
    std::memcpy(bk->map + off, data, static_cast<size_t>(size));
    return true;
}

bool doClear(Ctx& c, Reader& r) {
    const int color = r.i(), depth = r.i(), flags = r.i();
    ClearReq q;
    for (float& v : q.rgba) v = r.f();
    q.z = r.f();
    const int scOn = r.i();
    int sc[4];
    for (int& v : sc) v = r.i();
    if (!r.ok) return false;
    q.color = flags & 1;
    q.depth = (flags & 2) != 0;
    Image* cis[MAX_COLOR] = {};
    Image* ci = colorImages(c, color, cis) > 0 ? cis[0] : nullptr;
    Image* di = imageFor(c, depth);
    if (di && !di->depth) di = nullptr;
    if (!ci && !di) return true;
    const int tw = ci ? ci->w : di->w, th = ci ? ci->h : di->h;
    const bool partial = scOn && (sc[0] > 0 || sc[1] > 0 || sc[0] + sc[2] < tw || sc[1] + sc[3] < th);
    if (c.inPass && c.passColor == color && c.passDepth == depth) {
        // 已经在这一趟里：直接清
    } else if (!partial) {
        return beginPass(c, color, depth, &q) || true;
    } else if (!beginPass(c, color, depth, nullptr)) {
        return true;
    }
    VkClearAttachment att[MAX_COLOR + 1]{};
    uint32_t n = 0;
    if (q.color) for (int k = 0; k < c.passCCount; k++) {
        att[n].aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
        att[n].colorAttachment = static_cast<uint32_t>(k);
        std::memcpy(att[n].clearValue.color.float32, q.rgba, sizeof q.rgba);
        n++;
    }
    if (q.depth && c.passDFmt != VK_FORMAT_UNDEFINED) {
        att[n].aspectMask = VK_IMAGE_ASPECT_DEPTH_BIT;
        att[n].clearValue.depthStencil = {q.z, 0};
        n++;
    }
    if (!n) return true;
    VkClearRect rect{};
    rect.rect = scOn ? glRect(c, sc[0], sc[1], sc[2], sc[3]) : VkRect2D{{0, 0}, {static_cast<uint32_t>(c.passW), static_cast<uint32_t>(c.passH)}};
    rect.layerCount = 1;
    if (rect.rect.extent.width && rect.rect.extent.height) vkCmdClearAttachments(cmd(c), n, att, 1, &rect);
    return true;
}

Image* scratchFor(Ctx& c, Image* like) {
    if (c.scratch && (c.scratch->w != like->w || c.scratch->h != like->h || c.scratch->format != like->format)) {
        endPass(c);
        destroyImage(c, c.scratch, true);
        c.scratch = nullptr;
    }
    if (!c.scratch) c.scratch = createImage(c, like->gfmt == F_DEPTH ? F_RGBA8 : like->gfmt, like->w, like->h, 1, 1);
    return c.scratch;
}

bool doBlit(Ctx& c, Reader& r) {
    const int sc = r.i(), sd = r.i(), dc = r.i(), dd = r.i(), flags = r.i();
    int s[4], d[4];
    for (int& v : s) v = r.i();
    for (int& v : d) v = r.i();
    const bool linear = r.i() != 0;
    if (!r.ok) return false;
    endPass(c);
    if (flags & 1) {
        Image* src = imageFor(c, sc);
        Image* dst = imageFor(c, dc);
        if (src && dst && !src->output && !src->depth && !dst->depth) {
            Image* from = src;
            if (src->samples > 1) {
                // 先解析到一张单采样图
                Image* tmp = dst->output || dst->samples != 1 || dst->format != src->format || dst->w != src->w || dst->h != src->h ? scratchFor(c, src) : dst;
                if (!tmp) return false;
                toLayout(c, src, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
                toLayout(c, tmp, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
                VkImageResolve rv{};
                rv.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
                rv.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
                rv.extent = {static_cast<uint32_t>(src->w), static_cast<uint32_t>(src->h), 1};
                vkCmdResolveImage(cmd(c), src->image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, tmp->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &rv);
                from = tmp;
            }
            if (from != dst) {
                if (dst->output) {
                    if (!drawCopy(c, from, OUTPUT, 0, c.copyFs, d[0], d[1], d[2], d[3], linear)) return false;
                    endPass(c);
                } else {
                    toLayout(c, from, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
                    toLayout(c, dst, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
                    VkImageBlit b{};
                    b.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
                    b.srcOffsets[0] = {s[0], s[1], 0};
                    b.srcOffsets[1] = {s[2], s[3], 1};
                    b.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
                    b.dstOffsets[0] = {d[0], d[1], 0};
                    b.dstOffsets[1] = {d[2], d[3], 1};
                    vkCmdBlitImage(cmd(c), from->image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, dst->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &b,
                                   linear ? VK_FILTER_LINEAR : VK_FILTER_NEAREST);
                }
            }
        }
    }
    if (flags & 2) {
        Image* src = imageFor(c, sd);
        Image* dst = imageFor(c, dd);
        if (src && dst && src->depth && dst->depth && src != dst) {
            if (src->samples > 1) {
                if (src->sampled && dst->samples == 1 && dst->w == src->w && dst->h == src->h) {
                    if (!drawCopy(c, src, 0, dd, c.depthFs, 0, 0, dst->w, dst->h, false)) return false;
                    endPass(c);
                }
            } else if (src->w == dst->w && src->h == dst->h) {
                toLayout(c, src, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
                toLayout(c, dst, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
                VkImageCopy cp{};
                cp.srcSubresource = {VK_IMAGE_ASPECT_DEPTH_BIT, 0, 0, 1};
                cp.dstSubresource = {VK_IMAGE_ASPECT_DEPTH_BIT, 0, 0, 1};
                cp.extent = {static_cast<uint32_t>(src->w), static_cast<uint32_t>(src->h), 1};
                vkCmdCopyImage(cmd(c), src->image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, dst->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &cp);
            }
        }
    }
    return true;
}

bool doDraw(Ctx& c, Reader& r) {
    const int progId = r.i(), color = r.i(), depth = r.i();
    int vp[4];
    for (int& v : vp) v = r.i();
    const int scOn = r.i();
    int sc[4];
    for (int& v : sc) v = r.i();
    const int mode = r.i();
    const int blend = r.i(), srcRGB = r.i(), dstRGB = r.i(), srcA = r.i(), dstA = r.i(), eqRGB = r.i(), eqA = r.i();
    const int depthTest = r.i(), depthWrite = r.i(), depthFunc = r.i();
    const int cull = r.i();
    const int nIn = r.i();
    if (!r.ok || nIn < 0 || nIn > 16) return false;
    struct In { int loc, buf, size, type, norm, stride, offset, divisor; } ins[16];
    for (int k = 0; k < nIn; k++) {
        In& x = ins[k];
        x.loc = r.i(); x.buf = r.i(); x.size = r.i(); x.type = r.i(); x.norm = r.i(); x.stride = r.i(); x.offset = r.i(); x.divisor = r.i();
    }
    const int ibuf = r.i(), itype = r.i(), ioff = r.i();
    const int first = r.i(), count = r.i(), instances = r.i();
    const int nSamp = r.i();
    if (!r.ok || nSamp < 0 || nSamp > 64) return false;
    int tex[64];
    for (int k = 0; k < nSamp; k++) tex[k] = r.i();
    const int vsLen = r.i();
    const uint8_t* vsData = vsLen > 0 ? r.bytes(static_cast<size_t>(vsLen)) : nullptr;
    const int fsLen = r.i();
    const uint8_t* fsData = fsLen > 0 ? r.bytes(static_cast<size_t>(fsLen)) : nullptr;
    if (!r.ok) return false;

    auto pit = c.progs.find(progId);
    if (pit == c.progs.end()) return true;
    Program* p = pit->second;
    if (vsData && p->vsData.size() == static_cast<size_t>(vsLen)) std::memcpy(p->vsData.data(), vsData, static_cast<size_t>(vsLen));
    if (fsData && p->fsData.size() == static_cast<size_t>(fsLen)) std::memcpy(p->fsData.data(), fsData, static_cast<size_t>(fsLen));
    if (static_cast<uint32_t>(nSamp) != p->samplers || p->samplers > MAX_SAMPLER_BINDINGS) return true;
    if (vp[2] <= 0 || vp[3] <= 0) return true;

    // 要取样的图
    Image* imgs[MAX_SAMPLER_BINDINGS];
    VkSampler samps[MAX_SAMPLER_BINDINGS];
    bool needTransition = false;
    for (int k = 0; k < nSamp; k++) {
        Image* im = tex[k] ? imageFor(c, tex[k]) : nullptr;
        if (!im || !im->sampled || im->samples > 1 || im->output) im = c.dummy;
        imgs[k] = im;
        auto pp = c.params.find(tex[k]);
        samps[k] = samplerFor(c, pp != c.params.end() ? pp->second : TexParams{}, im->depth);
        const bool attached = passUses(c, tex[k]);
        if (!attached && im->layout != VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL) needTransition = true;
    }
    const bool sameTarget = c.inPass && c.passColor == color && c.passDepth == depth;
    if (!sameTarget || needTransition) {
        endPass(c);
        for (int k = 0; k < nSamp; k++) toLayout(c, imgs[k], VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
        if (!beginPass(c, color, depth, nullptr)) return true;
    }

    // 顶点输入
    InputDesc desc[16];
    VkBuffer vbufs[16];
    VkDeviceSize voffs[16];
    for (int k = 0; k < nIn; k++) {
        const In& x = ins[k];
        Backing* bk = nullptr;
        if (x.buf) {
            auto bit = c.bufs.find(x.buf);
            if (bit != c.bufs.end() && bit->second.cur >= 0) bk = &bit->second.backs[static_cast<size_t>(bit->second.cur)];
        }
        if (bk) {
            bk->lastUse = c.serial;
            desc[k] = {x.loc, attribFormat(x.size, x.type, x.norm != 0),
                       static_cast<uint32_t>(x.stride > 0 ? x.stride : x.size * typeBytes(x.type)), x.divisor > 0};
            vbufs[k] = bk->buf;
            voffs[k] = static_cast<VkDeviceSize>(x.offset);
        } else {
            desc[k] = {x.loc, VK_FORMAT_R32G32B32A32_SFLOAT, 0, false};
            vbufs[k] = c.zero.buf;
            voffs[k] = 0;
        }
    }

    VkPipeline pl = pipeline(c, p, p->vs, p->fs, p->samplers, mode, blend != 0, srcRGB, dstRGB, srcA, dstA, eqRGB, eqA,
                             depthTest != 0, depthWrite != 0, depthFunc, cull != 0, desc, nIn);
    if (!pl) return true;
    VkCommandBuffer cb = cmd(c);
    VkPipelineLayout layout = c.d->layouts[p->samplers];
    if (pl != c.boundPipeline) {
        vkCmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, pl);
        c.boundPipeline = pl;
    }
    setViewport(c, vp);
    VkRect2D rect = scOn ? glRect(c, sc[0], sc[1], sc[2], sc[3]) : VkRect2D{{0, 0}, {static_cast<uint32_t>(c.passW), static_cast<uint32_t>(c.passH)}};
    if (rect.extent.width == 0 || rect.extent.height == 0) return true;
    vkCmdSetScissor(cb, 0, 1, &rect);
    pushFlip(c, layout);

    // uniform：这一帧第一次用或改过就重新放进环里（两块放同一个分块，共用一个描述符集）
    if (vsData || fsData || p->placedSerial != c.serial || p->placedChunk < 0) {
        const VkDeviceSize align = std::max<VkDeviceSize>(16, c.d->props.limits.minUniformBufferOffsetAlignment);
        const VkDeviceSize vsSize = (p->vsUbo + align - 1) / align * align;
        const VkDeviceSize total = vsSize + std::max<VkDeviceSize>(p->fsUbo, 16);
        int chunk;
        VkDeviceSize off;
        if (!ringAlloc(c, total, align, true, chunk, off)) return false;
        Chunk& ch = cur(c).chunks[static_cast<size_t>(chunk)];
        if (p->vsUbo) std::memcpy(ch.map + off, p->vsData.data(), p->vsUbo);
        if (p->fsUbo) std::memcpy(ch.map + off + vsSize, p->fsData.data(), p->fsUbo);
        p->placedSerial = c.serial;
        p->placedChunk = chunk;
        p->vsOff = static_cast<uint32_t>(off);
        p->fsOff = static_cast<uint32_t>(off + vsSize);
    }
    Chunk& ch = cur(c).chunks[static_cast<size_t>(p->placedChunk)];
    const uint32_t dyn[2] = {p->vsOff, p->fsOff};
    vkCmdBindDescriptorSets(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, layout, 0, 1, &ch.set0, 2, dyn);
    if (nSamp > 0) {
        VkDescriptorSet set = textureSet(c, p->samplers, imgs, samps);
        if (!set) return false;
        vkCmdBindDescriptorSets(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, layout, 1, 1, &set, 0, nullptr);
    }
    if (nIn > 0) vkCmdBindVertexBuffers(cb, 0, static_cast<uint32_t>(nIn), vbufs, voffs);
    if (ibuf) {
        auto bit = c.bufs.find(ibuf);
        if (bit == c.bufs.end() || bit->second.cur < 0) return true;
        Backing& bk = bit->second.backs[static_cast<size_t>(bit->second.cur)];
        bk.lastUse = c.serial;
        vkCmdBindIndexBuffer(cb, bk.buf, static_cast<VkDeviceSize>(ioff), itype == GL_UNSIGNED_INT ? VK_INDEX_TYPE_UINT32 : VK_INDEX_TYPE_UINT16);
        vkCmdDrawIndexed(cb, static_cast<uint32_t>(count), static_cast<uint32_t>(instances), 0, 0, 0);
    } else {
        vkCmdDraw(cb, static_cast<uint32_t>(count), static_cast<uint32_t>(instances), static_cast<uint32_t>(first), 0);
    }
    return true;
}

bool exec(Ctx& c, const uint8_t* data, size_t len) {
    Reader r{data, data + len};
    while (r.ok && r.p < r.end) {
        const int op = r.i();
        bool ok = true;
        switch (op) {
            case OP_TEX_IMAGE: ok = doTexImage(c, r); break;
            case OP_TEX_SUB: ok = doTexSub(c, r); break;
            case OP_TEX_PARAM: {
                const int id = r.i();
                TexParams& p = c.params[id];
                p.minF = r.i(); p.magF = r.i(); p.wrapS = r.i(); p.wrapT = r.i(); p.compare = r.i(); p.func = r.i();
                break;
            }
            case OP_TEX_MIPMAP: ok = genMips(c, r.i()); break;
            case OP_IMAGE_DELETE: {
                const int id = r.i();
                auto it = c.images.find(id);
                if (it != c.images.end()) {
                    if (passUses(c, id)) endPass(c);
                    destroyImage(c, it->second, true);
                    c.images.erase(it);
                }
                c.params.erase(id);
                break;
            }
            case OP_BUF_DATA: ok = doBufData(c, r); break;
            case OP_BUF_SUB: ok = doBufSub(c, r); break;
            case OP_BUF_DELETE: {
                const int id = r.i();
                auto it = c.bufs.find(id);
                if (it != c.bufs.end()) {
                    Device* d = c.d;
                    auto backs = it->second.backs;
                    later(c, [d, backs]() mutable { for (auto& b : backs) freeBacking(d, b); });
                    c.bufs.erase(it);
                }
                break;
            }
            case OP_RB_STORAGE: {
                const int key = r.i(), fmt = r.i(), w = r.i(), h = r.i(), samples = r.i();
                if (!r.ok) return false;
                auto it = c.images.find(key);
                Image* old = it != c.images.end() ? it->second : nullptr;
                if (!old || old->w != w || old->h != h || old->gfmt != fmt || old->samples != samples) {
                    endPass(c);
                    if (old) destroyImage(c, old, true);
                    Image* im = createImage(c, fmt, w, h, 1, samples < 1 ? 1 : samples > c.d->maxSamples ? c.d->maxSamples : samples);
                    if (!im) { c.images.erase(key); ok = false; break; }
                    c.images[key] = im;
                }
                break;
            }
            case OP_PROG_DELETE: {
                const int id = r.i();
                auto it = c.progs.find(id);
                if (it != c.progs.end()) {
                    Program* p = it->second;
                    Device* d = c.d;
                    later(c, [d, p] {
                        if (p->vs) vkDestroyShaderModule(d->dev, p->vs, nullptr);
                        if (p->fs) vkDestroyShaderModule(d->dev, p->fs, nullptr);
                        delete p;
                    });
                    c.progs.erase(it);
                }
                break;
            }
            case OP_MRT: {
                const int key = r.i(), n = r.i();
                if (!r.ok || n < 0 || n > MAX_COLOR) return false;
                std::vector<int> ids(static_cast<size_t>(n));
                for (int k = 0; k < n; k++) ids[static_cast<size_t>(k)] = r.i();
                if (!r.ok) return false;
                if (c.inPass && c.passColor == key) endPass(c);
                c.mrts[key] = std::move(ids);
                break;
            }
            case OP_CLEAR: ok = doClear(c, r); break;
            case OP_DRAW: ok = doDraw(c, r); break;
            case OP_BLIT: ok = doBlit(c, r); break;
            default:
                LOGW("unknown op %d", op);
                return false;
        }
        if (!ok || !r.ok) return false;
    }
    return r.ok;
}

// ---- 帧 ----

void resetFrame(Ctx& c, Frame& f) {
    if (f.submitted) {
        vkWaitForFences(c.d->dev, 1, &f.fence, VK_TRUE, UINT64_MAX);
        vkResetFences(c.d->dev, 1, &f.fence);
        f.submitted = false;
        if (f.serial > c.completed) c.completed = f.serial;
    }
    for (auto& g : f.garbage) g();
    f.garbage.clear();
    f.chunk = 0;
    f.off = 0;
    for (auto p : f.pools) vkResetDescriptorPool(c.d->dev, p, 0);
    f.pool = 0;
    f.sets.clear();
}

/** 结束并提交当前帧；返回这一帧的输出槽，失败 -2。 */
int submit(Ctx& c) {
    endPass(c);
    if (!c.outputTouched) {
        ClearReq q;
        q.color = true;
        if (!beginPass(c, OUTPUT, 0, &q)) return -2;
        endPass(c);
    }
    Image* out = &c.outputs[static_cast<size_t>(c.outSlot)];
    VkImageMemoryBarrier b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    b.srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
    b.dstAccessMask = 0;
    b.oldLayout = out->layout;
    b.newLayout = VK_IMAGE_LAYOUT_GENERAL;
    b.srcQueueFamilyIndex = c.d->family;
    b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_FOREIGN_EXT;
    b.image = out->image;
    b.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    VkCommandBuffer cb = cmd(c);
    vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, 0, 0, nullptr, 0, nullptr, 1, &b);
    out->layout = VK_IMAGE_LAYOUT_UNDEFINED;
    Frame& f = cur(c);
    if (vkEndCommandBuffer(cb) != VK_SUCCESS) return -2;
    f.recording = false;
    VkSubmitInfo si{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    si.commandBufferCount = 1;
    si.pCommandBuffers = &f.cmd;
    if (vkQueueSubmit(c.d->queue, 1, &si, f.fence) != VK_SUCCESS) return -2;
    f.submitted = true;
    f.outSlot = c.outSlot;
    const int slot = c.outSlot;
    // 下一帧
    c.serial++;
    c.outSlot = static_cast<int>(c.serial % c.outputs.size());
    c.outputTouched = false;
    return slot;
}

int endFrame(Ctx& c) {
    if (c.failed) return -2;
    if (submit(c) == -2) { c.failed = true; return -2; }
    // 等上一帧（它的槽就是下一帧要用的）
    Frame& prev = cur(c);
    if (!prev.submitted) { resetFrame(c, prev); return -1; }
    const int slot = prev.outSlot;
    resetFrame(c, prev);
    return slot;
}

int finish(Ctx& c) {
    if (c.failed) return -2;
    Frame& last = c.frames[(c.serial + OUT_FRAMES - 1) % OUT_FRAMES];
    if (!last.submitted) return -1;
    const int slot = last.outSlot;
    vkWaitForFences(c.d->dev, 1, &last.fence, VK_TRUE, UINT64_MAX);
    if (last.serial > c.completed) c.completed = last.serial;
    return slot;
}

void destroyCtx(Ctx* c) {
    if (!c) return;
    Device* d = c->d;
    if (d && d->dev) {
        vkDeviceWaitIdle(d->dev);
        for (auto& f : c->frames) {
            f.submitted = false;
            for (auto& g : f.garbage) g();
            f.garbage.clear();
            for (auto& ch : f.chunks) {
                Backing b;
                b.buf = ch.buf; b.mem = ch.mem; b.map = ch.map;
                freeBacking(d, b);
            }
            for (auto p : f.pools) vkDestroyDescriptorPool(d->dev, p, nullptr);
            if (f.fence) vkDestroyFence(d->dev, f.fence, nullptr);
        }
        for (auto p : c->persistentPools) vkDestroyDescriptorPool(d->dev, p, nullptr);
        for (auto& kv : c->images) destroyImage(*c, kv.second, false);
        c->images.clear();
        if (c->dummy) destroyImage(*c, c->dummy, false);
        if (c->scratch) destroyImage(*c, c->scratch, false);
        for (auto& o : c->outputs) {
            if (o.view) vkDestroyImageView(d->dev, o.view, nullptr);
            if (o.image) vkDestroyImage(d->dev, o.image, nullptr);
            if (o.memory) vkFreeMemory(d->dev, o.memory, nullptr);
        }
        for (auto& kv : c->framebuffers) vkDestroyFramebuffer(d->dev, kv.second, nullptr);
        for (auto& kv : c->pipelines) if (kv.second) vkDestroyPipeline(d->dev, kv.second, nullptr);
        for (auto& kv : c->renderPasses) vkDestroyRenderPass(d->dev, kv.second, nullptr);
        for (auto& kv : c->bufs) for (auto& b : kv.second.backs) freeBacking(d, b);
        for (auto& kv : c->progs) {
            if (kv.second->vs) vkDestroyShaderModule(d->dev, kv.second->vs, nullptr);
            if (kv.second->fs) vkDestroyShaderModule(d->dev, kv.second->fs, nullptr);
            delete kv.second;
        }
        if (c->fullVs) vkDestroyShaderModule(d->dev, c->fullVs, nullptr);
        if (c->copyFs) vkDestroyShaderModule(d->dev, c->copyFs, nullptr);
        if (c->depthFs) vkDestroyShaderModule(d->dev, c->depthFs, nullptr);
        freeBacking(d, c->zero);
        if (c->pool) vkDestroyCommandPool(d->dev, c->pool, nullptr);
    }
    for (auto a : c->ahbs) AHardwareBuffer_release(a);
    delete c;
    std::lock_guard<std::mutex> lock(gDeviceLock);
    if (d && --d->refs == 0) {
        destroyDevice(d);
        gDevice = nullptr;
    }
}

bool importOutput(Ctx& c, AHardwareBuffer* ahb, Image& out) {
    Device* d = c.d;
    VkAndroidHardwareBufferFormatPropertiesANDROID fp{VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_FORMAT_PROPERTIES_ANDROID};
    VkAndroidHardwareBufferPropertiesANDROID pr{VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID};
    pr.pNext = &fp;
    if (d->getAhbProps(d->dev, ahb, &pr) != VK_SUCCESS) return false;
    VkExternalMemoryImageCreateInfo ext{VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO};
    ext.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;
    VkImageCreateInfo ici{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    ici.pNext = &ext;
    ici.imageType = VK_IMAGE_TYPE_2D;
    ici.format = VK_FORMAT_R8G8B8A8_UNORM;
    ici.extent = {static_cast<uint32_t>(c.width), static_cast<uint32_t>(c.height), 1};
    ici.mipLevels = 1;
    ici.arrayLayers = 1;
    ici.samples = VK_SAMPLE_COUNT_1_BIT;
    ici.tiling = VK_IMAGE_TILING_OPTIMAL;
    ici.usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
    ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    if (vkCreateImage(d->dev, &ici, nullptr, &out.image) != VK_SUCCESS) return false;
    VkImportAndroidHardwareBufferInfoANDROID imp{VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID};
    imp.buffer = ahb;
    VkMemoryDedicatedAllocateInfo ded{VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO};
    ded.pNext = &imp;
    ded.image = out.image;
    VkMemoryAllocateInfo mai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    mai.pNext = &ded;
    mai.allocationSize = pr.allocationSize;
    int mt = -1;
    for (uint32_t i = 0; i < 32; i++) if (pr.memoryTypeBits & (1u << i)) { mt = static_cast<int>(i); break; }
    if (mt < 0) return false;
    mai.memoryTypeIndex = static_cast<uint32_t>(mt);
    if (vkAllocateMemory(d->dev, &mai, nullptr, &out.memory) != VK_SUCCESS) return false;
    if (vkBindImageMemory(d->dev, out.image, out.memory, 0) != VK_SUCCESS) return false;
    VkImageViewCreateInfo vci{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
    vci.image = out.image;
    vci.viewType = VK_IMAGE_VIEW_TYPE_2D;
    vci.format = VK_FORMAT_R8G8B8A8_UNORM;
    vci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    if (vkCreateImageView(d->dev, &vci, nullptr, &out.view) != VK_SUCCESS) return false;
    out.format = VK_FORMAT_R8G8B8A8_UNORM;
    out.gfmt = F_RGBA8;
    out.w = c.width;
    out.h = c.height;
    out.output = true;
    out.sampled = false;
    out.serial = c.nextSerial++;
    return true;
}

Ctx* createCtx(JNIEnv* env, jobjectArray buffers, int width, int height, const char* cacheDir) {
    Device* d;
    {
        std::lock_guard<std::mutex> lock(gDeviceLock);
        if (!gDevice) gDevice = createDevice();
        if (!gDevice) return nullptr;
        d = gDevice;
        d->refs++;
        if (cacheDir && *cacheDir && d->cacheDir.empty()) d->cacheDir = cacheDir;
    }
    auto* c = new Ctx();
    c->d = d;
    c->width = width;
    c->height = height;
    const jsize n = env->GetArrayLength(buffers);
    c->outputs.resize(static_cast<size_t>(n));
    bool ok = n >= 2;
    for (jsize i = 0; i < n && ok; i++) {
        jobject hb = env->GetObjectArrayElement(buffers, i);
        AHardwareBuffer* ahb = hb ? AHardwareBuffer_fromHardwareBuffer(env, hb) : nullptr;
        if (hb) env->DeleteLocalRef(hb);
        if (!ahb) { ok = false; break; }
        AHardwareBuffer_acquire(ahb);
        c->ahbs.push_back(ahb);
        ok = importOutput(*c, ahb, c->outputs[static_cast<size_t>(i)]);
    }
    if (ok) {
        VkCommandPoolCreateInfo pci{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
        pci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
        pci.queueFamilyIndex = d->family;
        ok = vkCreateCommandPool(d->dev, &pci, nullptr, &c->pool) == VK_SUCCESS;
    }
    for (auto& f : c->frames) {
        if (!ok) break;
        VkCommandBufferAllocateInfo ai{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
        ai.commandPool = c->pool;
        ai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        ai.commandBufferCount = 1;
        ok = vkAllocateCommandBuffers(d->dev, &ai, &f.cmd) == VK_SUCCESS;
        VkFenceCreateInfo fci{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
        ok = ok && vkCreateFence(d->dev, &fci, nullptr, &f.fence) == VK_SUCCESS;
    }
    if (ok) {
        ok = makeBacking(*c, 64, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT, c->zero);
        if (ok) {
            std::memset(c->zero.map, 0, 64);
            const float one = 1.0f;
            std::memcpy(c->zero.map + 12, &one, 4);
        }
    }
    if (ok) {
        c->dummy = createImage(*c, F_RGBA8, 1, 1, 1, 1);
        ok = c->dummy != nullptr;
        if (ok) toLayout(*c, c->dummy, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
    }
    if (ok) {
        std::string log;
        ok = shaderModule(d, true, FULL_VS, c->fullVs, log) && shaderModule(d, false, COPY_FS, c->copyFs, log);
        if (!ok) LOGW("builtin shaders: %s", log.c_str());
        if (ok && !shaderModule(d, false, DEPTH_FS, c->depthFs, log)) c->depthFs = VK_NULL_HANDLE;
    }
    if (!ok) {
        destroyCtx(c);
        return nullptr;
    }
    c->outSlot = static_cast<int>(c->serial % c->outputs.size());
    return c;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_olbyine_music_ui_lyricfx_GxVkNative_nativeGxCreate(JNIEnv* env, jclass, jobjectArray buffers, jint width, jint height, jstring cacheDir) {
    const char* dir = cacheDir ? env->GetStringUTFChars(cacheDir, nullptr) : nullptr;
    Ctx* c = createCtx(env, buffers, width, height, dir);
    if (dir) env->ReleaseStringUTFChars(cacheDir, dir);
    return reinterpret_cast<jlong>(c);
}

JNIEXPORT jintArray JNICALL Java_com_olbyine_music_ui_lyricfx_GxVkNative_nativeGxInfo(JNIEnv* env, jclass, jlong ctx) {
    auto* c = reinterpret_cast<Ctx*>(ctx);
    jint v[2] = {4096, 1};
    if (c) {
        v[0] = static_cast<jint>(c->d->props.limits.maxImageDimension2D);
        v[1] = c->d->maxSamples;
    }
    jintArray a = env->NewIntArray(2);
    env->SetIntArrayRegion(a, 0, 2, v);
    return a;
}

JNIEXPORT jstring JNICALL Java_com_olbyine_music_ui_lyricfx_GxVkNative_nativeGxProgram(JNIEnv* env, jclass, jlong ctx, jint id, jstring vs, jstring fs,
                                                                                       jint samplers, jint vsUbo, jint fsUbo) {
    auto* c = reinterpret_cast<Ctx*>(ctx);
    if (!c) return env->NewStringUTF("no context");
    if (samplers < 0 || static_cast<uint32_t>(samplers) > MAX_SAMPLER_BINDINGS) return env->NewStringUTF("too many samplers");
    if (vsUbo < 0 || fsUbo < 0 || static_cast<VkDeviceSize>(vsUbo) > UBO_RANGE || static_cast<VkDeviceSize>(fsUbo) > UBO_RANGE) {
        return env->NewStringUTF("uniform block too large");
    }
    const char* v = env->GetStringUTFChars(vs, nullptr);
    const char* f = env->GetStringUTFChars(fs, nullptr);
    std::string vsrc(v), fsrc(f);
    env->ReleaseStringUTFChars(vs, v);
    env->ReleaseStringUTFChars(fs, f);
    auto* p = new Program();
    std::string log;
    if (!shaderModule(c->d, true, vsrc, p->vs, log) || !shaderModule(c->d, false, fsrc, p->fs, log)) {
        if (p->vs) vkDestroyShaderModule(c->d->dev, p->vs, nullptr);
        delete p;
        LOGW("program %d: %s", id, log.c_str());
        return env->NewStringUTF(log.empty() ? "compile failed" : log.c_str());
    }
    p->samplers = static_cast<uint32_t>(samplers);
    p->vsUbo = static_cast<uint32_t>(vsUbo);
    p->fsUbo = static_cast<uint32_t>(fsUbo);
    p->vsData.assign(static_cast<size_t>(vsUbo), 0);
    p->fsData.assign(static_cast<size_t>(fsUbo), 0);
    p->uid = c->nextUid++;
    auto it = c->progs.find(id);
    if (it != c->progs.end()) {
        Program* old = it->second;
        Device* d = c->d;
        later(*c, [d, old] {
            if (old->vs) vkDestroyShaderModule(d->dev, old->vs, nullptr);
            if (old->fs) vkDestroyShaderModule(d->dev, old->fs, nullptr);
            delete old;
        });
    }
    c->progs[id] = p;
    return nullptr;
}

JNIEXPORT jboolean JNICALL Java_com_olbyine_music_ui_lyricfx_GxVkNative_nativeGxExec(JNIEnv* env, jclass, jlong ctx, jobject buf, jint len) {
    auto* c = reinterpret_cast<Ctx*>(ctx);
    if (!c || c->failed) return JNI_FALSE;
    auto* data = static_cast<const uint8_t*>(env->GetDirectBufferAddress(buf));
    if (!data || len < 0) return JNI_FALSE;
    if (!exec(*c, data, static_cast<size_t>(len))) {
        LOGW("command stream failed");
        c->failed = true;
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

JNIEXPORT jint JNICALL Java_com_olbyine_music_ui_lyricfx_GxVkNative_nativeGxEndFrame(JNIEnv*, jclass, jlong ctx) {
    auto* c = reinterpret_cast<Ctx*>(ctx);
    return c ? endFrame(*c) : -2;
}

JNIEXPORT jint JNICALL Java_com_olbyine_music_ui_lyricfx_GxVkNative_nativeGxFinish(JNIEnv*, jclass, jlong ctx) {
    auto* c = reinterpret_cast<Ctx*>(ctx);
    return c ? finish(*c) : -2;
}

JNIEXPORT void JNICALL Java_com_olbyine_music_ui_lyricfx_GxVkNative_nativeGxDestroy(JNIEnv*, jclass, jlong ctx) {
    destroyCtx(reinterpret_cast<Ctx*>(ctx));
}

}  // extern "C"
