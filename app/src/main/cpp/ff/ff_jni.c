// FfmpegNative 的 JNI 层：只做参数转换，解码逻辑在 ff_core.c。
#include <jni.h>
#include <stdlib.h>
#include <stdio.h>
#include <string.h>

#include "ff_core.h"

#define JNI_FN(name) Java_com_olbyine_music_playback_FfmpegNative_##name

typedef struct {
    FfDecoder *decoder;
    uint8_t *scratch;
    int scratch_len;
} Handle;

static void throw_io(JNIEnv *env, const char *message) {
    jclass cls = (*env)->FindClass(env, "java/io/IOException");
    if (cls) (*env)->ThrowNew(env, cls, message);
}

static const char *ext_chars(JNIEnv *env, jstring ext) {
    return ext ? (*env)->GetStringUTFChars(env, ext, NULL) : NULL;
}

JNIEXPORT jlong JNICALL JNI_FN(nativeOpen)(JNIEnv *env, jclass clazz, jint fd, jstring ext) {
    (void)clazz;
    char err[160] = "FFmpeg 无法打开这个文件";
    const char *e = ext_chars(env, ext);
    FfDecoder *decoder = ff_open(fd, e, err, sizeof(err));
    if (e) (*env)->ReleaseStringUTFChars(env, ext, e);
    if (!decoder) {
        throw_io(env, err);
        return 0;
    }
    Handle *h = calloc(1, sizeof(Handle));
    if (!h) {
        ff_close(decoder);
        throw_io(env, "内存不足");
        return 0;
    }
    h->decoder = decoder;
    return (jlong)(intptr_t)h;
}

JNIEXPORT jlongArray JNICALL JNI_FN(nativeInfo)(JNIEnv *env, jclass clazz, jlong handle) {
    (void)clazz;
    const FfInfo *info = ff_info(((Handle *)(intptr_t)handle)->decoder);
    jlong values[8] = {
        info->sample_rate, info->channels, info->source_channels, info->out_format,
        info->bytes_per_frame, info->total_frames, info->bits_per_raw, info->bitrate,
    };
    jlongArray out = (*env)->NewLongArray(env, 8);
    if (out) (*env)->SetLongArrayRegion(env, out, 0, 8, values);
    return out;
}

JNIEXPORT jstring JNICALL JNI_FN(nativeCodec)(JNIEnv *env, jclass clazz, jlong handle) {
    (void)clazz;
    const FfInfo *info = ff_info(((Handle *)(intptr_t)handle)->decoder);
    char text[100];
    snprintf(text, sizeof(text), "%s/%s", info->format, info->codec);
    return (*env)->NewStringUTF(env, text);
}

JNIEXPORT jint JNICALL JNI_FN(nativeSeek)(JNIEnv *env, jclass clazz, jlong handle, jlong frame) {
    (void)env;
    (void)clazz;
    return ff_seek(((Handle *)(intptr_t)handle)->decoder, frame);
}

JNIEXPORT jint JNICALL JNI_FN(nativeRead)(JNIEnv *env, jclass clazz, jlong handle, jbyteArray buffer, jint offset, jint length) {
    (void)clazz;
    Handle *h = (Handle *)(intptr_t)handle;
    if (length <= 0) return 0;
    if (h->scratch_len < length) {
        uint8_t *next = realloc(h->scratch, (size_t)length);
        if (!next) return -1;
        h->scratch = next;
        h->scratch_len = length;
    }
    int got = ff_read(h->decoder, h->scratch, length);
    if (got > 0) (*env)->SetByteArrayRegion(env, buffer, offset, got, (const jbyte *)h->scratch);
    return got;
}

JNIEXPORT void JNICALL JNI_FN(nativeClose)(JNIEnv *env, jclass clazz, jlong handle) {
    (void)env;
    (void)clazz;
    Handle *h = (Handle *)(intptr_t)handle;
    if (!h) return;
    ff_close(h->decoder);
    free(h->scratch);
    free(h);
}

/// 返回 [long[]{时长ms, 采样率, 声道, 位深, 码率}, 编码名, 封装名, 标签文本, 封面]
JNIEXPORT jobjectArray JNICALL JNI_FN(nativeProbe)(JNIEnv *env, jclass clazz, jint fd, jstring ext) {
    (void)clazz;
    FfProbe probe;
    const char *e = ext_chars(env, ext);
    int ok = ff_probe(fd, e, &probe);
    if (e) (*env)->ReleaseStringUTFChars(env, ext, e);
    if (ok != 0) return NULL;
    jclass object = (*env)->FindClass(env, "java/lang/Object");
    jobjectArray out = (*env)->NewObjectArray(env, 5, object, NULL);
    if (out) {
        jlong numbers[5] = { probe.duration_ms, probe.sample_rate, probe.channels, probe.bits, probe.bitrate };
        jlongArray values = (*env)->NewLongArray(env, 5);
        (*env)->SetLongArrayRegion(env, values, 0, 5, numbers);
        (*env)->SetObjectArrayElement(env, out, 0, values);
        (*env)->SetObjectArrayElement(env, out, 1, (*env)->NewStringUTF(env, probe.codec));
        (*env)->SetObjectArrayElement(env, out, 2, (*env)->NewStringUTF(env, probe.format));
        if (probe.tags) {
            // 标签可能不是合法的 UTF-8（老文件常见 GBK），按字节交给 Java 去判断编码
            jsize len = (jsize)strlen(probe.tags);
            jbyteArray tags = (*env)->NewByteArray(env, len);
            (*env)->SetByteArrayRegion(env, tags, 0, len, (const jbyte *)probe.tags);
            (*env)->SetObjectArrayElement(env, out, 3, tags);
        }
        if (probe.cover && probe.cover_size > 0) {
            jbyteArray cover = (*env)->NewByteArray(env, probe.cover_size);
            (*env)->SetByteArrayRegion(env, cover, 0, probe.cover_size, (const jbyte *)probe.cover);
            (*env)->SetObjectArrayElement(env, out, 4, cover);
        }
    }
    ff_probe_free(&probe);
    return out;
}
