#include "ff_core.h"

#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <sys/stat.h>
#include <unistd.h>

#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/opt.h>
#include <libavutil/channel_layout.h>
#include <libswresample/swresample.h>

#define IO_BUFFER 65536

typedef struct {
    int fd;
    int64_t pos;
    int64_t size;
} IoCtx;

struct FfDecoder {
    IoCtx io;
    AVIOContext *avio;
    AVFormatContext *fmt;
    AVCodecContext *dec;
    SwrContext *swr;
    AVPacket *pkt;
    AVFrame *frame;
    int stream;
    AVRational tb;
    int64_t start_pts;
    FfInfo info;
    int sample_fmt_out; // swr 的输出格式（24 位也先出 S32 再打包）
    // swr 当前的输入参数，变了就重建
    int swr_in_fmt;
    int swr_in_rate;
    AVChannelLayout swr_in_layout;
    uint8_t *pend;
    int pend_cap;
    int pend_len;
    int pend_off;
    int64_t pos_bytes; // 已经交出去的 PCM 字节
    int64_t total_bytes; // -1 = 不知道
    int64_t skip_to; // 定位后要精确对齐到的帧，-1 = 不用
    int64_t next_frame; // 下一帧解码结果的起始帧号（没有时间戳的格式靠它数）
    char ext[16];
    int eof;
    int drained;
    int primed; // 打开时先解出的第一帧还没交出去
};

static int io_read(void *opaque, uint8_t *buf, int size) {
    IoCtx *io = opaque;
    ssize_t n = pread(io->fd, buf, (size_t)size, io->pos);
    if (n < 0) return AVERROR(errno);
    if (n == 0) return AVERROR_EOF;
    io->pos += n;
    return (int)n;
}

static int64_t io_seek(void *opaque, int64_t offset, int whence) {
    IoCtx *io = opaque;
    if (whence & AVSEEK_SIZE) return io->size;
    whence &= ~AVSEEK_FORCE;
    int64_t next;
    switch (whence) {
        case SEEK_SET: next = offset; break;
        case SEEK_CUR: next = io->pos + offset; break;
        case SEEK_END: next = io->size + offset; break;
        default: return -1;
    }
    if (next < 0) return -1;
    io->pos = next;
    return next;
}

/// 没有文件头的裸流：只能按扩展名指定格式和参数（参数取最常见的取值）
static const struct {
    const char *ext;
    const char *format;
    const char *options;
} RAW_FORMATS[] = {
    { "pcm", "s16le", "sample_rate=44100:ch_layout=stereo" },
    { "raw", "s16le", "sample_rate=44100:ch_layout=stereo" },
    { "aptx", "aptx", "sample_rate=44100" },
    { "aptxhd", "aptx_hd", "sample_rate=44100" },
    { "dfpwm", "dfpwm", "" },
    { "g722", "g722", "" },
    { "g726", "g726", "" },
    { "g726le", "g726le", "" },
    { "g723_1", "g723_1", "" },
    { "g729", "g729", "" },
    { "gsm", "gsm", "" },
    { "sbc", "sbc", "" },
    { "codec2raw", "codec2raw", "" },
};

static int try_open(IoCtx *io, AVIOContext **avio_out, AVFormatContext **fmt_out, const char *ext,
                    const AVInputFormat *forced, const char *options) {
    io->pos = 0;
    uint8_t *buffer = av_malloc(IO_BUFFER);
    AVIOContext *avio = avio_alloc_context(buffer, IO_BUFFER, 0, io, io_read, NULL, io_seek);
    AVFormatContext *fmt = avformat_alloc_context();
    if (!avio || !fmt) {
        if (avio) { av_freep(&avio->buffer); avio_context_free(&avio); } else av_free(buffer);
        avformat_free_context(fmt);
        return -1;
    }
    fmt->pb = avio;
    fmt->flags |= AVFMT_FLAG_CUSTOM_IO;
    AVDictionary *opts = NULL;
    if (options && *options) av_dict_parse_string(&opts, options, "=", ":", 0);
    // 名字只用来给识别格式提供扩展名线索，不会真的去打开
    char name[40];
    snprintf(name, sizeof(name), "audio.%s", ext && *ext ? ext : "bin");
    int ret = avformat_open_input(&fmt, name, forced, &opts);
    av_dict_free(&opts);
    if (ret < 0) {
        av_freep(&avio->buffer);
        avio_context_free(&avio);
        return -2;
    }
    ret = avformat_find_stream_info(fmt, NULL);
    if (ret < 0 || av_find_best_stream(fmt, AVMEDIA_TYPE_AUDIO, -1, -1, NULL, 0) < 0) {
        avformat_close_input(&fmt);
        av_freep(&avio->buffer);
        avio_context_free(&avio);
        return -3;
    }
    *avio_out = avio;
    *fmt_out = fmt;
    return 0;
}

