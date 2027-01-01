#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <math.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <sys/ioctl.h>
#include <sys/resource.h>
#include <sched.h>
#include <unistd.h>
#include <linux/usbdevice_fs.h>
#include <linux/usb/ch9.h>
#include <android/log.h>
#include "olbyine_usb_diagnostics.h"
#include "olbyine_dsd.h"

#define TAG "OlbyineUsb"
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

/* 16 个 URB、每个约 4 ms：在途约 64 ms，系统调度抖一下也不会断流 */
#define DATA_URBS 16
#define FEEDBACK_URBS 2
#define MAX_PACKETS_PER_URB 64

typedef struct {
    struct usbdevfs_urb *urb;
    uint8_t *buffer;
    int real_frames;
    int epoch;
    int is_feedback;
} slot_t;

typedef struct {
    int fd;
    int speed;

    int ep;
    int max_packet;
    int packets_per_sec;
    int packets_per_urb;
    int frame_bytes;
    int dev_subslot;
    int dev_bits;
    int dev_channels;
    int rate;
    int in_rate;
    double rs_pos;
    int32_t rs_prev[8];
    int rs_have_prev;
    int fb_ep;
    int fb_size;
    int fb_high_speed;
    int fb_microframes;
    int dither;
    uint32_t rng;
    /* DSD_OFF / DSD_DOP / DSD_NATIVE；DoP 标记在送出前才盖上，静音和欠载时也不会断 */
    int dsd;
    unsigned int dop_phase;

    uint8_t *ring;
    size_t ring_frames;
    _Atomic size_t write_pos;
    _Atomic size_t read_pos;

    double nominal_fpp;
    _Atomic double feedback_fpp;
    double accumulator;

    _Atomic int running;
    _Atomic int paused;
    _Atomic int failed;
    _Atomic long long frames_played;
    _Atomic int underruns;
    _Atomic int flush_request;
    _Atomic size_t flush_target;
    _Atomic int epoch;
    /* 预缓冲：攒够 start_frames 才开始送数据；欠载后重新攒，避免连续爆音 */
    _Atomic int primed;
    _Atomic int draining;
    size_t start_frames;

    pthread_t thread;
    int thread_started;
    slot_t data[DATA_URBS];
    slot_t feedback[FEEDBACK_URBS];
    char error[160];
    usb_diag_t diagnostics;
    _Atomic int diagnostic_feedback_active;
    _Atomic int diagnostic_running;
} stream_t;

static long long diagnostic_now_ms(void) {
    struct timespec now;
    if (clock_gettime(CLOCK_MONOTONIC, &now) != 0) return 0;
    return (long long)now.tv_sec * 1000 + now.tv_nsec / 1000000;
}

static void diagnostic_completed(stream_t *s, struct usbdevfs_urb *urb) {
    if (!usb_diag_enabled(&s->diagnostics)) return;
    long long now = diagnostic_now_ms();
    slot_t *slot = (slot_t *)urb->usercontext;
    if (slot->is_feedback) {
        unsigned int raw = 0;
        unsigned int length = urb->iso_frame_desc[0].actual_length;
        unsigned int count = length < 4 ? length : 4;
        for (unsigned int i = 0; i < count; i++) raw |= (unsigned int)slot->buffer[i] << (i * 8);
        usb_diag_feedback_complete(&s->diagnostics, urb->endpoint, urb->status,
            (int32_t)urb->iso_frame_desc[0].status, urb->buffer_length, (int)length, now, raw);
    } else {
        usb_diag_data_complete(&s->diagnostics, urb->endpoint, urb->status, urb->buffer_length, now);
        for (int i = 0; i < urb->number_of_packets; i++) {
            usb_diag_data_packet(&s->diagnostics, urb->endpoint, (int32_t)urb->iso_frame_desc[i].status,
                urb->iso_frame_desc[i].length, urb->iso_frame_desc[i].actual_length, now);
        }
    }
}

static void diagnostic_snapshot(stream_t *s, long long values[USB_DIAG_VALUES]) {
    for (int i = 0; i < USB_DIAG_VALUES; i++) values[i] = 0;
    values[0] = 1;
    values[19] = -1;
    values[38] = -1;
    if (!s) return;
    usb_diag_snapshot(&s->diagnostics, diagnostic_now_ms(), values);
    size_t read = atomic_load_explicit(&s->read_pos, memory_order_acquire);
    size_t write = atomic_load_explicit(&s->write_pos, memory_order_acquire);
    size_t queued = write >= read ? write - read : 0;
    if (queued > s->ring_frames) queued = s->ring_frames;
    values[26] = atomic_load(&s->underruns);
    values[27] = (long long)queued;
    values[28] = (long long)s->ring_frames;
    values[29] = atomic_load(&s->paused);
    values[30] = atomic_load(&s->failed);
    values[31] = atomic_load(&s->diagnostic_feedback_active);
    values[37] = atomic_load(&s->diagnostic_running);
}

