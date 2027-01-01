package com.olbyine.music.playback.usb

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.olbyine.music.diagnostics.VerboseLog
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 系统把线控、蓝牙的按键交给「最近用系统音频播过声音」的应用。USB 独占绕过了系统音频，
 * 系统不知道 Olbyine 在播，小尾巴的播放/切歌键就没人接。开始播放时放一小段无声的系统音频来认领。
 */
internal object MediaKeyClaim {
    private const val RATE = 48_000
    private const val HOLD_MS = 250L
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "media-key-claim").apply { isDaemon = true } }
    private val busy = AtomicBoolean()

    fun claim() {
        if (!busy.compareAndSet(false, true)) return
        worker.execute {
            try {
                playSilence()
            } catch (error: Exception) {
                VerboseLog.w("OlbyineUsbDriver", "media key claim failed: ${error.message}")
            } finally {
                busy.set(false)
            }
        }
    }

    private fun playSilence() {
        val silence = ByteArray(RATE / 5 * 2)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setSampleRate(RATE)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(silence.size)
            .build()
        try {
            track.write(silence, 0, silence.size)
            track.play()
            Thread.sleep(HOLD_MS)
        } finally {
            track.release()
        }
    }
}