static int open_container(IoCtx *io, const char *ext, AVIOContext **avio_out, AVFormatContext **fmt_out, char *err, size_t err_len) {
    struct stat st;
    if (fstat(io->fd, &st) != 0) {
        snprintf(err, err_len, "无法读取文件");
        return -1;
    }
    io->size = st.st_size;
    if (ext) {
        for (size_t i = 0; i < sizeof(RAW_FORMATS) / sizeof(RAW_FORMATS[0]); i++) {
            if (strcasecmp(ext, RAW_FORMATS[i].ext) != 0) continue;
            const AVInputFormat *forced = av_find_input_format(RAW_FORMATS[i].format);
            if (forced && try_open(io, avio_out, fmt_out, ext, forced, RAW_FORMATS[i].options) == 0) return 0;
            break;
        }
    }
    int ret = try_open(io, avio_out, fmt_out, ext, NULL, NULL);
    if (ret == 0) return 0;
    snprintf(err, err_len, ret == -2 ? "无法识别的音频格式" : "文件里没有能播放的音轨");
    return -1;
}

static void close_container(AVIOContext **avio, AVFormatContext **fmt) {
    if (*fmt) avformat_close_input(fmt);
    if (*avio) {
        av_freep(&(*avio)->buffer);
        avio_context_free(avio);
    }
}

static int output_format_for(const AVCodecContext *dec, const AVCodecParameters *par, int frame_fmt) {
    int bits = dec->bits_per_raw_sample > 0 ? dec->bits_per_raw_sample : par->bits_per_raw_sample;
    switch (av_get_packed_sample_fmt(frame_fmt)) {
        case AV_SAMPLE_FMT_U8:
        case AV_SAMPLE_FMT_S16:
            return FF_OUT_S16;
        case AV_SAMPLE_FMT_S32:
            if (bits > 0 && bits <= 16) return FF_OUT_S16;
            if (bits > 16 && bits <= 24) return FF_OUT_S24;
            return FF_OUT_S32;
        default:
            return FF_OUT_F32;
    }
}

static int ensure_pending(FfDecoder *d, int bytes) {
    if (d->pend_cap >= bytes) return 0;
    int cap = bytes + bytes / 2;
    uint8_t *next = realloc(d->pend, (size_t)cap);
    if (!next) return -1;
    d->pend = next;
    d->pend_cap = cap;
    return 0;
}

static int setup_swr(FfDecoder *d, const AVFrame *frame) {
    AVChannelLayout in_layout;
    if (frame->ch_layout.order == AV_CHANNEL_ORDER_UNSPEC || frame->ch_layout.nb_channels <= 0) {
        av_channel_layout_default(&in_layout, frame->ch_layout.nb_channels > 0 ? frame->ch_layout.nb_channels : d->dec->ch_layout.nb_channels);
    } else if (av_channel_layout_copy(&in_layout, &frame->ch_layout) < 0) {
        return -1;
    }
    if (d->swr && d->swr_in_fmt == frame->format && d->swr_in_rate == frame->sample_rate &&
        av_channel_layout_compare(&d->swr_in_layout, &in_layout) == 0) {
        av_channel_layout_uninit(&in_layout);
        return 0;
    }
    swr_free(&d->swr);
    AVChannelLayout out_layout;
    av_channel_layout_default(&out_layout, d->info.channels);
    int ret = swr_alloc_set_opts2(&d->swr, &out_layout, d->sample_fmt_out, d->info.sample_rate,
                                  &in_layout, frame->format, frame->sample_rate, 0, NULL);
    if (ret >= 0 && in_layout.nb_channels > d->info.channels) {
        // 多声道缩混时把总量压到满幅以内，不会削波
        av_opt_set_double(d->swr, "rematrix_maxval", 1.0, 0);
    }
    if (ret >= 0) ret = swr_init(d->swr);
    av_channel_layout_uninit(&out_layout);
    if (ret < 0) {
        av_channel_layout_uninit(&in_layout);
        swr_free(&d->swr);
        return -1;
    }
    av_channel_layout_uninit(&d->swr_in_layout);
    d->swr_in_layout = in_layout;
    d->swr_in_fmt = frame->format;
    d->swr_in_rate = frame->sample_rate;
    return 0;
}