static void set_error(stream_t *s, const char *what, int err) {
    snprintf(s->error, sizeof(s->error), "%s: %s (%d)", what, strerror(err), err);
    LOGW("%s", s->error);
}

static inline int32_t apply_gain(int32_t v, float gain) {
    if (gain >= 0.99999f) return v;
    double scaled = (double)v * (double)gain;
    return (int32_t)lrint(scaled);
}

static inline uint32_t next_random(uint32_t *state) {
    uint32_t x = *state;
    x ^= x << 13;
    x ^= x >> 17;
    x ^= x << 5;
    *state = x;
    return x;
}

static inline int32_t quantize(stream_t *s, int32_t v) {
    int bits = s->dev_bits;
    if (bits <= 0 || bits >= 32) return v;
    uint32_t low = 0xFFFFFFFFu >> bits;
    if (((uint32_t)v & low) == 0) return v;
    int64_t lsb = (int64_t)1 << (32 - bits);
    int64_t out = (int64_t)v + lsb / 2;
    if (s->dither) {
        int64_t a = (int64_t)(next_random(&s->rng) & (uint32_t)(lsb - 1));
        int64_t b = (int64_t)(next_random(&s->rng) & (uint32_t)(lsb - 1));
        out += a - b;
    }
    if (out > INT32_MAX) out = INT32_MAX;
    if (out < INT32_MIN) out = INT32_MIN;
    return (int32_t)out;
}

static inline void write_sample(uint8_t *out, int32_t v, int subslot, int bits) {
    if (bits > 0 && bits < 32) {
        uint32_t mask = 0xFFFFFFFFu << (32 - bits);
        v = (int32_t)((uint32_t)v & mask);
    }
    uint32_t u = (uint32_t)v;
    switch (subslot) {
        case 2:
            out[0] = (uint8_t)(u >> 16);
            out[1] = (uint8_t)(u >> 24);
            break;
        case 3:
            out[0] = (uint8_t)(u >> 8);
            out[1] = (uint8_t)(u >> 16);
            out[2] = (uint8_t)(u >> 24);
            break;
        default:
            out[0] = (uint8_t)u;
            out[1] = (uint8_t)(u >> 8);
            out[2] = (uint8_t)(u >> 16);
            out[3] = (uint8_t)(u >> 24);
            break;
    }
}

static int frames_for_next_packet(stream_t *s) {
    double fpp = atomic_load(&s->feedback_fpp);
    if (fpp <= 0.0) fpp = s->nominal_fpp;
    s->accumulator += fpp;
    int frames = (int)s->accumulator;
    s->accumulator -= frames;
    int max_frames = s->max_packet / s->frame_bytes;
    if (frames > max_frames) frames = max_frames;
    if (frames < 0) frames = 0;
    return frames;
}

