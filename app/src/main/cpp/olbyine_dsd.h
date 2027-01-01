/* DSD 直通：把播放器内部的 DoP 帧变成 DAC 要的样子。不依赖安卓，桌面上也能单独编译测试。 */
#ifndef OLBYINE_DSD_H
#define OLBYINE_DSD_H

#include <math.h>
#include <stddef.h>
#include <stdint.h>
#include <string.h>

enum { IN_S16 = 1, IN_S24 = 2, IN_S32 = 3, IN_FLOAT = 4 };
enum { DSD_OFF = 0, DSD_DOP = 1, DSD_NATIVE = 2 };

/* 0110 1001：0 和 1 一样多，DSD 里就是静音 */
#define DSD_SILENCE 0x69

static inline int32_t read_sample(const uint8_t *p, int encoding) {
    switch (encoding) {
        case IN_S16: return (int32_t)((uint32_t)(uint16_t)(p[0] | (p[1] << 8)) << 16);
        case IN_S24: return (int32_t)(((uint32_t)p[0] << 8) | ((uint32_t)p[1] << 16) | ((uint32_t)p[2] << 24));
        case IN_S32: return (int32_t)((uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24));
        case IN_FLOAT: {
            float f;
            memcpy(&f, p, 4);
            double v = (double)f * 2147483648.0;
            if (v >= 2147483647.0) return INT32_MAX;
            if (v <= -2147483648.0) return INT32_MIN;
            return (int32_t)lrint(v);
        }
        default: return 0;
    }
}

static inline int in_bytes(int encoding) {
    switch (encoding) {
        case IN_S16: return 2;
        case IN_S24: return 3;
        default: return 4;
    }
}

/* 给 DoP 帧盖标记：最高字节逐帧交替 05 / FA，同一帧各声道相同。相位跨包连续，DAC 才不会掉出 DSD 模式 */
static inline void dop_stamp(uint8_t *out, int frames, int channels, int subslot, unsigned int *phase) {
    for (int f = 0; f < frames; f++) {
        uint8_t marker = (*phase & 1u) ? 0xFA : 0x05;
        *phase ^= 1u;
        for (int c = 0; c < channels; c++) {
            uint8_t *slot = out + (size_t)(f * channels + c) * (size_t)subslot;
            slot[subslot - 1] = marker;
            if (subslot == 4) slot[0] = 0;
        }
    }
}

/* 取出一帧里某声道的 16 个 DSD 位，高字节在时间上更早 */
static inline uint16_t dop_payload(const uint8_t *frame, int in_channels, int channel, int encoding, int muted) {
    int ch = in_channels == 1 ? 0 : channel;
    if (muted || ch >= in_channels) return (uint16_t)((DSD_SILENCE << 8) | DSD_SILENCE);
    return (uint16_t)((uint32_t)read_sample(frame + ch * in_bytes(encoding), encoding) >> 8);
}

/*
 * 写进环形缓冲，返回写入的设备帧数，*used 是吃掉的输入帧数。
 * DoP：一帧进一帧出。原生 DSD：两帧（32 位）拼成一个大端 U32，设备帧率是 DoP 的一半。
 */
static inline size_t dsd_write(
    uint8_t *ring, size_t ring_frames, size_t write, size_t space, int frame_bytes, int subslot, int dev_channels,
    int mode, const uint8_t *src, size_t frames_in, int in_channels, int encoding, int muted, size_t *used) {
    size_t in_frame = (size_t)in_bytes(encoding) * (size_t)in_channels;
    if (mode == DSD_NATIVE) {
        size_t pairs = (frames_in + 1) / 2;
        if (pairs > space) pairs = space;
        for (size_t p = 0; p < pairs; p++) {
            uint8_t *dst = ring + ((write + p) % ring_frames) * (size_t)frame_bytes;
            const uint8_t *first = src + p * 2 * in_frame;
            int lone = p * 2 + 1 >= frames_in;
            for (int c = 0; c < dev_channels; c++) {
                uint16_t a = dop_payload(first, in_channels, c, encoding, muted);
                uint16_t b = dop_payload(lone ? first : first + in_frame, in_channels, c, encoding, muted || lone);
                uint8_t *slot = dst + c * subslot;
                slot[0] = (uint8_t)(a >> 8);
                slot[1] = (uint8_t)a;
                slot[2] = (uint8_t)(b >> 8);
                slot[3] = (uint8_t)b;
            }
        }
        *used = pairs * 2 < frames_in ? pairs * 2 : frames_in;
        return pairs;
    }
    size_t frames = frames_in < space ? frames_in : space;
    for (size_t f = 0; f < frames; f++) {
        uint8_t *dst = ring + ((write + f) % ring_frames) * (size_t)frame_bytes;
        const uint8_t *in = src + f * in_frame;
        for (int c = 0; c < dev_channels; c++) {
            uint16_t v = dop_payload(in, in_channels, c, encoding, muted);
            uint8_t *slot = dst + c * subslot;
            /* 24 位数据靠高位放；标记由 dop_stamp 在送出前盖 */
            if (subslot == 4) slot[0] = 0;
            slot[subslot - 3] = (uint8_t)v;
            slot[subslot - 2] = (uint8_t)(v >> 8);
            slot[subslot - 1] = 0;
        }
    }
    *used = frames;
    return frames;
}

#endif