/// 把 d->frame 转成输出 PCM 放进 pend。返回 0 成功。
static int convert_frame(FfDecoder *d) {
    AVFrame *frame = d->frame;
    if (setup_swr(d, frame) < 0) return -1;
    int max_out = swr_get_out_samples(d->swr, frame->nb_samples) + 32;
    int swr_bpf = av_get_bytes_per_sample(d->sample_fmt_out) * d->info.channels;
    if (ensure_pending(d, max_out * swr_bpf) < 0) return -1;
    uint8_t *out[1] = { d->pend };
    int got = swr_convert(d->swr, out, max_out, (const uint8_t **)frame->extended_data, frame->nb_samples);
    if (got < 0) return -1;
    if (d->info.out_format == FF_OUT_S24) {
        // S32 → 打包 24 位：小端，丢掉最低的一个字节
        int samples = got * d->info.channels;
        uint8_t *src = d->pend;
        uint8_t *dst = d->pend;
        for (int i = 0; i < samples; i++) {
            dst[0] = src[1];
            dst[1] = src[2];
            dst[2] = src[3];
            src += 4;
            dst += 3;
        }
    }
    d->pend_len = got * d->info.bytes_per_frame;
    d->pend_off = 0;
    return 0;
}

/// 解出下一帧到 d->frame。返回 1 = 有帧，0 = 结束，负数 = 出错。
static int decode_frame(FfDecoder *d) {
    for (;;) {
        int ret = avcodec_receive_frame(d->dec, d->frame);
        if (ret == 0) return 1;
        if (ret == AVERROR_EOF) return 0;
        if (ret != AVERROR(EAGAIN)) return ret;
        if (d->eof) {
            if (d->drained) return 0;
            avcodec_send_packet(d->dec, NULL);
            d->drained = 1;
            continue;
        }
        ret = av_read_frame(d->fmt, d->pkt);
        if (ret < 0) {
            d->eof = 1;
            continue;
        }
        if (d->pkt->stream_index == d->stream) {
            ret = avcodec_send_packet(d->dec, d->pkt);
            // 坏包跳过，继续往下解
            (void)ret;
        }
        av_packet_unref(d->pkt);
    }
}

/// 填充 pend；处理定位后的精确对齐。返回 1 = 有数据，0 = 结束，负数 = 出错。
static int fill(FfDecoder *d) {
    for (;;) {
        if (d->primed) {
            d->primed = 0;
        } else {
            int ret = decode_frame(d);
            if (ret <= 0) return ret;
        }
        if (d->frame->nb_samples <= 0) continue;
        int64_t ts = d->frame->best_effort_timestamp;
        int ret = convert_frame(d);
        av_frame_unref(d->frame);
        if (ret < 0) return -1;
        if (d->pend_len == 0) continue;
        if (d->skip_to < 0) {
            int64_t frames = d->pend_len / d->info.bytes_per_frame;
            d->next_frame = ts != AV_NOPTS_VALUE
                ? av_rescale_q(ts - d->start_pts, d->tb, (AVRational){1, d->info.sample_rate}) + frames
                : d->next_frame + frames;
        }
        if (d->skip_to >= 0) {
            int64_t frames = d->pend_len / d->info.bytes_per_frame;
            int64_t start = ts != AV_NOPTS_VALUE
                ? av_rescale_q(ts - d->start_pts, d->tb, (AVRational){1, d->info.sample_rate})
                : d->next_frame;
            d->next_frame = start + frames;
            if (start + frames <= d->skip_to) {
                d->pend_len = 0;
                continue;
            }
            if (start < d->skip_to) d->pend_off = (int)((d->skip_to - start) * d->info.bytes_per_frame);
            d->pos_bytes = d->skip_to * d->info.bytes_per_frame;
            d->skip_to = -1;
        }
        return 1;
    }
}