static void fill_data_urb(stream_t *s, slot_t *slot) {
    struct usbdevfs_urb *urb = slot->urb;
    int paused = atomic_load(&s->paused);
    size_t read = atomic_load_explicit(&s->read_pos, memory_order_relaxed);
    if (atomic_exchange(&s->flush_request, 0)) {
        size_t target = atomic_load(&s->flush_target);
        if (target > read) read = target;
    }
    size_t write = atomic_load_explicit(&s->write_pos, memory_order_acquire);
    size_t queued = write - read;
    if (!paused && !atomic_load(&s->primed)) {
        if (queued >= s->start_frames || atomic_load(&s->draining)) atomic_store(&s->primed, 1);
    }
    int primed = atomic_load(&s->primed);
    size_t available = (paused || !primed) ? 0 : queued;
    int offset = 0;
    int real = 0;
    for (int i = 0; i < s->packets_per_urb; i++) {
        int frames = frames_for_next_packet(s);
        int bytes = frames * s->frame_bytes;
        uint8_t *dst = slot->buffer + offset;
        int copy = 0;
        while (copy < frames && available > 0) {
            size_t index = (read % s->ring_frames);
            size_t run = s->ring_frames - index;
            size_t want = (size_t)(frames - copy);
            if (run > want) run = want;
            if (run > available) run = available;
            memcpy(dst + copy * s->frame_bytes, s->ring + index * s->frame_bytes, run * s->frame_bytes);
            copy += (int)run;
            read += run;
            available -= run;
        }
        if (copy < frames) {
            /* 暂停、预缓冲和欠载时：PCM 送 0；DSD 要送 DSD 静音，送 0 会让 DAC 退出 DSD 模式并“啪”一声 */
            memset(dst + copy * s->frame_bytes, s->dsd ? DSD_SILENCE : 0, (size_t)(frames - copy) * s->frame_bytes);
            /* 真正的欠载（在播且不是播放末尾）：记一次，并回到预缓冲状态，宁可短暂停顿也不碎响 */
            if (!paused && primed && !atomic_load(&s->draining)) {
                atomic_fetch_add(&s->underruns, 1);
                atomic_store(&s->primed, 0);
                primed = 0;
            }
        }
        if (s->dsd == DSD_DOP) dop_stamp(dst, frames, s->dev_channels, s->dev_subslot, &s->dop_phase);
        real += copy;
        usb_diag_fill(&s->diagnostics, frames, copy, paused);
        urb->iso_frame_desc[i].length = (unsigned int)bytes;
        urb->iso_frame_desc[i].actual_length = 0;
        urb->iso_frame_desc[i].status = 0;
        offset += bytes;
    }
    atomic_store_explicit(&s->read_pos, read, memory_order_release);
    slot->real_frames = real;
    slot->epoch = atomic_load(&s->epoch);
    urb->type = USBDEVFS_URB_TYPE_ISO;
    urb->endpoint = (unsigned char)s->ep;
    urb->flags = USBDEVFS_URB_ISO_ASAP;
    urb->buffer = slot->buffer;
    urb->buffer_length = offset;
    urb->number_of_packets = s->packets_per_urb;
    urb->actual_length = 0;
    urb->status = 0;
    urb->usercontext = slot;
}

static void fill_feedback_urb(stream_t *s, slot_t *slot) {
    struct usbdevfs_urb *urb = slot->urb;
    memset(slot->buffer, 0, 8);
    urb->type = USBDEVFS_URB_TYPE_ISO;
    urb->endpoint = (unsigned char)s->fb_ep;
    urb->flags = USBDEVFS_URB_ISO_ASAP;
    urb->buffer = slot->buffer;
    urb->buffer_length = s->fb_size;
    urb->number_of_packets = 1;
    urb->iso_frame_desc[0].length = (unsigned int)s->fb_size;
    urb->iso_frame_desc[0].actual_length = 0;
    urb->iso_frame_desc[0].status = 0;
    urb->actual_length = 0;
    urb->status = 0;
    urb->usercontext = slot;
}

static void apply_feedback(stream_t *s, const uint8_t *data, int length) {
    if (length < 3) {
        if (usb_diag_enabled(&s->diagnostics)) {
            uint32_t partial = 0;
            for (int i = 0; i < length; i++) partial |= (uint32_t)data[i] << (i * 8);
            usb_diag_feedback_value(&s->diagnostics, s->fb_ep, partial, length, 0, 0, diagnostic_now_ms());
        }
        return;
    }
    uint32_t raw = (uint32_t)data[0] | ((uint32_t)data[1] << 8) | ((uint32_t)data[2] << 16);
    if (length >= 4) raw |= (uint32_t)data[3] << 24;
    double candidates[2];
    int count = 0;
    if (s->fb_high_speed) {
        candidates[count++] = (double)raw / 65536.0 * s->fb_microframes;
        candidates[count++] = (double)raw / 65536.0;
    } else {
        candidates[count++] = (double)(raw & 0xFFFFFF) / 16384.0;
        if (length >= 4) candidates[count++] = (double)raw / 65536.0;
    }
    for (int i = 0; i < count; i++) {
        double v = candidates[i];
        if (v > s->nominal_fpp * 0.9 && v < s->nominal_fpp * 1.1) {
            double previous = atomic_load(&s->feedback_fpp);
            double smoothed = previous > 0.0 ? previous + (v - previous) * 0.25 : v;
            atomic_store(&s->feedback_fpp, smoothed);
            if (usb_diag_enabled(&s->diagnostics)) {
                usb_diag_feedback_value(&s->diagnostics, s->fb_ep, raw, length, 1,
                    (long long)(v * s->packets_per_sec * 1000.0 + 0.5), diagnostic_now_ms());
            }
            return;
        }
    }
    if (usb_diag_enabled(&s->diagnostics)) {
        usb_diag_feedback_value(&s->diagnostics, s->fb_ep, raw, length, 0,
            (long long)(candidates[0] * s->packets_per_sec * 1000.0 + 0.5), diagnostic_now_ms());
    }
}

