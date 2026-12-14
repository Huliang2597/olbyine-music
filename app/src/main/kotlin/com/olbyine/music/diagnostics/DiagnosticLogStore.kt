package com.olbyine.music.diagnostics

import java.io.File
import java.io.RandomAccessFile

enum class DiagnosticStopReason { NONE, MANUAL, EXPIRED, IO_ERROR }

data class DiagnosticSnapshot(
    val recording: Boolean = false,
    val bytes: Long = 0L,
    val startedAtMs: Long = 0L,
    val reason: DiagnosticStopReason = DiagnosticStopReason.NONE,
)

enum class DiagnosticEvent {
    SESSION_START, SESSION_STOP, APP_PROCESS, PLATFORM_API, APP_VERSION,
    PLAYBACK_CONNECTED, PLAYBACK_STATE, PLAYBACK_ERROR, PLAYBACK_SEEK,
    USB_DRIVER_STATE, USB_SYSTEM_STATE,
}

internal class DiagnosticLogStore(
    private val directory: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long = { System.nanoTime() / 1_000_000L },
    private val bootCount: () -> Int = { 0 },
) {
    private val logFile = File(directory, "diagnostic.log")
    private val metadataFile = File(directory, "session.state")
    private val savedSession = runCatching { metadataFile.readLines() }.getOrDefault(emptyList())
    private var current = runCatching {
        DiagnosticSnapshot(savedSession[0].toBooleanStrict(), logFile.length(), savedSession[1].toLong(), DiagnosticStopReason.valueOf(savedSession[2]))
    }.getOrDefault(DiagnosticSnapshot(bytes = logFile.length()))
    private var sessionBoot = savedSession.getOrNull(4)?.toIntOrNull() ?: bootCount()
    private var elapsedDeadline = savedSession.getOrNull(3)?.toLongOrNull()
        ?: (elapsed() + (SESSION_MS - (clock() - current.startedAtMs).coerceAtLeast(0L)).coerceIn(0L, SESSION_MS))

    private fun fail() {
        current = current.copy(recording = false, bytes = logFile.length(), reason = DiagnosticStopReason.IO_ERROR)
        runCatching { persist() }
    }

    private fun expire() {
        if (current.recording && (sessionBoot != bootCount() || clock() - current.startedAtMs >= SESSION_MS || clock() < current.startedAtMs || elapsed() >= elapsedDeadline)) {
            append(DiagnosticEvent.SESSION_STOP, DiagnosticStopReason.EXPIRED.ordinal, 0)
            current = current.copy(recording = false, reason = DiagnosticStopReason.EXPIRED)
            persist()
        }
    }

    private fun persist() {
        metadataFile.writeText("${current.recording}\n${current.startedAtMs}\n${current.reason.name}\n$elapsedDeadline\n$sessionBoot\n")
    }

    @Synchronized
    fun snapshot(): DiagnosticSnapshot {
        runCatching { expire() }.onFailure { fail() }
        return current
    }

    @Synchronized
    fun start(): DiagnosticSnapshot {
        runCatching {
            expire()
            if (current.recording) return current
            check(directory.isDirectory || directory.mkdirs())
            logFile.writeBytes(HEADER)
            current = DiagnosticSnapshot(recording = true, bytes = logFile.length(), startedAtMs = clock())
            elapsedDeadline = elapsed() + SESSION_MS
            sessionBoot = bootCount()
            append(DiagnosticEvent.SESSION_START, 0, 0)
            persist()
        }.onFailure { fail() }
        return current
    }

    @Synchronized
    fun stop(): DiagnosticSnapshot {
        runCatching {
            expire()
            if (!current.recording) return current
            append(DiagnosticEvent.SESSION_STOP, DiagnosticStopReason.MANUAL.ordinal, 0)
            current = current.copy(recording = false, reason = DiagnosticStopReason.MANUAL)
            persist()
        }.onFailure { fail() }
        return current
    }

    @Synchronized
    fun record(event: DiagnosticEvent, first: Int = 0, second: Int = 0) {
        runCatching {
            expire()
            if (!current.recording) return
            append(event, first, second)
        }.onFailure { fail() }
    }

    private fun append(event: DiagnosticEvent, first: Int, second: Int) {
        appendEntry("${clock()} ${event.name} $first $second\n".toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    fun recordUsb(records: List<UsbDiagnosticRecord>) {
        runCatching {
            expire()
            if (!current.recording) return
            for (record in records) {
                expire()
                if (!current.recording) break
                appendEntry("${clock()} USB_${record.event.name} ${record.stream} ${record.first} ${record.second}\n".toByteArray(Charsets.UTF_8))
            }
        }.onFailure { fail() }
    }

    private fun appendEntry(entry: ByteArray) {
        if (logFile.length() + entry.size > MAX_BYTES) {
            RandomAccessFile(logFile, "rw").use { file ->
                val keep = (MAX_BYTES - HEADER.size - entry.size - 64 * 1024).coerceAtLeast(0)
                val from = (file.length() - keep).coerceAtLeast(HEADER.size.toLong())
                file.seek(from)
                val tail = ByteArray((file.length() - from).toInt())
                file.readFully(tail)
                val firstLine = tail.indexOf('\n'.code.toByte()).let { if (it >= 0) it + 1 else tail.size }
                file.setLength(0)
                file.seek(0)
                file.write(HEADER)
                file.write(tail, firstLine, tail.size - firstLine)
                file.write(entry)
            }
        } else {
            logFile.appendBytes(entry)
        }
        current = current.copy(bytes = logFile.length())
    }

    @Synchronized
    fun export(): ByteArray? {
        return runCatching {
            expire()
            logFile.takeIf { it.isFile && it.length() > 0 }?.let { file ->
                RandomAccessFile(file, "r").use { input ->
                    ByteArray(input.length().coerceAtMost(MAX_BYTES.toLong()).toInt()).also { input.readFully(it) }
                }
            }
        }.getOrElse { fail(); null }
    }

    companion object {
        const val SESSION_MS = 24L * 60 * 60 * 1000
        const val MAX_BYTES = 2 * 1024 * 1024
        private val HEADER = ("Olbyine diagnostic log v1\n" +
            "Local opt-in state and error codes only. No media, lyrics, credentials, titles or paths.\n" +
            "Columns: epoch_ms event code1 code2\n" +
            "PLAYBACK_STATE: Media3 state (1 idle,2 buffering,3 ready,4 ended), playing (0/1)\n" +
            "PLAYBACK_ERROR: Media3 error code, 0; PLAYBACK_SEEK: 0,0\n" +
            "USB_DRIVER_STATE: OFF=0 NO_DEVICE=1 NEEDS_PERMISSION=2 READY=3 STREAMING=4 UNSUPPORTED=5 ERROR=6\n" +
            "USB_SYSTEM_STATE: OFF=0 NO_DEVICE=1 UNSUPPORTED_ANDROID=2 UNSUPPORTED_DEVICE=3 WAITING_FOR_AUDIO=4 ACTIVE=5 NATIVE_RATE=6 OUTPUT_MISMATCH=7 FAILED=8\n" +
            "SESSION_STOP: MANUAL=1 EXPIRED=2 IO_ERROR=3\n" +
            "USB detail schema=1: epoch_ms USB_EVENT stream_id value1 value2; numeric metadata only, never audio bytes\n" +
            "USB_STREAM: 1 opening,2 native started,3 stopping,4 native_start_failed; value2 monotonic_ms. DEVICE: UAC version or 0 absent,USB speed\n" +
            "USB_INTERFACE: interface,alternate; INTERFACE_RESULT: interface,alternate(-1 failed); FORMAT: (channels<<32)|subslot_bytes,bits\n" +
            "USB_DATA_ENDPOINT/FEEDBACK_ENDPOINT/IMPLICIT_ENDPOINT: address,(bInterval<<32)|maxPacketBytes\n" +
            "USB_FEEDBACK_MODE: (syncType<<32)|dataUsage,(feedbackUsage<<32)|bSynchAddress; syncType1 async; usage1 explicit,2 implicit\n" +
            "USB_TRANSFER_CONFIG: data_packets_per_second,(requested_feedback_bytes<<32)|data_microframes_per_packet\n" +
            "USB_CLOCK_REQUEST: input_Hz,device_Hz; CLOCK_SOURCE: unit,bmControls; CLOCK_SELECTOR: unit,pin(-1 failure)\n" +
            "USB_CLOCK_MULTIPLIER: unit,source; CLOCK_RATIO: unit,(numerator<<32)|denominator; CLOCK_READ: unit,Hz(-1 failed)\n" +
            "USB_CLOCK_CONFIRM: requested_Hz,confirmed0/1; CLOCK_VALIDITY: unit,0/1(-1 read failed,-2 unsupported)\n" +
            "USB_CONTROL_TARGET: request_id,(bmRequestType<<8)|bRequest; CONTROL_INDEX: request_id,(wValue<<16)|wIndex\n" +
            "USB_CONTROL_RESULT: request_id,(requested_length<<32)|uint32(return_value); cast low32 to signed int for failure\n" +
            "USB_CONTROL_VALUE: request_id,little_endian_numeric_value(-1 unavailable); CONTROL_TIME: request_id,duration_ms\n" +
            "USB_RANGE_VALUE: (request_id<<16)|(subrange<<8)|field,value; fields0 min,1 max,2 resolution\n" +
            "USB_VOLUME_UNIT: unit,source(-1 absent); VOLUME_RANGE: min,max dB*256; VOLUME_RESOLUTION: unit,step dB*256\n" +
            "USB_VOLUME_REQUEST: unit,dB*256; VOLUME_READ: (unit<<32)|channel,dB*256(MIN_LONG unavailable); MUTE_READ: same target,0/1(-1 failed,-2 unsupported)\n" +
            "USB_GAIN: requested_percent,software_gain_millionths; OUTPUT_GAIN: player_gain_millionths,effective_gain_millionths; SAMPLE: sequence,monotonic_ms; NATIVE: metric_index,value\n" +
            "NATIVE1 data_submit;2 data_complete;3 packets;4 requested_bytes;5 actual_bytes;6 packet_errors;7 urb_errors;8 submit_errors;9 reap_errors\n" +
            "NATIVE10 feedback_submit;11 feedback_complete;12 feedback_transfer_errors;13 accepted;14 bad_length;15 rejected_value;16 raw_uint32;17 length;18 rate_milliHz;19 valid_age_ms(-1 never)\n" +
            "NATIVE20 accepted_input_frames;21 produced_output_frames;22 copied_real_frames;23 zero_frames_playing;24 zero_frames_paused;25 starved_packets;26 underruns;27 queued_frames;28 capacity_frames\n" +
            "NATIVE29 paused;30 failed;31 feedback_endpoint_active;32 last_errno;33 last_endpoint;34 last_operation;35 last_status;36 dropped_errors;37 running;38 seen_feedback_age_ms;39 reserved\n" +
            "USB_FEEDBACK_RAW: uint32,last_length; TRANSFER_ERROR: operation,status; following ERROR_CONTEXT: endpoint,detail; ERROR_TIME: monotonic_ms,0\n" +
            "USB operations1 data_submit,2 reap,3 data_urb,4 data_packet,5 feedback_submit,6 feedback_transfer,7 feedback_length,8 rejected_feedback\n" +
            "Packet error detail=(requested_length<<32)|actual_length; other error detail=length. DROPPED: layer(1 log queue,2 control_probe_exception),count\n").toByteArray(Charsets.UTF_8)
    }
}