static int pcm_bits(const AVCodecParameters *par) {
    if (par->bits_per_raw_sample > 0) return par->bits_per_raw_sample;
    // PCM 编码的位深写在编码类型里（pcm_s16le 之类），bits_per_raw_sample 往往是 0
    if (par->codec_id >= AV_CODEC_ID_PCM_S16LE && par->codec_id < AV_CODEC_ID_ADPCM_IMA_QT) {
        return av_get_bits_per_sample(par->codec_id);
    }
    return 0;
}

/// 没有标时长的裸流（aptX、G.723.1…）：把包从头数一遍。返回时长（流时间基），-1 = 数不出来。
/// 数完之后读位置在文件末尾，调用方要重新打开或定位。
static int64_t scan_duration(AVFormatContext *fmt, int stream) {
    AVPacket *pkt = av_packet_alloc();
    if (!pkt) return -1;
    int64_t total = 0;
    int64_t last_end = -1;
    int ok = 1;
    while (av_read_frame(fmt, pkt) >= 0) {
        if (pkt->stream_index == stream) {
            if (pkt->pts != AV_NOPTS_VALUE && pkt->duration > 0) {
                int64_t end = pkt->pts + pkt->duration;
                if (end > last_end) last_end = end;
            }
            if (pkt->duration > 0) total += pkt->duration;
            else ok = 0;
        }
        av_packet_unref(pkt);
    }
    av_packet_free(&pkt);
    if (last_end > 0) return last_end;
    return ok && total > 0 ? total : -1;
}

/// 关掉再重新打开文件，回到开头（不支持定位的格式靠这个回退）
static int reopen(FfDecoder *d) {
    close_container(&d->avio, &d->fmt);
    char err[64];
    if (open_container(&d->io, d->ext[0] ? d->ext : NULL, &d->avio, &d->fmt, err, sizeof(err)) < 0) return -1;
    if (d->stream >= (int)d->fmt->nb_streams) return -1;
    for (unsigned i = 0; i < d->fmt->nb_streams; i++) {
        if ((int)i != d->stream) d->fmt->streams[i]->discard = AVDISCARD_ALL;
    }
    return 0;
}