static int submit(stream_t *s, slot_t *slot) {
    if (ioctl(s->fd, USBDEVFS_SUBMITURB, slot->urb) < 0) {
        int err = errno;
        if (usb_diag_enabled(&s->diagnostics)) {
            usb_diag_submit(&s->diagnostics, slot->is_feedback, slot->urb->endpoint, -err,
                slot->urb->buffer_length, diagnostic_now_ms());
        }
        set_error(s, "submit", err);
        return -err;
    }
    usb_diag_submit(&s->diagnostics, slot->is_feedback, slot->urb->endpoint, 0, slot->urb->buffer_length, 0);
    return 0;
}

static void *stream_thread(void *arg) {
    stream_t *s = (stream_t *)arg;
    int in_flight = 0;
    /* 先尝试实时调度，不允许就退回音频线程优先级 */
    struct sched_param param;
    memset(&param, 0, sizeof(param));
    param.sched_priority = 2;
    if (sched_setscheduler(0, SCHED_FIFO, &param) != 0) setpriority(PRIO_PROCESS, 0, -19);
    for (int i = 0; i < DATA_URBS; i++) {
        fill_data_urb(s, &s->data[i]);
        if (submit(s, &s->data[i]) < 0) { atomic_store(&s->failed, 1); goto done; }
        in_flight++;
    }
    if (s->fb_ep) {
        for (int i = 0; i < FEEDBACK_URBS; i++) {
            fill_feedback_urb(s, &s->feedback[i]);
            if (submit(s, &s->feedback[i]) < 0) { s->fb_ep = 0; atomic_store(&s->diagnostic_feedback_active, 0); break; }
            in_flight++;
        }
    }
    while (atomic_load(&s->running)) {
        struct usbdevfs_urb *done_urb = NULL;
        if (ioctl(s->fd, USBDEVFS_REAPURB, &done_urb) < 0) {
            int err = errno;
            if (usb_diag_enabled(&s->diagnostics)) usb_diag_reap_error(&s->diagnostics, -err, diagnostic_now_ms());
            if (err == EINTR) continue;
            set_error(s, "reap", err);
            atomic_store(&s->failed, 1);
            break;
        }
        if (!done_urb) continue;
        in_flight--;
        slot_t *slot = (slot_t *)done_urb->usercontext;
        diagnostic_completed(s, done_urb);
        if (!atomic_load(&s->running)) break;
        if (slot->is_feedback) {
            if (done_urb->status == 0 && done_urb->iso_frame_desc[0].status == 0) {
                apply_feedback(s, slot->buffer, (int)done_urb->iso_frame_desc[0].actual_length);
            }
            if (!s->fb_ep) continue;
            fill_feedback_urb(s, slot);
            if (submit(s, slot) < 0) { s->fb_ep = 0; atomic_store(&s->diagnostic_feedback_active, 0); continue; }
            in_flight++;
            continue;
        }
        if (slot->epoch == atomic_load(&s->epoch)) atomic_fetch_add(&s->frames_played, slot->real_frames);
        fill_data_urb(s, slot);
        if (submit(s, slot) < 0) {
            atomic_store(&s->failed, 1);
            break;
        }
        in_flight++;
    }
done:
    for (int i = 0; i < DATA_URBS; i++) ioctl(s->fd, USBDEVFS_DISCARDURB, s->data[i].urb);
    for (int i = 0; i < FEEDBACK_URBS; i++) if (s->feedback[i].urb) ioctl(s->fd, USBDEVFS_DISCARDURB, s->feedback[i].urb);
    for (int spins = 0; in_flight > 0 && spins < 400;) {
        struct usbdevfs_urb *done_urb = NULL;
        if (ioctl(s->fd, USBDEVFS_REAPURBNDELAY, &done_urb) == 0) {
            if (done_urb) diagnostic_completed(s, done_urb);
            in_flight--;
            continue;
        }
        if (errno != EAGAIN) break;
        usleep(1000);
        spins++;
    }
    atomic_store(&s->diagnostic_running, 0);
    return NULL;
}
static slot_t make_slot(int packets, int bytes, int feedback) {
    slot_t slot;
    memset(&slot, 0, sizeof(slot));
    slot.urb = (struct usbdevfs_urb *)calloc(1, sizeof(struct usbdevfs_urb) + packets * sizeof(struct usbdevfs_iso_packet_desc));
    slot.buffer = (uint8_t *)calloc(1, (size_t)(bytes > 8 ? bytes : 8));
    slot.is_feedback = feedback;
    return slot;
}

static void free_stream(stream_t *s) {
    if (!s) return;
    for (int i = 0; i < DATA_URBS; i++) { free(s->data[i].urb); free(s->data[i].buffer); }
    for (int i = 0; i < FEEDBACK_URBS; i++) { free(s->feedback[i].urb); free(s->feedback[i].buffer); }
    free(s->ring);
    if (s->fd >= 0) close(s->fd);
    free(s);
}

