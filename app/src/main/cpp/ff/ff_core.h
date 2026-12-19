// FFmpeg 解码核心（纯 C，不依赖 JNI，电脑上也能直接测）。
// 打开一个文件描述符，解出第一条音轨，按需转成 16 / 24 / 32 位整数或 32 位浮点的交错 PCM；
// 超过两个声道的缩混成立体声。支持按采样帧精确定位。
#pragma once
#include <stdint.h>
#include <stddef.h>

typedef struct FfDecoder FfDecoder;

enum { FF_OUT_S16 = 0, FF_OUT_S24 = 1, FF_OUT_S32 = 2, FF_OUT_F32 = 3 };

typedef struct {
    int sample_rate;
    int channels;        // 输出声道数（1 或 2）
    int source_channels; // 文件里的声道数
    int out_format;      // FF_OUT_*
    int bytes_per_frame; // 输出一帧（所有声道）的字节数
    int64_t total_frames; // 估计的总帧数，-1 = 不知道
    int bits_per_raw;    // 源位深，0 = 不知道（有损格式）
    int64_t bitrate;
    char codec[48];      // 解码器名，比如 "wavpack"
    char format[48];     // 封装名，比如 "wv"
} FfInfo;

/// 打开 fd（内部会 dup，一份调用方可以自己关）。失败返回 NULL，err 写入原因。
/// ext：文件扩展名（不带点，可为 NULL），用来帮 FFmpeg 识别没有文件头的裸流。
FfDecoder *ff_open(int fd, const char *ext, char *err, size_t err_len);
const FfInfo *ff_info(const FfDecoder *d);
/// 定位到第 frame 个输出采样帧。成功返回 0。
int ff_seek(FfDecoder *d, int64_t frame);
/// 读最多 len 字节 PCM 到 out，返回读到的字节数；0 = 结束；负数 = 出错。
/// 总帧数已知时，结尾不够会补静音、多出来会截掉，保证和 total_frames 一致。
int ff_read(FfDecoder *d, uint8_t *out, int len);
void ff_close(FfDecoder *d);

/// 只读标签和格式，不解码。tags 写成 "key=value\n" 形式；cover 由调用方 free。
typedef struct {
    int64_t duration_ms;
    int sample_rate;
    int channels;
    int bits;
    int64_t bitrate;
    char codec[48];
    char format[48];
    char *tags;        // malloc 出来的，调用方 free
    uint8_t *cover;    // 内嵌封面，调用方 free
    int cover_size;
} FfProbe;

int ff_probe(int fd, const char *ext, FfProbe *out);
void ff_probe_free(FfProbe *p);