FfDecoder *ff_open(int fd, const char *ext, char *err, size_t err_len) {
    FfDecoder *d = calloc(1, sizeof(FfDecoder));
    if (!d) return NULL;
    d->io.fd = dup(fd);
    d->skip_to = -1;
    if (ext) snprintf(d->ext, sizeof(d->ext), "%s", ext);
    if (d->io.fd < 0) {
        snprintf(err, err_len, "无法打开文件");
        free(d);
        return NULL;
    }
    if (open_container(&d->io, ext, &d->avio, &d->fmt, err, err_len) < 0) {
        close(d->io.fd);
        free(d);
        return NULL;
    }
    const AVCodec *codec = NULL;
    d->stream = av_find_best_stream(d->fmt, AVMEDIA_TYPE_AUDIO, -1, -1, &codec, 0);
    if (d->stream < 0 || !codec) {
        snprintf(err, err_len, d->stream == AVERROR_DECODER_NOT_FOUND ? "不支持这种音频编码" : "文件里没有音轨");
        ff_close(d);
        return NULL;
    }
    for (unsigned i = 0; i < d->fmt->nb_streams; i++) {
        if ((int)i != d->stream) d->fmt->streams[i]->discard = AVDISCARD_ALL;
    }
    AVStream *st = d->fmt->streams[d->stream];
    d->tb = st->time_base;
    d->start_pts = st->start_time != AV_NOPTS_VALUE ? st->start_time : 0;
    d->dec = avcodec_alloc_context3(codec);
    d->pkt = av_packet_alloc();
    d->frame = av_frame_alloc();
    if (!d->dec || !d->pkt || !d->frame || avcodec_parameters_to_context(d->dec, st->codecpar) < 0) {
        snprintf(err, err_len, "内存不足");
        ff_close(d);
        return NULL;
    }
    d->dec->pkt_timebase = st->time_base;
    int64_t scanned = -1;
    if ((st->duration == AV_NOPTS_VALUE || st->duration <= 0) &&
        (d->fmt->duration == AV_NOPTS_VALUE || d->fmt->duration <= 0)) {
        scanned = scan_duration(d->fmt, d->stream);
        if (reopen(d) < 0) {
            snprintf(err, err_len, "无法重新打开文件");
            ff_close(d);
            return NULL;
        }
        st = d->fmt->streams[d->stream];
    }
    if (avcodec_open2(d->dec, codec, NULL) < 0) {
        snprintf(err, err_len, "解码器启动失败");
        ff_close(d);
        return NULL;
    }
    // 先解出第一帧，按真实的采样格式 / 声道决定输出格式
    int ret = decode_frame(d);
    if (ret <= 0) {
        snprintf(err, err_len, "解不出声音");
        ff_close(d);
        return NULL;
    }
    d->primed = 1;
    FfInfo *info = &d->info;
    info->sample_rate = d->frame->sample_rate > 0 ? d->frame->sample_rate : d->dec->sample_rate;
    info->source_channels = d->frame->ch_layout.nb_channels > 0 ? d->frame->ch_layout.nb_channels : d->dec->ch_layout.nb_channels;
    info->channels = info->source_channels > 2 ? 2 : (info->source_channels > 0 ? info->source_channels : 2);
    info->out_format = output_format_for(d->dec, st->codecpar, d->frame->format);
    switch (info->out_format) {
        case FF_OUT_S16: d->sample_fmt_out = AV_SAMPLE_FMT_S16; info->bytes_per_frame = 2 * info->channels; break;
        case FF_OUT_S24: d->sample_fmt_out = AV_SAMPLE_FMT_S32; info->bytes_per_frame = 3 * info->channels; break;
        case FF_OUT_S32: d->sample_fmt_out = AV_SAMPLE_FMT_S32; info->bytes_per_frame = 4 * info->channels; break;
        default: d->sample_fmt_out = AV_SAMPLE_FMT_FLT; info->bytes_per_frame = 4 * info->channels; break;
    }
    info->bits_per_raw = d->dec->bits_per_raw_sample > 0 ? d->dec->bits_per_raw_sample : pcm_bits(st->codecpar);
    info->bitrate = st->codecpar->bit_rate > 0 ? st->codecpar->bit_rate : d->fmt->bit_rate;
    snprintf(info->codec, sizeof(info->codec), "%s", codec->name);
    snprintf(info->format, sizeof(info->format), "%s", d->fmt->iformat->name);
    info->total_frames = -1;
    if (st->duration != AV_NOPTS_VALUE && st->duration > 0) {
        info->total_frames = av_rescale_q(st->duration, st->time_base, (AVRational){1, info->sample_rate});
    } else if (d->fmt->duration != AV_NOPTS_VALUE && d->fmt->duration > 0) {
        info->total_frames = av_rescale(d->fmt->duration, info->sample_rate, AV_TIME_BASE);
    } else if (scanned > 0) {
        info->total_frames = av_rescale_q(scanned, st->time_base, (AVRational){1, info->sample_rate});
    }
    d->total_bytes = info->total_frames >= 0 ? info->total_frames * info->bytes_per_frame : -1;
    // 第一帧通常从 0 开始；对齐到 0，免得开头的时间戳偏移让前几毫秒被丢掉或错位
    d->skip_to = 0;
    return d;
}

const FfInfo *ff_info(const FfDecoder *d) { return &d->info; }