#define JNI(name) Java_com_olbyine_music_playback_usb_UsbAudioNative_##name

JNIEXPORT jint JNICALL JNI(nativeSpeed)(JNIEnv *env, jclass clazz, jint fd) {
    int speed = ioctl(fd, USBDEVFS_GET_SPEED, 0);
    return speed < 0 ? -errno : speed;
}

JNIEXPORT jint JNICALL JNI(nativeReattach)(JNIEnv *env, jclass clazz, jint fd, jint interface_number) {
    struct usbdevfs_ioctl command;
    memset(&command, 0, sizeof(command));
    command.ifno = interface_number;
    command.ioctl_code = USBDEVFS_CONNECT;
    command.data = NULL;
    return ioctl(fd, USBDEVFS_IOCTL, &command) < 0 ? -errno : 0;
}

JNIEXPORT jint JNICALL JNI(nativeReset)(JNIEnv *env, jclass clazz, jint fd) {
    if (ioctl(fd, USBDEVFS_RESET, 0) < 0) return -errno;
    return 0;
}

JNIEXPORT jlong JNICALL JNI(nativeStart)(
    JNIEnv *env, jclass clazz, jint fd, jint endpoint, jint max_packet, jint packets_per_sec,
    jint subslot, jint bits, jint channels, jint rate, jint in_rate, jint fb_endpoint, jint fb_size,
    jint fb_high_speed, jint fb_microframes, jint ring_ms, jint dither, jint dsd, jboolean diagnostics_enabled) {
    if (subslot < 2 || subslot > 4 || channels < 1 || channels > 8 || rate < 8000 || rate > 768000 ||
        packets_per_sec < 1000 || max_packet <= 0) {
        return 0;
    }
    if ((dsd == DSD_DOP && (subslot < 3 || bits < 24)) || (dsd == DSD_NATIVE && subslot != 4)) return 0;
    stream_t *s = (stream_t *)calloc(1, sizeof(stream_t));
    if (!s) return 0;
    usb_diag_init(&s->diagnostics);
    usb_diag_set_enabled(&s->diagnostics, diagnostics_enabled);
    atomic_init(&s->diagnostic_feedback_active, fb_endpoint != 0);
    atomic_init(&s->diagnostic_running, 0);
    s->fd = dup(fd);
    if (s->fd < 0) { free(s); return 0; }
    s->ep = endpoint;
    s->max_packet = max_packet;
    s->packets_per_sec = packets_per_sec;
    s->dev_subslot = subslot;
    s->dev_bits = bits;
    s->dev_channels = channels;
    s->frame_bytes = subslot * channels;
    s->rate = rate;
    s->in_rate = in_rate > 0 ? in_rate : rate;
    s->fb_ep = fb_endpoint;
    s->fb_size = fb_size > 0 ? fb_size : 3;
    s->fb_high_speed = fb_high_speed;
    s->fb_microframes = fb_microframes > 0 ? fb_microframes : 1;
    s->dither = dither ? 1 : 0;
    s->dsd = dsd;
    s->rng = 0x9E3779B9u ^ (uint32_t)rate;
    s->nominal_fpp = (double)rate / (double)packets_per_sec;
    atomic_store(&s->feedback_fpp, 0.0);
    if (s->nominal_fpp * s->frame_bytes > max_packet + s->frame_bytes) {
        snprintf(s->error, sizeof(s->error), "packet too small for %d Hz", rate);
        free_stream(s);
        return 0;
    }
    int ppu = packets_per_sec / 250;
    if (ppu < 1) ppu = 1;
    if (ppu > MAX_PACKETS_PER_URB) ppu = MAX_PACKETS_PER_URB;
    s->packets_per_urb = ppu;
    int urb_bytes = ppu * max_packet;
    for (int i = 0; i < DATA_URBS; i++) {
        s->data[i] = make_slot(ppu, urb_bytes, 0);
        if (!s->data[i].urb || !s->data[i].buffer) { free_stream(s); return 0; }
    }
    if (s->fb_ep) {
        for (int i = 0; i < FEEDBACK_URBS; i++) {
            s->feedback[i] = make_slot(1, 8, 1);
            if (!s->feedback[i].urb || !s->feedback[i].buffer) { free_stream(s); return 0; }
        }
    }
    s->ring_frames = (size_t)((long long)rate * (ring_ms > 40 ? ring_ms : 40) / 1000);
    s->ring = (uint8_t *)calloc(s->ring_frames, (size_t)s->frame_bytes);
    if (!s->ring) { free_stream(s); return 0; }
    /* 起播门槛：缓冲的三分之一，至少 40 ms */
    s->start_frames = s->ring_frames / 3;
    if (s->start_frames < (size_t)rate / 25) s->start_frames = (size_t)rate / 25;
    if (s->start_frames > s->ring_frames - 1) s->start_frames = s->ring_frames - 1;
    atomic_store(&s->primed, 0);
    atomic_store(&s->draining, 0);
    atomic_store(&s->running, 1);
    atomic_store(&s->paused, 1);
    atomic_store(&s->diagnostic_running, 1);
    if (pthread_create(&s->thread, NULL, stream_thread, s) != 0) {
        free_stream(s);
        return 0;
    }
    s->thread_started = 1;
    return (jlong)(intptr_t)s;
}

