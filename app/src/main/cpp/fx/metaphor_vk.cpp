// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Vulkan port for olbyine, AGPL-3.0.
// 隐喻（metaphor）的 Vulkan 后端（试验）。Kotlin 那边（FxMetaphor.kt 的 MetaScene）照旧算镜头、形状和字形布景，
// 这里只负责画：墨场（两张附件，加法混合）→ 显影（网点印刷）→ present 到 ImageReader 的 Surface。
// 只要 Vulkan 1.0 + VK_KHR_swapchain；每帧画完等 fence 再 present，交给界面线程的那张图一定是画好的。
#define VK_USE_PLATFORM_ANDROID_KHR 1
#include <android/log.h>
#include <android/native_window_jni.h>
#include <jni.h>
#include <vulkan/vulkan.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <unordered_map>
#include <vector>

#define LOG_TAG "FxVk"
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace {

const uint32_t kGlyphVert[] = {
#include "glyph.vert.inc"
};
const uint32_t kGlyphFrag[] = {
#include "glyph.frag.inc"
};
const uint32_t kShapeVert[] = {
#include "shape.vert.inc"
};
const uint32_t kShapeFrag[] = {
#include "shape.frag.inc"
};
const uint32_t kDevelopVert[] = {
#include "develop.vert.inc"
};
const uint32_t kDevelopFrag[] = {
#include "develop.frag.inc"
};

// 和 MetaphorPlan.kt / FxMetaphor.kt 对齐
constexpr int kMetaStride = 10;      // META_STRIDE
constexpr int kMetaCapacity = 1024;  // META_CAPACITY
constexpr int kGlyphFloats = 15;     // META_GLYPH_FLOATS
constexpr int kParams = 45;          // META_VK_PARAMS
constexpr uint32_t kMaxSets = 32;

#define VK_TRY(expr)                                              \
    do {                                                          \
        VkResult r_ = (expr);                                     \
        if (r_ != VK_SUCCESS) {                                   \
            LOGW("%s failed: %d (%s:%d)", #expr, r_, __FILE__, __LINE__); \
            return false;                                         \
        }                                                         \
    } while (0)

struct Buffer {
    VkBuffer buffer = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    void* mapped = nullptr;
    VkDeviceSize size = 0;
};

struct Image {
    VkImage image = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkImageView view = VK_NULL_HANDLE;
};

struct GlyphSet {
    Image atlas;
    Buffer vertices;
    Buffer indices;
    VkDescriptorSet descriptor = VK_NULL_HANDLE;
};

struct GlyphPush {
    float viewProj[16];
    float time, reveal, melt, pop, shakeTime, wobble;
};

struct ShapePush {
    float viewProj[16];
    float timeWobble[4];
    float accent[4];
};

struct DevelopPush {
    float a[4];
    float b[4];
    float c[4];
    float paper[4];
    float ink[4];
    float accent[4];
    float tone[4];
};

static_assert(sizeof(GlyphPush) == 88, "glyph push constants");
static_assert(sizeof(ShapePush) == 96, "shape push constants");
static_assert(sizeof(DevelopPush) == 112, "develop push constants");

struct Ctx {
    ANativeWindow* window = nullptr;
    VkInstance instance = VK_NULL_HANDLE;
    VkSurfaceKHR surface = VK_NULL_HANDLE;
    VkPhysicalDevice gpu = VK_NULL_HANDLE;
    VkPhysicalDeviceMemoryProperties memory{};
    VkDevice device = VK_NULL_HANDLE;
    uint32_t family = 0;
    VkQueue queue = VK_NULL_HANDLE;

    VkSwapchainKHR swapchain = VK_NULL_HANDLE;
    VkFormat swapFormat = VK_FORMAT_UNDEFINED;
    VkExtent2D extent{};
    std::vector<VkImage> swapImages;
    std::vector<VkImageView> swapViews;
    std::vector<VkFramebuffer> swapFramebuffers;

    VkFormat fieldFormat = VK_FORMAT_R8G8B8A8_UNORM;
    Image field[2];
    VkFramebuffer fieldFramebuffer = VK_NULL_HANDLE;
    VkRenderPass fieldPass = VK_NULL_HANDLE;
    VkRenderPass developPass = VK_NULL_HANDLE;

    VkSampler atlasSampler = VK_NULL_HANDLE;
    VkSampler fieldSampler = VK_NULL_HANDLE;
    VkDescriptorSetLayout glyphSetLayout = VK_NULL_HANDLE;
    VkDescriptorSetLayout developSetLayout = VK_NULL_HANDLE;
    VkDescriptorPool pool = VK_NULL_HANDLE;
    VkDescriptorSet developSet = VK_NULL_HANDLE;
    VkPipelineLayout glyphLayout = VK_NULL_HANDLE;
    VkPipelineLayout shapeLayout = VK_NULL_HANDLE;
    VkPipelineLayout developLayout = VK_NULL_HANDLE;
    VkPipeline glyphPipeline = VK_NULL_HANDLE;
    VkPipeline shapePipeline = VK_NULL_HANDLE;
    VkPipeline developPipeline = VK_NULL_HANDLE;

    Buffer quad;
    Buffer quadIndices;
    Buffer instances;

    VkCommandPool commandPool = VK_NULL_HANDLE;
    VkCommandBuffer cmd = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    VkSemaphore acquired = VK_NULL_HANDLE;

    std::unordered_map<int, GlyphSet> sets;
    int nextSet = 1;
};

// ---------------------------------------------------------------------------------------------
// 内存、缓冲、图像

bool findMemory(Ctx& c, uint32_t bits, VkMemoryPropertyFlags want, uint32_t* out) {
    for (uint32_t i = 0; i < c.memory.memoryTypeCount; i++) {
        if ((bits & (1u << i)) && (c.memory.memoryTypes[i].propertyFlags & want) == want) {
            *out = i;
            return true;
        }
    }
    return false;
}

bool createBuffer(Ctx& c, VkDeviceSize size, VkBufferUsageFlags usage, Buffer& b) {
    VkBufferCreateInfo info{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
    info.size = size;
    info.usage = usage;
    info.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    VK_TRY(vkCreateBuffer(c.device, &info, nullptr, &b.buffer));
    VkMemoryRequirements req;
    vkGetBufferMemoryRequirements(c.device, b.buffer, &req);
    VkMemoryAllocateInfo alloc{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    alloc.allocationSize = req.size;
    if (!findMemory(c, req.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT, &alloc.memoryTypeIndex)) return false;
    VK_TRY(vkAllocateMemory(c.device, &alloc, nullptr, &b.memory));
    VK_TRY(vkBindBufferMemory(c.device, b.buffer, b.memory, 0));
    VK_TRY(vkMapMemory(c.device, b.memory, 0, VK_WHOLE_SIZE, 0, &b.mapped));
    b.size = size;
    return true;
}

void destroyBuffer(Ctx& c, Buffer& b) {
    if (b.mapped) vkUnmapMemory(c.device, b.memory);
    if (b.buffer) vkDestroyBuffer(c.device, b.buffer, nullptr);
    if (b.memory) vkFreeMemory(c.device, b.memory, nullptr);
    b = Buffer{};
}

bool createImage(Ctx& c, uint32_t w, uint32_t h, uint32_t mips, VkFormat format, VkImageUsageFlags usage, Image& img) {
    VkImageCreateInfo info{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    info.imageType = VK_IMAGE_TYPE_2D;
    info.format = format;
    info.extent = {w, h, 1};
    info.mipLevels = mips;
    info.arrayLayers = 1;
    info.samples = VK_SAMPLE_COUNT_1_BIT;
    info.tiling = VK_IMAGE_TILING_OPTIMAL;
    info.usage = usage;
    info.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    info.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    VK_TRY(vkCreateImage(c.device, &info, nullptr, &img.image));
    VkMemoryRequirements req;
    vkGetImageMemoryRequirements(c.device, img.image, &req);
    VkMemoryAllocateInfo alloc{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    alloc.allocationSize = req.size;
    if (!findMemory(c, req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, &alloc.memoryTypeIndex) &&
        !findMemory(c, req.memoryTypeBits, 0, &alloc.memoryTypeIndex)) return false;
    VK_TRY(vkAllocateMemory(c.device, &alloc, nullptr, &img.memory));
    VK_TRY(vkBindImageMemory(c.device, img.image, img.memory, 0));
    VkImageViewCreateInfo view{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
    view.image = img.image;
    view.viewType = VK_IMAGE_VIEW_TYPE_2D;
    view.format = format;
    view.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, mips, 0, 1};
    VK_TRY(vkCreateImageView(c.device, &view, nullptr, &img.view));
    return true;
}

void destroyImage(Ctx& c, Image& img) {
    if (img.view) vkDestroyImageView(c.device, img.view, nullptr);
    if (img.image) vkDestroyImage(c.device, img.image, nullptr);
    if (img.memory) vkFreeMemory(c.device, img.memory, nullptr);
    img = Image{};
}

void barrier(VkCommandBuffer cmd, VkImage image, uint32_t mip, uint32_t count, VkImageLayout from, VkImageLayout to,
             VkAccessFlags srcAccess, VkAccessFlags dstAccess, VkPipelineStageFlags srcStage, VkPipelineStageFlags dstStage) {
    VkImageMemoryBarrier b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    b.oldLayout = from;
    b.newLayout = to;
    b.srcAccessMask = srcAccess;
    b.dstAccessMask = dstAccess;
    b.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.image = image;
    b.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, mip, count, 0, 1};
    vkCmdPipelineBarrier(cmd, srcStage, dstStage, 0, 0, nullptr, 0, nullptr, 1, &b);
}

// ---------------------------------------------------------------------------------------------
// 设备与交换链

bool createDevice(Ctx& c) {
    VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    app.pApplicationName = "olbyine";
    app.pEngineName = "lyricfx";
    app.apiVersion = VK_API_VERSION_1_0;
    const char* instanceExt[] = {VK_KHR_SURFACE_EXTENSION_NAME, VK_KHR_ANDROID_SURFACE_EXTENSION_NAME};
    VkInstanceCreateInfo ii{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    ii.pApplicationInfo = &app;
    ii.enabledExtensionCount = 2;
    ii.ppEnabledExtensionNames = instanceExt;
    VK_TRY(vkCreateInstance(&ii, nullptr, &c.instance));

    VkAndroidSurfaceCreateInfoKHR si{VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR};
    si.window = c.window;
    VK_TRY(vkCreateAndroidSurfaceKHR(c.instance, &si, nullptr, &c.surface));

    uint32_t count = 0;
    VK_TRY(vkEnumeratePhysicalDevices(c.instance, &count, nullptr));
    if (count == 0) return false;
    std::vector<VkPhysicalDevice> gpus(count);
    VK_TRY(vkEnumeratePhysicalDevices(c.instance, &count, gpus.data()));
    for (VkPhysicalDevice gpu : gpus) {
        uint32_t families = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(gpu, &families, nullptr);
        std::vector<VkQueueFamilyProperties> props(families);
        vkGetPhysicalDeviceQueueFamilyProperties(gpu, &families, props.data());
        for (uint32_t i = 0; i < families; i++) {
            VkBool32 present = VK_FALSE;
            vkGetPhysicalDeviceSurfaceSupportKHR(gpu, i, c.surface, &present);
            if ((props[i].queueFlags & VK_QUEUE_GRAPHICS_BIT) && present) {
                c.gpu = gpu;
                c.family = i;
                break;
            }
        }
        if (c.gpu) break;
    }
    if (!c.gpu) {
        LOGW("no Vulkan queue can draw and present");
        return false;
    }
    vkGetPhysicalDeviceMemoryProperties(c.gpu, &c.memory);

    float priority = 1.0f;
    VkDeviceQueueCreateInfo qi{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
    qi.queueFamilyIndex = c.family;
    qi.queueCount = 1;
    qi.pQueuePriorities = &priority;
    const char* deviceExt[] = {VK_KHR_SWAPCHAIN_EXTENSION_NAME};
    VkDeviceCreateInfo di{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
    di.queueCreateInfoCount = 1;
    di.pQueueCreateInfos = &qi;
    di.enabledExtensionCount = 1;
    di.ppEnabledExtensionNames = deviceExt;
    VK_TRY(vkCreateDevice(c.gpu, &di, nullptr, &c.device));
    vkGetDeviceQueue(c.device, c.family, 0, &c.queue);
    return true;
}

bool createSwapchain(Ctx& c, uint32_t width, uint32_t height) {
    VkSurfaceCapabilitiesKHR caps;
    VK_TRY(vkGetPhysicalDeviceSurfaceCapabilitiesKHR(c.gpu, c.surface, &caps));
    c.extent = caps.currentExtent.width == UINT32_MAX ? VkExtent2D{width, height} : caps.currentExtent;
    if (c.extent.width == 0 || c.extent.height == 0) c.extent = {width, height};

    uint32_t n = 0;
    VK_TRY(vkGetPhysicalDeviceSurfaceFormatsKHR(c.gpu, c.surface, &n, nullptr));
    if (n == 0) return false;
    std::vector<VkSurfaceFormatKHR> formats(n);
    VK_TRY(vkGetPhysicalDeviceSurfaceFormatsKHR(c.gpu, c.surface, &n, formats.data()));
    // ImageReader 是 RGBA_8888：用 UNORM（GLES 版也是线性写入，不做 sRGB 编码）
    VkSurfaceFormatKHR chosen = formats[0];
    for (const auto& f : formats) {
        if (f.format == VK_FORMAT_R8G8B8A8_UNORM) { chosen = f; break; }
    }
    c.swapFormat = chosen.format;

    uint32_t modes = 0;
    VK_TRY(vkGetPhysicalDeviceSurfacePresentModesKHR(c.gpu, c.surface, &modes, nullptr));
    std::vector<VkPresentModeKHR> presentModes(modes);
    VK_TRY(vkGetPhysicalDeviceSurfacePresentModesKHR(c.gpu, c.surface, &modes, presentModes.data()));
    // MAILBOX ≈ GLES 版的 eglSwapInterval(0)：不等界面线程取走，新的一帧顶掉旧的
    VkPresentModeKHR mode = VK_PRESENT_MODE_FIFO_KHR;
    for (VkPresentModeKHR m : presentModes) {
        if (m == VK_PRESENT_MODE_MAILBOX_KHR) mode = m;
    }

    uint32_t images = std::max(caps.minImageCount, 2u);
    if (caps.maxImageCount > 0) images = std::min(images, caps.maxImageCount);

    VkCompositeAlphaFlagBitsKHR alpha = VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR;
    for (VkCompositeAlphaFlagBitsKHR a : {VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR, VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR,
                                          VK_COMPOSITE_ALPHA_PRE_MULTIPLIED_BIT_KHR, VK_COMPOSITE_ALPHA_POST_MULTIPLIED_BIT_KHR}) {
        if (caps.supportedCompositeAlpha & a) { alpha = a; break; }
    }

    VkSwapchainCreateInfoKHR sc{VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR};
    sc.surface = c.surface;
    sc.minImageCount = images;
    sc.imageFormat = chosen.format;
    sc.imageColorSpace = chosen.colorSpace;
    sc.imageExtent = c.extent;
    sc.imageArrayLayers = 1;
    sc.imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
    sc.imageSharingMode = VK_SHARING_MODE_EXCLUSIVE;
    sc.preTransform = (caps.supportedTransforms & VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR) ? VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR : caps.currentTransform;
    sc.compositeAlpha = alpha;
    sc.presentMode = mode;
    sc.clipped = VK_FALSE;
    VK_TRY(vkCreateSwapchainKHR(c.device, &sc, nullptr, &c.swapchain));

    uint32_t got = 0;
    VK_TRY(vkGetSwapchainImagesKHR(c.device, c.swapchain, &got, nullptr));
    c.swapImages.resize(got);
    VK_TRY(vkGetSwapchainImagesKHR(c.device, c.swapchain, &got, c.swapImages.data()));
    c.swapViews.resize(got, VK_NULL_HANDLE);
    for (uint32_t i = 0; i < got; i++) {
        VkImageViewCreateInfo view{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
        view.image = c.swapImages[i];
        view.viewType = VK_IMAGE_VIEW_TYPE_2D;
        view.format = c.swapFormat;
        view.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        VK_TRY(vkCreateImageView(c.device, &view, nullptr, &c.swapViews[i]));
    }
    return true;
}

// ---------------------------------------------------------------------------------------------
// 渲染通道、管线

bool createPasses(Ctx& c) {
    // 墨场：能往半浮点里加法混合就用半浮点（GLES 版同样的退路）
    VkFormatProperties fp;
    vkGetPhysicalDeviceFormatProperties(c.gpu, VK_FORMAT_R16G16B16A16_SFLOAT, &fp);
    const VkFormatFeatureFlags need = VK_FORMAT_FEATURE_COLOR_ATTACHMENT_BLEND_BIT | VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT;
    c.fieldFormat = (fp.optimalTilingFeatures & need) == need ? VK_FORMAT_R16G16B16A16_SFLOAT : VK_FORMAT_R8G8B8A8_UNORM;

    VkAttachmentDescription fa[2]{};
    for (auto& a : fa) {
        a.format = c.fieldFormat;
        a.samples = VK_SAMPLE_COUNT_1_BIT;
        a.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
        a.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        a.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        a.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        a.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        a.finalLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    }
    VkAttachmentReference fr[2] = {{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL}, {1, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL}};
    VkSubpassDescription fs{};
    fs.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
    fs.colorAttachmentCount = 2;
    fs.pColorAttachments = fr;
    VkSubpassDependency fd[2]{};
    fd[0].srcSubpass = VK_SUBPASS_EXTERNAL;
    fd[0].dstSubpass = 0;
    fd[0].srcStageMask = VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT;
    fd[0].dstStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
    fd[0].srcAccessMask = 0;
    fd[0].dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
    fd[1].srcSubpass = 0;
    fd[1].dstSubpass = VK_SUBPASS_EXTERNAL;
    fd[1].srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
    fd[1].dstStageMask = VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT;
    fd[1].srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
    fd[1].dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
    VkRenderPassCreateInfo fi{VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO};
    fi.attachmentCount = 2;
    fi.pAttachments = fa;
    fi.subpassCount = 1;
    fi.pSubpasses = &fs;
    fi.dependencyCount = 2;
    fi.pDependencies = fd;
    VK_TRY(vkCreateRenderPass(c.device, &fi, nullptr, &c.fieldPass));

    VkAttachmentDescription da{};
    da.format = c.swapFormat;
    da.samples = VK_SAMPLE_COUNT_1_BIT;
    da.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
    da.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
    da.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
    da.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
    da.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    da.finalLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
    VkAttachmentReference dr{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
    VkSubpassDescription ds{};
    ds.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
    ds.colorAttachmentCount = 1;
    ds.pColorAttachments = &dr;
    VkSubpassDependency dd{};
    dd.srcSubpass = VK_SUBPASS_EXTERNAL;
    dd.dstSubpass = 0;
    dd.srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
    dd.dstStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
    dd.srcAccessMask = 0;
    dd.dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
    VkRenderPassCreateInfo di{VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO};
    di.attachmentCount = 1;
    di.pAttachments = &da;
    di.subpassCount = 1;
    di.pSubpasses = &ds;
    di.dependencyCount = 1;
    di.pDependencies = &dd;
    VK_TRY(vkCreateRenderPass(c.device, &di, nullptr, &c.developPass));

    for (auto& f : c.field) {
        if (!createImage(c, c.extent.width, c.extent.height, 1, c.fieldFormat,
                         VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT, f)) return false;
    }
    VkImageView fieldViews[2] = {c.field[0].view, c.field[1].view};
    VkFramebufferCreateInfo fb{VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO};
    fb.renderPass = c.fieldPass;
    fb.attachmentCount = 2;
    fb.pAttachments = fieldViews;
    fb.width = c.extent.width;
    fb.height = c.extent.height;
    fb.layers = 1;
    VK_TRY(vkCreateFramebuffer(c.device, &fb, nullptr, &c.fieldFramebuffer));

    c.swapFramebuffers.resize(c.swapViews.size(), VK_NULL_HANDLE);
    for (size_t i = 0; i < c.swapViews.size(); i++) {
        VkFramebufferCreateInfo sf{VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO};
        sf.renderPass = c.developPass;
        sf.attachmentCount = 1;
        sf.pAttachments = &c.swapViews[i];
        sf.width = c.extent.width;
        sf.height = c.extent.height;
        sf.layers = 1;
        VK_TRY(vkCreateFramebuffer(c.device, &sf, nullptr, &c.swapFramebuffers[i]));
    }
    return true;
}

bool shaderModule(Ctx& c, const uint32_t* code, size_t bytes, VkShaderModule* out) {
    VkShaderModuleCreateInfo info{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
    info.codeSize = bytes;
    info.pCode = code;
    VK_TRY(vkCreateShaderModule(c.device, &info, nullptr, out));
    return true;
}

bool createPipeline(Ctx& c, const uint32_t* vs, size_t vsBytes, const uint32_t* fs, size_t fsBytes,
                    VkPipelineLayout layout, VkRenderPass pass, uint32_t colorCount, bool additive,
                    const VkPipelineVertexInputStateCreateInfo& input, VkPipeline* out) {
    VkShaderModule vm = VK_NULL_HANDLE;
    VkShaderModule fm = VK_NULL_HANDLE;
    if (!shaderModule(c, vs, vsBytes, &vm)) return false;
    if (!shaderModule(c, fs, fsBytes, &fm)) {
        vkDestroyShaderModule(c.device, vm, nullptr);
        return false;
    }
    VkPipelineShaderStageCreateInfo stages[2]{};
    stages[0].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
    stages[0].module = vm;
    stages[0].pName = "main";
    stages[1].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
    stages[1].module = fm;
    stages[1].pName = "main";

    VkPipelineInputAssemblyStateCreateInfo ia{VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO};
    ia.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
    VkPipelineViewportStateCreateInfo vp{VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO};
    vp.viewportCount = 1;
    vp.scissorCount = 1;
    VkPipelineRasterizationStateCreateInfo rs{VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO};
    rs.polygonMode = VK_POLYGON_MODE_FILL;
    rs.cullMode = VK_CULL_MODE_NONE;
    rs.frontFace = VK_FRONT_FACE_COUNTER_CLOCKWISE;
    rs.lineWidth = 1.0f;
    VkPipelineMultisampleStateCreateInfo ms{VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO};
    ms.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;
    VkPipelineColorBlendAttachmentState blend[2]{};
    for (auto& b : blend) {
        b.blendEnable = additive ? VK_TRUE : VK_FALSE;
        b.srcColorBlendFactor = VK_BLEND_FACTOR_ONE;
        b.dstColorBlendFactor = VK_BLEND_FACTOR_ONE;
        b.colorBlendOp = VK_BLEND_OP_ADD;
        b.srcAlphaBlendFactor = VK_BLEND_FACTOR_ONE;
        b.dstAlphaBlendFactor = VK_BLEND_FACTOR_ONE;
        b.alphaBlendOp = VK_BLEND_OP_ADD;
        b.colorWriteMask = VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT | VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT;
    }
    VkPipelineColorBlendStateCreateInfo cb{VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO};
    cb.attachmentCount = colorCount;
    cb.pAttachments = blend;
    VkDynamicState dyn[2] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR};
    VkPipelineDynamicStateCreateInfo dy{VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO};
    dy.dynamicStateCount = 2;
    dy.pDynamicStates = dyn;

    VkGraphicsPipelineCreateInfo pi{VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO};
    pi.stageCount = 2;
    pi.pStages = stages;
    pi.pVertexInputState = &input;
    pi.pInputAssemblyState = &ia;
    pi.pViewportState = &vp;
    pi.pRasterizationState = &rs;
    pi.pMultisampleState = &ms;
    pi.pColorBlendState = &cb;
    pi.pDynamicState = &dy;
    pi.layout = layout;
    pi.renderPass = pass;
    pi.subpass = 0;
    VkResult r = vkCreateGraphicsPipelines(c.device, VK_NULL_HANDLE, 1, &pi, nullptr, out);
    vkDestroyShaderModule(c.device, vm, nullptr);
    vkDestroyShaderModule(c.device, fm, nullptr);
    if (r != VK_SUCCESS) {
        LOGW("vkCreateGraphicsPipelines failed: %d", r);
        return false;
    }
    return true;
}

bool createPipelines(Ctx& c) {
    VkSamplerCreateInfo s{VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
    s.magFilter = VK_FILTER_LINEAR;
    s.minFilter = VK_FILTER_LINEAR;
    s.mipmapMode = VK_SAMPLER_MIPMAP_MODE_LINEAR;
    s.addressModeU = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    s.addressModeV = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    s.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    s.maxLod = VK_LOD_CLAMP_NONE;
    VK_TRY(vkCreateSampler(c.device, &s, nullptr, &c.atlasSampler));
    s.mipmapMode = VK_SAMPLER_MIPMAP_MODE_NEAREST;
    s.maxLod = 0.0f;
    VK_TRY(vkCreateSampler(c.device, &s, nullptr, &c.fieldSampler));

    VkDescriptorSetLayoutBinding bindings[2]{};
    for (uint32_t i = 0; i < 2; i++) {
        bindings[i].binding = i;
        bindings[i].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
        bindings[i].descriptorCount = 1;
        bindings[i].stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT;
    }
    VkDescriptorSetLayoutCreateInfo dl{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
    dl.bindingCount = 1;
    dl.pBindings = bindings;
    VK_TRY(vkCreateDescriptorSetLayout(c.device, &dl, nullptr, &c.glyphSetLayout));
    dl.bindingCount = 2;
    VK_TRY(vkCreateDescriptorSetLayout(c.device, &dl, nullptr, &c.developSetLayout));

    VkDescriptorPoolSize size{VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, kMaxSets + 2};
    VkDescriptorPoolCreateInfo pool{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
    pool.flags = VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT;
    pool.maxSets = kMaxSets + 1;
    pool.poolSizeCount = 1;
    pool.pPoolSizes = &size;
    VK_TRY(vkCreateDescriptorPool(c.device, &pool, nullptr, &c.pool));

    VkDescriptorSetAllocateInfo da{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
    da.descriptorPool = c.pool;
    da.descriptorSetCount = 1;
    da.pSetLayouts = &c.developSetLayout;
    VK_TRY(vkAllocateDescriptorSets(c.device, &da, &c.developSet));
    VkDescriptorImageInfo fields[2];
    for (int i = 0; i < 2; i++) fields[i] = {c.fieldSampler, c.field[i].view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
    VkWriteDescriptorSet w{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
    w.dstSet = c.developSet;
    w.dstBinding = 0;
    w.descriptorCount = 2;
    w.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    w.pImageInfo = fields;
    vkUpdateDescriptorSets(c.device, 1, &w, 0, nullptr);

    VkPushConstantRange glyphRange{VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(GlyphPush)};
    VkPushConstantRange shapeRange{VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(ShapePush)};
    VkPushConstantRange developRange{VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(DevelopPush)};
    VkPipelineLayoutCreateInfo pl{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
    pl.setLayoutCount = 1;
    pl.pSetLayouts = &c.glyphSetLayout;
    pl.pushConstantRangeCount = 1;
    pl.pPushConstantRanges = &glyphRange;
    VK_TRY(vkCreatePipelineLayout(c.device, &pl, nullptr, &c.glyphLayout));
    pl.setLayoutCount = 0;
    pl.pSetLayouts = nullptr;
    pl.pPushConstantRanges = &shapeRange;
    VK_TRY(vkCreatePipelineLayout(c.device, &pl, nullptr, &c.shapeLayout));
    pl.setLayoutCount = 1;
    pl.pSetLayouts = &c.developSetLayout;
    pl.pPushConstantRanges = &developRange;
    VK_TRY(vkCreatePipelineLayout(c.device, &pl, nullptr, &c.developLayout));

    // 字形：每顶点 15 个浮点
    VkVertexInputBindingDescription gb{0, kGlyphFloats * 4, VK_VERTEX_INPUT_RATE_VERTEX};
    VkVertexInputAttributeDescription ga[6] = {
        {0, 0, VK_FORMAT_R32G32B32_SFLOAT, 0},
        {1, 0, VK_FORMAT_R32G32_SFLOAT, 3 * 4},
        {2, 0, VK_FORMAT_R32G32_SFLOAT, 5 * 4},
        {3, 0, VK_FORMAT_R32G32_SFLOAT, 7 * 4},
        {4, 0, VK_FORMAT_R32G32B32_SFLOAT, 9 * 4},
        {5, 0, VK_FORMAT_R32G32B32_SFLOAT, 12 * 4},
    };
    VkPipelineVertexInputStateCreateInfo gi{VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO};
    gi.vertexBindingDescriptionCount = 1;
    gi.pVertexBindingDescriptions = &gb;
    gi.vertexAttributeDescriptionCount = 6;
    gi.pVertexAttributeDescriptions = ga;
    if (!createPipeline(c, kGlyphVert, sizeof(kGlyphVert), kGlyphFrag, sizeof(kGlyphFrag), c.glyphLayout, c.fieldPass, 2, true, gi, &c.glyphPipeline)) return false;

    // 形状：四边形顶点 + 每实例 10 个浮点
    VkVertexInputBindingDescription sb[2] = {
        {0, 2 * 4, VK_VERTEX_INPUT_RATE_VERTEX},
        {1, kMetaStride * 4, VK_VERTEX_INPUT_RATE_INSTANCE},
    };
    VkVertexInputAttributeDescription sa[7] = {
        {0, 0, VK_FORMAT_R32G32_SFLOAT, 0},
        {1, 1, VK_FORMAT_R32G32_SFLOAT, 0},
        {2, 1, VK_FORMAT_R32G32_SFLOAT, 2 * 4},
        {3, 1, VK_FORMAT_R32_SFLOAT, 4 * 4},
        {4, 1, VK_FORMAT_R32G32B32_SFLOAT, 5 * 4},
        {5, 1, VK_FORMAT_R32_SFLOAT, 8 * 4},
        {6, 1, VK_FORMAT_R32_SFLOAT, 9 * 4},
    };
    VkPipelineVertexInputStateCreateInfo si{VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO};
    si.vertexBindingDescriptionCount = 2;
    si.pVertexBindingDescriptions = sb;
    si.vertexAttributeDescriptionCount = 7;
    si.pVertexAttributeDescriptions = sa;
    if (!createPipeline(c, kShapeVert, sizeof(kShapeVert), kShapeFrag, sizeof(kShapeFrag), c.shapeLayout, c.fieldPass, 2, true, si, &c.shapePipeline)) return false;

    VkPipelineVertexInputStateCreateInfo none{VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO};
    if (!createPipeline(c, kDevelopVert, sizeof(kDevelopVert), kDevelopFrag, sizeof(kDevelopFrag), c.developLayout, c.developPass, 1, false, none, &c.developPipeline)) return false;

    // 固定的小缓冲
    const float quad[8] = {-1.f, -1.f, 1.f, -1.f, 1.f, 1.f, -1.f, 1.f};
    const uint16_t quadIdx[6] = {0, 1, 2, 0, 2, 3};
    if (!createBuffer(c, sizeof(quad), VK_BUFFER_USAGE_VERTEX_BUFFER_BIT, c.quad)) return false;
    memcpy(c.quad.mapped, quad, sizeof(quad));
    if (!createBuffer(c, sizeof(quadIdx), VK_BUFFER_USAGE_INDEX_BUFFER_BIT, c.quadIndices)) return false;
    memcpy(c.quadIndices.mapped, quadIdx, sizeof(quadIdx));
    if (!createBuffer(c, kMetaCapacity * kMetaStride * 4, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT, c.instances)) return false;

    VkCommandPoolCreateInfo cp{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
    cp.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    cp.queueFamilyIndex = c.family;
    VK_TRY(vkCreateCommandPool(c.device, &cp, nullptr, &c.commandPool));
    VkCommandBufferAllocateInfo ca{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
    ca.commandPool = c.commandPool;
    ca.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
    ca.commandBufferCount = 1;
    VK_TRY(vkAllocateCommandBuffers(c.device, &ca, &c.cmd));
    VkFenceCreateInfo fi{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    VK_TRY(vkCreateFence(c.device, &fi, nullptr, &c.fence));
    VkSemaphoreCreateInfo sem{VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO};
    VK_TRY(vkCreateSemaphore(c.device, &sem, nullptr, &c.acquired));
    return true;
}

// ---------------------------------------------------------------------------------------------
// 布景（一句歌词的图集 + 顶点）

void destroySet(Ctx& c, GlyphSet& s) {
    if (s.descriptor) vkFreeDescriptorSets(c.device, c.pool, 1, &s.descriptor);
    destroyImage(c, s.atlas);
    destroyBuffer(c, s.vertices);
    destroyBuffer(c, s.indices);
    s.descriptor = VK_NULL_HANDLE;
}

bool submitAndWait(Ctx& c) {
    VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    submit.commandBufferCount = 1;
    submit.pCommandBuffers = &c.cmd;
    VK_TRY(vkQueueSubmit(c.queue, 1, &submit, c.fence));
    VK_TRY(vkWaitForFences(c.device, 1, &c.fence, VK_TRUE, UINT64_MAX));
    VK_TRY(vkResetFences(c.device, 1, &c.fence));
    return true;
}

bool uploadAtlas(Ctx& c, GlyphSet& s, const uint8_t* rgba, uint32_t w, uint32_t h) {
    uint32_t mips = static_cast<uint32_t>(std::floor(std::log2(static_cast<float>(std::max(w, h))))) + 1;
    if (!createImage(c, w, h, mips, VK_FORMAT_R8G8B8A8_UNORM,
                     VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT, s.atlas)) return false;
    Buffer staging;
    const VkDeviceSize bytes = static_cast<VkDeviceSize>(w) * h * 4;
    if (!createBuffer(c, bytes, VK_BUFFER_USAGE_TRANSFER_SRC_BIT, staging)) return false;
    memcpy(staging.mapped, rgba, bytes);

    VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    vkResetCommandBuffer(c.cmd, 0);
    if (vkBeginCommandBuffer(c.cmd, &begin) != VK_SUCCESS) {
        destroyBuffer(c, staging);
        return false;
    }
    barrier(c.cmd, s.atlas.image, 0, mips, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
            0, VK_ACCESS_TRANSFER_WRITE_BIT, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
    VkBufferImageCopy copy{};
    copy.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
    copy.imageExtent = {w, h, 1};
    vkCmdCopyBufferToImage(c.cmd, staging.buffer, s.atlas.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &copy);
    // 逐级缩小生成 mipmap（同 glGenerateMipmap）
    int32_t mw = static_cast<int32_t>(w);
    int32_t mh = static_cast<int32_t>(h);
    for (uint32_t i = 1; i < mips; i++) {
        barrier(c.cmd, s.atlas.image, i - 1, 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_TRANSFER_READ_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
        VkImageBlit blit{};
        blit.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, i - 1, 0, 1};
        blit.srcOffsets[1] = {mw, mh, 1};
        int32_t nw = std::max(1, mw / 2);
        int32_t nh = std::max(1, mh / 2);
        blit.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, i, 0, 1};
        blit.dstOffsets[1] = {nw, nh, 1};
        vkCmdBlitImage(c.cmd, s.atlas.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, s.atlas.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &blit, VK_FILTER_LINEAR);
        barrier(c.cmd, s.atlas.image, i - 1, 1, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK_ACCESS_TRANSFER_READ_BIT, VK_ACCESS_SHADER_READ_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
        mw = nw;
        mh = nh;
    }
    barrier(c.cmd, s.atlas.image, mips - 1, 1, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
            VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
    bool ok = vkEndCommandBuffer(c.cmd) == VK_SUCCESS && submitAndWait(c);
    destroyBuffer(c, staging);
    return ok;
}

int uploadSet(Ctx& c, const uint8_t* rgba, uint32_t w, uint32_t h, const float* verts, uint32_t vertFloats,
              const uint32_t* indices, uint32_t indexCount) {
    if (c.sets.size() >= kMaxSets - 1) return 0;
    GlyphSet s;
    if (!uploadAtlas(c, s, rgba, w, h) ||
        !createBuffer(c, static_cast<VkDeviceSize>(vertFloats) * 4, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT, s.vertices) ||
        !createBuffer(c, static_cast<VkDeviceSize>(indexCount) * 4, VK_BUFFER_USAGE_INDEX_BUFFER_BIT, s.indices)) {
        destroySet(c, s);
        return 0;
    }
    memcpy(s.vertices.mapped, verts, static_cast<size_t>(vertFloats) * 4);
    memcpy(s.indices.mapped, indices, static_cast<size_t>(indexCount) * 4);
    VkDescriptorSetAllocateInfo da{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
    da.descriptorPool = c.pool;
    da.descriptorSetCount = 1;
    da.pSetLayouts = &c.glyphSetLayout;
    if (vkAllocateDescriptorSets(c.device, &da, &s.descriptor) != VK_SUCCESS) {
        s.descriptor = VK_NULL_HANDLE;
        destroySet(c, s);
        return 0;
    }
    VkDescriptorImageInfo image{c.atlasSampler, s.atlas.view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
    VkWriteDescriptorSet wr{VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET};
    wr.dstSet = s.descriptor;
    wr.dstBinding = 0;
    wr.descriptorCount = 1;
    wr.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    wr.pImageInfo = &image;
    vkUpdateDescriptorSets(c.device, 1, &wr, 0, nullptr);
    int handle = c.nextSet++;
    c.sets.emplace(handle, s);
    return handle;
}

// ---------------------------------------------------------------------------------------------
// 一帧

void setViewport(Ctx& c) {
    VkViewport vp{0.0f, 0.0f, static_cast<float>(c.extent.width), static_cast<float>(c.extent.height), 0.0f, 1.0f};
    VkRect2D sc{{0, 0}, c.extent};
    vkCmdSetViewport(c.cmd, 0, 1, &vp);
    vkCmdSetScissor(c.cmd, 0, 1, &sc);
}

void rgb4(float* out, const float* rgb) {
    out[0] = rgb[0];
    out[1] = rgb[1];
    out[2] = rgb[2];
    out[3] = 1.0f;
}

bool render(Ctx& c, const float* p, const float* shapes, int shapeCount, int setHandle, int indexCount) {
    uint32_t index = 0;
    VkResult acquire = vkAcquireNextImageKHR(c.device, c.swapchain, 1000000000ull, c.acquired, VK_NULL_HANDLE, &index);
    if (acquire == VK_TIMEOUT || acquire == VK_NOT_READY) return true;  // 这一帧跳过
    if (acquire != VK_SUCCESS && acquire != VK_SUBOPTIMAL_KHR) {
        LOGW("vkAcquireNextImageKHR failed: %d", acquire);
        return false;
    }
    const bool full = p[44] > 0.5f;

    VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    vkResetCommandBuffer(c.cmd, 0);
    VK_TRY(vkBeginCommandBuffer(c.cmd, &begin));

    if (full) {
        // 1) 墨场
        VkClearValue clears[2]{};
        VkRenderPassBeginInfo rp{VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO};
        rp.renderPass = c.fieldPass;
        rp.framebuffer = c.fieldFramebuffer;
        rp.renderArea = {{0, 0}, c.extent};
        rp.clearValueCount = 2;
        rp.pClearValues = clears;
        vkCmdBeginRenderPass(c.cmd, &rp, VK_SUBPASS_CONTENTS_INLINE);
        setViewport(c);
        const int count = std::min(shapeCount, kMetaCapacity);
        if (count > 0 && shapes) {
            memcpy(c.instances.mapped, shapes, static_cast<size_t>(count) * kMetaStride * 4);
            ShapePush sp{};
            memcpy(sp.viewProj, p, 16 * 4);
            sp.timeWobble[0] = p[22];
            sp.timeWobble[1] = p[21];
            rgb4(sp.accent, p + 23);
            vkCmdBindPipeline(c.cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, c.shapePipeline);
            VkBuffer vbs[2] = {c.quad.buffer, c.instances.buffer};
            VkDeviceSize offs[2] = {0, 0};
            vkCmdBindVertexBuffers(c.cmd, 0, 2, vbs, offs);
            vkCmdBindIndexBuffer(c.cmd, c.quadIndices.buffer, 0, VK_INDEX_TYPE_UINT16);
            vkCmdPushConstants(c.cmd, c.shapeLayout, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(sp), &sp);
            vkCmdDrawIndexed(c.cmd, 6, static_cast<uint32_t>(count), 0, 0, 0);
        }
        auto it = c.sets.find(setHandle);
        if (it != c.sets.end() && indexCount > 0) {
            GlyphSet& s = it->second;
            GlyphPush gp{};
            memcpy(gp.viewProj, p, 16 * 4);
            gp.time = p[16];
            gp.reveal = p[17];
            gp.melt = p[18];
            gp.pop = p[19];
            gp.shakeTime = p[20];
            gp.wobble = p[21];
            vkCmdBindPipeline(c.cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, c.glyphPipeline);
            vkCmdBindDescriptorSets(c.cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, c.glyphLayout, 0, 1, &s.descriptor, 0, nullptr);
            VkDeviceSize off = 0;
            vkCmdBindVertexBuffers(c.cmd, 0, 1, &s.vertices.buffer, &off);
            vkCmdBindIndexBuffer(c.cmd, s.indices.buffer, 0, VK_INDEX_TYPE_UINT32);
            vkCmdPushConstants(c.cmd, c.glyphLayout, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(gp), &gp);
            vkCmdDrawIndexed(c.cmd, static_cast<uint32_t>(indexCount), 1, 0, 0, 0);
        }
        vkCmdEndRenderPass(c.cmd);
    }

    // 2) 显影（没有歌词时只铺纸色）
    VkClearValue paper{};
    paper.color.float32[0] = p[35];
    paper.color.float32[1] = p[36];
    paper.color.float32[2] = p[37];
    paper.color.float32[3] = 1.0f;
    VkRenderPassBeginInfo dp{VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO};
    dp.renderPass = c.developPass;
    dp.framebuffer = c.swapFramebuffers[index];
    dp.renderArea = {{0, 0}, c.extent};
    dp.clearValueCount = 1;
    dp.pClearValues = &paper;
    vkCmdBeginRenderPass(c.cmd, &dp, VK_SUBPASS_CONTENTS_INLINE);
    if (full) {
        setViewport(c);
        DevelopPush d{};
        d.a[0] = static_cast<float>(c.extent.width);
        d.a[1] = static_cast<float>(c.extent.height);
        d.a[2] = p[26];
        d.a[3] = p[27];
        d.b[0] = p[28];
        d.b[1] = p[29];
        d.b[2] = p[30];
        d.b[3] = p[31];
        d.c[0] = p[32];
        d.c[1] = p[33];
        d.c[2] = p[34];
        rgb4(d.paper, p + 35);
        rgb4(d.ink, p + 38);
        rgb4(d.accent, p + 23);
        rgb4(d.tone, p + 41);
        vkCmdBindPipeline(c.cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, c.developPipeline);
        vkCmdBindDescriptorSets(c.cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, c.developLayout, 0, 1, &c.developSet, 0, nullptr);
        vkCmdPushConstants(c.cmd, c.developLayout, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(d), &d);
        vkCmdDraw(c.cmd, 3, 1, 0, 0);
    }
    vkCmdEndRenderPass(c.cmd);
    VK_TRY(vkEndCommandBuffer(c.cmd));

    VkPipelineStageFlags wait = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
    VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    submit.waitSemaphoreCount = 1;
    submit.pWaitSemaphores = &c.acquired;
    submit.pWaitDstStageMask = &wait;
    submit.commandBufferCount = 1;
    submit.pCommandBuffers = &c.cmd;
    VK_TRY(vkQueueSubmit(c.queue, 1, &submit, c.fence));
    // 等画完再 present：界面线程拿到的硬件位图不能还在被写
    VK_TRY(vkWaitForFences(c.device, 1, &c.fence, VK_TRUE, UINT64_MAX));
    VK_TRY(vkResetFences(c.device, 1, &c.fence));

    VkPresentInfoKHR present{VK_STRUCTURE_TYPE_PRESENT_INFO_KHR};
    present.swapchainCount = 1;
    present.pSwapchains = &c.swapchain;
    present.pImageIndices = &index;
    VkResult pr = vkQueuePresentKHR(c.queue, &present);
    if (pr != VK_SUCCESS && pr != VK_SUBOPTIMAL_KHR) {
        LOGW("vkQueuePresentKHR failed: %d", pr);
        return false;
    }
    return true;
}

void destroy(Ctx* c) {
    if (!c) return;
    if (c->device) {
        vkDeviceWaitIdle(c->device);
        for (auto& kv : c->sets) destroySet(*c, kv.second);
        c->sets.clear();
        destroyBuffer(*c, c->quad);
        destroyBuffer(*c, c->quadIndices);
        destroyBuffer(*c, c->instances);
        if (c->acquired) vkDestroySemaphore(c->device, c->acquired, nullptr);
        if (c->fence) vkDestroyFence(c->device, c->fence, nullptr);
        if (c->commandPool) vkDestroyCommandPool(c->device, c->commandPool, nullptr);
        for (VkPipeline pl : {c->glyphPipeline, c->shapePipeline, c->developPipeline}) {
            if (pl) vkDestroyPipeline(c->device, pl, nullptr);
        }
        for (VkPipelineLayout l : {c->glyphLayout, c->shapeLayout, c->developLayout}) {
            if (l) vkDestroyPipelineLayout(c->device, l, nullptr);
        }
        if (c->pool) vkDestroyDescriptorPool(c->device, c->pool, nullptr);
        if (c->glyphSetLayout) vkDestroyDescriptorSetLayout(c->device, c->glyphSetLayout, nullptr);
        if (c->developSetLayout) vkDestroyDescriptorSetLayout(c->device, c->developSetLayout, nullptr);
        if (c->atlasSampler) vkDestroySampler(c->device, c->atlasSampler, nullptr);
        if (c->fieldSampler) vkDestroySampler(c->device, c->fieldSampler, nullptr);
        for (VkFramebuffer fb : c->swapFramebuffers) {
            if (fb) vkDestroyFramebuffer(c->device, fb, nullptr);
        }
        if (c->fieldFramebuffer) vkDestroyFramebuffer(c->device, c->fieldFramebuffer, nullptr);
        for (auto& f : c->field) destroyImage(*c, f);
        if (c->fieldPass) vkDestroyRenderPass(c->device, c->fieldPass, nullptr);
        if (c->developPass) vkDestroyRenderPass(c->device, c->developPass, nullptr);
        for (VkImageView v : c->swapViews) {
            if (v) vkDestroyImageView(c->device, v, nullptr);
        }
        if (c->swapchain) vkDestroySwapchainKHR(c->device, c->swapchain, nullptr);
        vkDestroyDevice(c->device, nullptr);
    }
    if (c->surface) vkDestroySurfaceKHR(c->instance, c->surface, nullptr);
    if (c->instance) vkDestroyInstance(c->instance, nullptr);
    if (c->window) ANativeWindow_release(c->window);
    delete c;
}

Ctx* fromHandle(jlong h) { return reinterpret_cast<Ctx*>(static_cast<intptr_t>(h)); }

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_olbyine_music_ui_lyricfx_FxVkNative_nativeCreate(JNIEnv* env, jclass, jobject surface, jint width, jint height) {
    if (!surface || width <= 0 || height <= 0) return 0;
    Ctx* c = new Ctx();
    c->window = ANativeWindow_fromSurface(env, surface);
    if (!c->window || !createDevice(*c) || !createSwapchain(*c, static_cast<uint32_t>(width), static_cast<uint32_t>(height)) ||
        !createPasses(*c) || !createPipelines(*c)) {
        destroy(c);
        return 0;
    }
    return static_cast<jlong>(reinterpret_cast<intptr_t>(c));
}

JNIEXPORT jint JNICALL
Java_com_olbyine_music_ui_lyricfx_FxVkNative_nativeUploadSet(JNIEnv* env, jclass, jlong handle, jobject atlas, jint width, jint height,
                                                             jobject verts, jint vertFloats, jobject indices, jint indexCount) {
    Ctx* c = fromHandle(handle);
    if (!c || width <= 0 || height <= 0 || vertFloats <= 0 || indexCount <= 0) return 0;
    auto* rgba = static_cast<const uint8_t*>(env->GetDirectBufferAddress(atlas));
    auto* v = static_cast<const float*>(env->GetDirectBufferAddress(verts));
    auto* idx = static_cast<const uint32_t*>(env->GetDirectBufferAddress(indices));
    if (!rgba || !v || !idx) return 0;
    if (env->GetDirectBufferCapacity(atlas) < static_cast<jlong>(width) * height * 4 ||
        env->GetDirectBufferCapacity(verts) < vertFloats || env->GetDirectBufferCapacity(indices) < indexCount) return 0;
    return uploadSet(*c, rgba, static_cast<uint32_t>(width), static_cast<uint32_t>(height), v, static_cast<uint32_t>(vertFloats),
                     idx, static_cast<uint32_t>(indexCount));
}

JNIEXPORT void JNICALL
Java_com_olbyine_music_ui_lyricfx_FxVkNative_nativeDisposeSet(JNIEnv*, jclass, jlong handle, jint set) {
    Ctx* c = fromHandle(handle);
    if (!c) return;
    auto it = c->sets.find(set);
    if (it == c->sets.end()) return;
    // 每帧都等过 fence，这里 GPU 已经空闲
    destroySet(*c, it->second);
    c->sets.erase(it);
}

JNIEXPORT jboolean JNICALL
Java_com_olbyine_music_ui_lyricfx_FxVkNative_nativeRender(JNIEnv* env, jclass, jlong handle, jfloatArray params, jfloatArray shapes,
                                                          jint shapeCount, jint set, jint indexCount) {
    Ctx* c = fromHandle(handle);
    if (!c || !params || env->GetArrayLength(params) < kParams) return JNI_FALSE;
    float p[kParams];
    env->GetFloatArrayRegion(params, 0, kParams, p);
    jfloat* s = nullptr;
    int count = 0;
    if (shapes && shapeCount > 0) {
        count = std::min(static_cast<int>(shapeCount), static_cast<int>(env->GetArrayLength(shapes) / kMetaStride));
        if (count > 0) s = env->GetFloatArrayElements(shapes, nullptr);
    }
    bool ok = render(*c, p, s, count, set, indexCount);
    if (s) env->ReleaseFloatArrayElements(shapes, s, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_olbyine_music_ui_lyricfx_FxVkNative_nativeDestroy(JNIEnv*, jclass, jlong handle) {
    destroy(fromHandle(handle));
}

}  // extern "C"