int ff_seek(FfDecoder *d, int64_t frame) {
    if (frame < 0) frame = 0;
    if (d->skip_to < 0 && frame * d->info.bytes_per_frame == d->pos_bytes) return 0;
    if (d->primed && frame == 0) {
        d->skip_to = 0;
        d->pos_bytes = 0;
        return 0;
    }
    int64_t current = d->pos_bytes / d->info.bytes_per_frame;
    // 往前多退一点再解到目标：MDCT 类编码（AAC / AC3 / Opus / WMA）要上一帧做重叠，
    // MP3 有比特池，直接从目标帧开始解，开头几十毫秒会是错的
    int64_t preroll = d->info.sample_rate / 4;
    int64_t from = frame > preroll ? frame - preroll : 0;
    int64_t ts = av_rescale_q(from, (AVRational){1, d->info.sample_rate}, d->tb) + d->start_pts;
    int ret = av_seek_frame(d->fmt, d->stream, ts, AVSEEK_FLAG_BACKWARD);
    if (ret < 0) ret = avformat_seek_file(d->fmt, d->stream, INT64_MIN, ts, ts, 0);
    if (ret < 0) {
        // 格式本身不支持定位（KVAG、Westwood AUD、G.726…）：往后就接着解下去丢掉，往前就从头重开
        if (frame >= current && d->skip_to < 0 && !d->primed) {
            int64_t buffered_end = d->next_frame;
            if (frame < buffered_end && d->pend_len > 0) {
                d->pend_off = d->pend_len - (int)((buffered_end - frame) * d->info.bytes_per_frame);
            } else {
                d->pend_len = 0;
                d->pend_off = 0;
                d->skip_to = frame;
            }
            d->pos_bytes = frame * d->info.bytes_per_frame;
            return 0;
        }
        if (reopen(d) < 0) return -1;
        d->next_frame = 0;
    }
    avcodec_flush_buffers(d->dec);
    if (d->swr) swr_init(d->swr);
    av_frame_unref(d->frame);
    d->primed = 0;
    d->eof = 0;
    d->drained = 0;
    d->pend_len = 0;
    d->pend_off = 0;
    d->skip_to = frame;
    d->pos_bytes = frame * d->info.bytes_per_frame;
    return 0;
}

int ff_read(FfDecoder *d, uint8_t *out, int len) {
    int produced = 0;
    while (produced < len) {
        int64_t room = len - produced;
        if (d->total_bytes >= 0) {
            int64_t left = d->total_bytes - d->pos_bytes;
            if (left <= 0) break;
            if (room > left) room = left;
        }
        if (d->pend_off >= d->pend_len) {
            int ret = fill(d);
            if (ret < 0) return produced > 0 ? produced : -1;
            if (ret == 0) {
                // 解完了但标称长度还没到：补静音，保证总长度和文件头写的一致
                if (d->total_bytes < 0) break;
                memset(out + produced, 0, (size_t)room);
                produced += (int)room;
                d->pos_bytes += room;
                continue;
            }
            continue;
        }
        int n = d->pend_len - d->pend_off;
        if (n > room) n = (int)room;
        memcpy(out + produced, d->pend + d->pend_off, (size_t)n);
        d->pend_off += n;
        produced += n;
        d->pos_bytes += n;
    }
    return produced;
}

void ff_close(FfDecoder *d) {
    if (!d) return;
    swr_free(&d->swr);
    av_channel_layout_uninit(&d->swr_in_layout);
    av_frame_free(&d->frame);
    av_packet_free(&d->pkt);
    avcodec_free_context(&d->dec);
    close_container(&d->avio, &d->fmt);
    if (d->io.fd >= 0) close(d->io.fd);
    free(d->pend);
    free(d);
}

// ───────────────────────── 标签 ─────────────────────────

static void append_tag(char **buf, size_t *len, size_t *cap, const char *key, const char *value) {
    if (!value || !*value) return;
    size_t need = strlen(key) + strlen(value) + 3;
    if (*len + need + 1 > *cap) {
        size_t next = (*cap + need) * 2;
        char *grown = realloc(*buf, next);
        if (!grown) return;
        *buf = grown;
        *cap = next;
    }
    int written = snprintf(*buf + *len, *cap - *len, "%s=", key);
    *len += (size_t)written;
    // 值里的换行换成 0x1E，免得拆行时错位；歌词要靠它还原
    for (const char *p = value; *p; p++) {
        if (*p == '\r' && p[1] == '\n') continue;
        (*buf)[(*len)++] = (*p == '\n' || *p == '\r') ? 0x1E : *p;
    }
    (*buf)[(*len)++] = '\n';
    (*buf)[*len] = 0;
}