JNIEXPORT jint JNICALL JNI(nativeWrite)(
    JNIEnv *env, jclass clazz, jlong handle, jobject buffer, jint offset, jint length,
    jint encoding, jint in_channels, jfloat gain) {
    stream_t *s = (stream_t *)(intptr_t)handle;
    if (!s || atomic_load(&s->failed)) return -1;
    atomic_store(&s->draining, 0);
    uint8_t *base = (uint8_t *)(*env)->GetDirectBufferAddress(env, buffer);
    if (!base) return -2;
    int sample_bytes = in_bytes(encoding);
    int in_frame = sample_bytes * in_channels;
    if (in_frame <= 0) return -3;
    size_t frames_in = (size_t)length / (size_t)in_frame;
    size_t write = atomic_load_explicit(&s->write_pos, memory_order_relaxed);
    size_t read = atomic_load_explicit(&s->read_pos, memory_order_acquire);
    size_t space = s->ring_frames - (write - read);
    if (s->dsd) {
        /* DSD：不重采样、不调音量、不加抖动，只搬运；gain 为 0 表示静音 */
        size_t used = 0;
        size_t out = dsd_write(s->ring, s->ring_frames, write, space, s->frame_bytes, s->dev_subslot, s->dev_channels,
            s->dsd, base + offset, frames_in, in_channels, encoding, gain <= 0.0f, &used);
        atomic_store_explicit(&s->write_pos, write + out, memory_order_release);
        usb_diag_write(&s->diagnostics, (long long)used, (long long)out);
        return (jint)(used * in_frame);
    }
    if (s->in_rate != s->rate) {
        double step = (double)s->in_rate / (double)s->rate;
        size_t max_in = space > 2 ? (size_t)((double)(space - 2) * step) : 0;
        if (frames_in > max_in) frames_in = max_in;
        if (frames_in == 0) return 0;
        const uint8_t *src = base + offset;
        size_t out = 0;
        double pos = s->rs_pos;
        for (;;) {
            long i0 = (long)floor(pos);
            double frac = pos - (double)i0;
            if (i0 + 1 >= (long)frames_in) break;
            if (i0 < 0 && !s->rs_have_prev) { pos += step; continue; }
            uint8_t *dst = s->ring + ((write + out) % s->ring_frames) * s->frame_bytes;
            for (int c = 0; c < s->dev_channels; c++) {
                int ch = in_channels == 1 ? 0 : (c < in_channels ? c : -1);
                int32_t a, b;
                if (ch < 0) { a = 0; b = 0; }
                else {
                    a = i0 < 0 ? s->rs_prev[ch] : read_sample(src + (size_t)i0 * in_frame + ch * sample_bytes, encoding);
                    b = read_sample(src + (size_t)(i0 + 1) * in_frame + ch * sample_bytes, encoding);
                }
                int32_t v = (int32_t)lrint((double)a + ((double)b - (double)a) * frac);
                write_sample(dst + c * s->dev_subslot, quantize(s, apply_gain(v, gain)), s->dev_subslot, s->dev_bits);
            }
            out++;
            pos += step;
        }
        const uint8_t *last = src + (frames_in - 1) * in_frame;
        for (int c = 0; c < in_channels && c < 8; c++) s->rs_prev[c] = read_sample(last + c * sample_bytes, encoding);
        s->rs_have_prev = 1;
        s->rs_pos = pos - (double)frames_in;
        atomic_store_explicit(&s->write_pos, write + out, memory_order_release);
        usb_diag_write(&s->diagnostics, (long long)frames_in, (long long)out);
        return (jint)(frames_in * in_frame);
    }
    size_t frames = frames_in < space ? frames_in : space;
    const uint8_t *src = base + offset;
    for (size_t f = 0; f < frames; f++) {
        uint8_t *dst = s->ring + ((write + f) % s->ring_frames) * s->frame_bytes;
        const uint8_t *in = src + f * in_frame;
        for (int c = 0; c < s->dev_channels; c++) {
            int32_t v;
            if (in_channels == 1) {
                v = read_sample(in, encoding);
            } else if (c < in_channels) {
                v = read_sample(in + c * sample_bytes, encoding);
            } else {
                v = 0;
            }
            if (s->dev_channels == 1 && in_channels >= 2) {
                int64_t mix = ((int64_t)read_sample(in, encoding) + read_sample(in + sample_bytes, encoding)) / 2;
                v = (int32_t)mix;
            }
            write_sample(dst + c * s->dev_subslot, quantize(s, apply_gain(v, gain)), s->dev_subslot, s->dev_bits);
        }
    }
    atomic_store_explicit(&s->write_pos, write + frames, memory_order_release);
    usb_diag_write(&s->diagnostics, (long long)frames, (long long)frames);
    return (jint)(frames * in_frame);
}