static void collect_tags(AVDictionary *dict, char **buf, size_t *len, size_t *cap) {
    const AVDictionaryEntry *e = NULL;
    while ((e = av_dict_iterate(dict, e))) {
        char key[64];
        size_t i = 0;
        for (; e->key[i] && i < sizeof(key) - 1; i++) {
            char c = e->key[i];
            key[i] = (c >= 'A' && c <= 'Z') ? (char)(c + 32) : c;
        }
        key[i] = 0;
        append_tag(buf, len, cap, key, e->value);
    }
}

int ff_probe(int fd, const char *ext, FfProbe *out) {
    memset(out, 0, sizeof(*out));
    IoCtx io = { .fd = dup(fd) };
    if (io.fd < 0) return -1;
    AVIOContext *avio = NULL;
    AVFormatContext *fmt = NULL;
    char err[128];
    if (open_container(&io, ext, &avio, &fmt, err, sizeof(err)) < 0) {
        close(io.fd);
        return -1;
    }
    int stream = av_find_best_stream(fmt, AVMEDIA_TYPE_AUDIO, -1, -1, NULL, 0);
    if (stream < 0) {
        close_container(&avio, &fmt);
        close(io.fd);
        return -1;
    }
    AVStream *st = fmt->streams[stream];
    AVCodecParameters *par = st->codecpar;
    out->sample_rate = par->sample_rate;
    out->channels = par->ch_layout.nb_channels;
    out->bits = pcm_bits(par);
    out->bitrate = par->bit_rate > 0 ? par->bit_rate : fmt->bit_rate;
    if (st->duration != AV_NOPTS_VALUE && st->duration > 0) {
        out->duration_ms = av_rescale_q(st->duration, st->time_base, (AVRational){1, 1000});
    } else if (fmt->duration != AV_NOPTS_VALUE && fmt->duration > 0) {
        out->duration_ms = fmt->duration / 1000;
    } else {
        int64_t scanned = scan_duration(fmt, stream);
        if (scanned > 0) out->duration_ms = av_rescale_q(scanned, st->time_base, (AVRational){1, 1000});
    }
    const AVCodecDescriptor *desc = avcodec_descriptor_get(par->codec_id);
    snprintf(out->codec, sizeof(out->codec), "%s", desc ? desc->name : "");
    snprintf(out->format, sizeof(out->format), "%s", fmt->iformat->name);
    size_t len = 0, cap = 0;
    collect_tags(fmt->metadata, &out->tags, &len, &cap);
    collect_tags(st->metadata, &out->tags, &len, &cap);
    for (unsigned i = 0; i < fmt->nb_streams && !out->cover; i++) {
        AVStream *s = fmt->streams[i];
        if ((s->disposition & AV_DISPOSITION_ATTACHED_PIC) && s->attached_pic.size > 0) {
            out->cover = malloc((size_t)s->attached_pic.size);
            if (out->cover) {
                memcpy(out->cover, s->attached_pic.data, (size_t)s->attached_pic.size);
                out->cover_size = s->attached_pic.size;
            }
        } else if (s->codecpar->codec_type == AVMEDIA_TYPE_ATTACHMENT && s->codecpar->extradata_size > 0) {
            const AVDictionaryEntry *mime = av_dict_get(s->metadata, "mimetype", NULL, 0);
            if (mime && strncmp(mime->value, "image/", 6) == 0) {
                out->cover = malloc((size_t)s->codecpar->extradata_size);
                if (out->cover) {
                    memcpy(out->cover, s->codecpar->extradata, (size_t)s->codecpar->extradata_size);
                    out->cover_size = s->codecpar->extradata_size;
                }
            }
        }
    }
    close_container(&avio, &fmt);
    close(io.fd);
    return 0;
}

void ff_probe_free(FfProbe *p) {
    free(p->tags);
    free(p->cover);
    p->tags = NULL;
    p->cover = NULL;
}