JNIEXPORT void JNICALL JNI(nativeSetPaused)(JNIEnv *env, jclass clazz, jlong handle, jboolean paused) {
    stream_t *s = (stream_t *)(intptr_t)handle;
    if (s) atomic_store(&s->paused, paused ? 1 : 0);
}

JNIEXPORT void JNICALL JNI(nativeFlush)(JNIEnv *env, jclass clazz, jlong handle) {
    stream_t *s = (stream_t *)(intptr_t)handle;
    if (!s) return;
    s->rs_pos = 0.0;
    s->rs_have_prev = 0;
    atomic_store(&s->flush_target, atomic_load(&s->write_pos));
    atomic_fetch_add(&s->epoch, 1);
    atomic_store(&s->frames_played, 0);
    atomic_store(&s->primed, 0);
    atomic_store(&s->draining, 0);
    atomic_store(&s->flush_request, 1);
}

/* 播放末尾：缓冲里剩多少就放多少，不再等预缓冲门槛 */
JNIEXPORT void JNICALL JNI(nativeSetDraining)(JNIEnv *env, jclass clazz, jlong handle, jboolean draining) {
    stream_t *s = (stream_t *)(intptr_t)handle;
    if (s) atomic_store(&s->draining, draining ? 1 : 0);
}

/* 读设备字符串描述符（厂商 / 型号 / 序列号），UTF-16LE 转 UTF-8 */
JNIEXPORT jstring JNICALL JNI(nativeStringDescriptor)(JNIEnv *env, jclass clazz, jint fd, jint index) {
    if (index <= 0) return NULL;
    uint8_t buf[256];
    struct usbdevfs_ctrltransfer ctrl;
    memset(&ctrl, 0, sizeof(ctrl));
    /* 先取语言 ID */
    ctrl.bRequestType = 0x80;
    ctrl.bRequest = 0x06;
    ctrl.wValue = 0x0300;
    ctrl.wIndex = 0;
    ctrl.wLength = sizeof(buf);
    ctrl.timeout = 500;
    ctrl.data = buf;
    int lang = 0x0409;
    int got = ioctl(fd, USBDEVFS_CONTROL, &ctrl);
    if (got >= 4) lang = buf[2] | (buf[3] << 8);
    ctrl.wValue = 0x0300 | (index & 0xFF);
    ctrl.wIndex = lang;
    got = ioctl(fd, USBDEVFS_CONTROL, &ctrl);
    if (got < 2) return NULL;
    int len = buf[0] < got ? buf[0] : got;
    char out[400];
    int o = 0;
    for (int i = 2; i + 1 < len && o < (int)sizeof(out) - 4; i += 2) {
        unsigned int c = buf[i] | (buf[i + 1] << 8);
        if (c == 0) break;
        if (c < 0x80) out[o++] = (char)c;
        else if (c < 0x800) { out[o++] = (char)(0xC0 | (c >> 6)); out[o++] = (char)(0x80 | (c & 0x3F)); }
        else if (c < 0xD800 || c > 0xDFFF) { out[o++] = (char)(0xE0 | (c >> 12)); out[o++] = (char)(0x80 | ((c >> 6) & 0x3F)); out[o++] = (char)(0x80 | (c & 0x3F)); }
    }
    out[o] = 0;
    while (o > 0 && out[o - 1] == ' ') out[--o] = 0;
    return o > 0 ? (*env)->NewStringUTF(env, out) : NULL;
}

JNIEXPORT jlong JNICALL JNI(nativeFramesPlayed)(JNIEnv *env, jclass clazz, jlong handle) {
    stream_t *s = (stream_t *)(intptr_t)handle;
    return s ? (jlong)atomic_load(&s->frames_played) : 0;
}

JNIEXPORT jlong JNICALL JNI(nativeFramesQueued)(JNIEnv *env, jclass clazz, jlong handle) {
    stream_t *s = (stream_t *)(intptr_t)handle;
    if (!s) return 0;
    return (jlong)(atomic_load(&s->write_pos) - atomic_load(&s->read_pos));
}

JNIEXPORT jlong JNICALL JNI(nativeCapacityFrames)(JNIEnv *env, jclass clazz, jlong handle) {
    stream_t *s = (stream_t *)(intptr_t)handle;
    return s ? (jlong)s->ring_frames : 0;
}

JNIEXPORT jint JNICALL JNI(nativeUnderruns)(JNIEnv *env, jclass clazz, jlong handle) {
    stream_t *s = (stream_t *)(intptr_t)handle;
    return s ? atomic_load(&s->underruns) : 0;
}

JNIEXPORT jboolean JNICALL JNI(nativeFailed)(JNIEnv *env, jclass clazz, jlong handle) {
    stream_t *s = (stream_t *)(intptr_t)handle;
    return (jboolean)(s ? atomic_load(&s->failed) : 1);
}

JNIEXPORT jdouble JNICALL JNI(nativeMeasuredRate)(JNIEnv *env, jclass clazz, jlong handle) {
    stream_t *s = (stream_t *)(intptr_t)handle;
    if (!s) return 0;
    double fpp = atomic_load(&s->feedback_fpp);
    return fpp > 0 ? fpp * s->packets_per_sec : 0;
}

JNIEXPORT jstring JNICALL JNI(nativeError)(JNIEnv *env, jclass clazz, jlong handle) {
    stream_t *s = (stream_t *)(intptr_t)handle;
    return (*env)->NewStringUTF(env, s ? s->error : "");
}

JNIEXPORT void JNICALL JNI(nativeSetDiagnosticsEnabled)(JNIEnv *env, jclass clazz, jlong handle, jboolean enabled) {
    stream_t *s = (stream_t *)(intptr_t)handle;
    if (s) usb_diag_set_enabled(&s->diagnostics, enabled);
}

JNIEXPORT jlongArray JNICALL JNI(nativeDiagnosticSnapshot)(JNIEnv *env, jclass clazz, jlong handle) {
    long long values[USB_DIAG_VALUES];
    jlong output[USB_DIAG_VALUES];
    diagnostic_snapshot((stream_t *)(intptr_t)handle, values);
    for (int i = 0; i < USB_DIAG_VALUES; i++) output[i] = (jlong)values[i];
    jlongArray result = (*env)->NewLongArray(env, USB_DIAG_VALUES);
    if (result) (*env)->SetLongArrayRegion(env, result, 0, USB_DIAG_VALUES, output);
    return result;
}

JNIEXPORT jlongArray JNICALL JNI(nativeDiagnosticErrors)(JNIEnv *env, jclass clazz, jlong handle) {
    stream_t *s = (stream_t *)(intptr_t)handle;
    long long values[USB_DIAG_ERROR_CAPACITY * USB_DIAG_ERROR_FIELDS];
    jlong output[USB_DIAG_ERROR_CAPACITY * USB_DIAG_ERROR_FIELDS];
    if (!s) return (*env)->NewLongArray(env, 0);
    while (atomic_flag_test_and_set_explicit(&s->diagnostics.error_lock, memory_order_acquire)) {}
    int count = usb_diag_copy_errors(&s->diagnostics, values, USB_DIAG_ERROR_CAPACITY);
    int length = count * USB_DIAG_ERROR_FIELDS;
    for (int i = 0; i < length; i++) output[i] = (jlong)values[i];
    jlongArray result = (*env)->NewLongArray(env, length);
    if (result && length) (*env)->SetLongArrayRegion(env, result, 0, length, output);
    if (result && !(*env)->ExceptionCheck(env)) usb_diag_consume_errors(&s->diagnostics, count);
    atomic_flag_clear_explicit(&s->diagnostics.error_lock, memory_order_release);
    return result;
}

JNIEXPORT void JNICALL JNI(nativeStop)(JNIEnv *env, jclass clazz, jlong handle) {
    stream_t *s = (stream_t *)(intptr_t)handle;
    if (!s) return;
    atomic_store(&s->running, 0);
    if (s->thread_started) {
        for (int i = 0; i < DATA_URBS; i++) ioctl(s->fd, USBDEVFS_DISCARDURB, s->data[i].urb);
        for (int i = 0; i < FEEDBACK_URBS; i++) if (s->feedback[i].urb) ioctl(s->fd, USBDEVFS_DISCARDURB, s->feedback[i].urb);
        pthread_join(s->thread, NULL);
    }
    free_stream(s);
}
