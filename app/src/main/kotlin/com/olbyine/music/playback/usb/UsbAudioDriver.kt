package com.olbyine.music.playback.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.SystemClock
import com.olbyine.music.diagnostics.DiagnosticLogs
import com.olbyine.music.diagnostics.UsbDiagnosticEvent
import com.olbyine.music.diagnostics.UsbDiagnosticRecord
import com.olbyine.music.diagnostics.UsbDiagnosticSnapshot
import android.os.PowerManager
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import com.olbyine.music.diagnostics.VerboseLog

enum class UsbDriverStatus { OFF, NO_DEVICE, NEEDS_PERMISSION, READY, STREAMING, UNSUPPORTED, ERROR }

/** 插着的 USB 音频设备的识别信息。 */
data class UsbDeviceInfo(
    val product: String,
    val manufacturer: String? = null,
    val vendorId: Int = 0,
    val productId: Int = 0,
    val serial: String? = null,
    val usbVersion: String? = null,
    val speed: String? = null,
    val uac: Int = 0,
    /** DAC 自报的输出端类型，比如“耳机”“线路输出”。模拟耳机本身的型号 USB 读不到。 */
    val outputs: List<String> = emptyList(),
    val chip: String? = null,
)

/** 实时传输统计，设置页每半秒刷新一次。 */
data class UsbLiveStats(
    val bufferedMs: Int,
    val capacityMs: Int,
    val underruns: Int,
    val measuredRate: Double,
    val restarts: Int,
)

data class UsbDriverState(
    val status: UsbDriverStatus = UsbDriverStatus.OFF,
    val deviceName: String? = null,
    val info: UsbDeviceInfo? = null,
    val detail: String? = null,
    /** 音量内部按千分之一记，界面和音量键按 [volumeSteps] 级显示、调节 */
    val level: Int = DEFAULT_VOLUME * 10,
    val volumeSteps: Int = 100,
    val hardwareVolume: Boolean = false,
    val format: String? = null,
    val bitPerfect: Boolean = false,
    val capabilities: String? = null,
    /** 正在直通 DSD 时是“原生 DSD”或“DoP”，平时为 null */
    val dsd: String? = null,
) {
    /** 0 到 [volumeSteps] */
    val volume: Int get() = (level * volumeSteps + 500) / 1000
}

internal const val DEFAULT_VOLUME = 35

/** 都能整除 1000，换级数时音量不会变 */
internal val VOLUME_STEPS = listOf(100, 200, 500, 1000)

object UsbAudioDriver {
    const val PREF_KEY = "usb_direct_driver"
    private const val PREF_VOLUME = "usb_direct_volume"
    private const val PREF_LEVEL = "usb_direct_level"
    private const val PREF_STEPS = "usb_volume_steps"
    private const val PREF_KEY_STEP = "usb_volume_key_step"
    private const val PREF_BIT_DEPTH = "usb_bit_depth"
    private const val PREF_DITHER = "usb_dither"
    private const val PREF_BUFFER = "usb_buffer_ms"
    private const val PREF_VOLUME_MODE = "usb_volume_mode"
    private const val PREF_MAX_VOLUME = "usb_max_volume"
    private const val PREF_DSD = "usb_dsd_mode"
    private const val ACTION_PERMISSION = "com.olbyine.music.USB_AUDIO_PERMISSION"
    private const val TAG = "OlbyineUsbDriver"

    private val _state = MutableStateFlow(UsbDriverState())
    val state: StateFlow<UsbDriverState> = _state.asStateFlow()

    private lateinit var appContext: Context
    private lateinit var usbManager: UsbManager
    private lateinit var preferences: SharedPreferences
    private val mainHandler = Handler(Looper.getMainLooper())
    private var initialized = false

    private var device: UsbDevice? = null
    @Volatile private var connection: UsbDeviceConnection? = null
    private var topology: UacTopology? = null
    private val claimed = mutableListOf<UsbInterface>()
    private var speed = 0
    @Volatile private var stream: ActiveStream? = null
    @Volatile private var volume: VolumeControl? = null
    @Volatile private var dsdCaps: UsbDsdCaps? = null
    @Volatile private var dsdActive = false
    private val clockRates = HashMap<Int, List<IntRange>>()
    private val readyListeners = CopyOnWriteArraySet<() -> Unit>()
    private var retryRunnable: Runnable? = null
    @Volatile private var closing = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var lockHandle: RandomAccessFile? = null
    private var lockToken: FileLock? = null
    @Volatile private var diagnosticsEnabled = false
    private var diagnosticStream = 0
    private var diagnosticSequence = 0L
    private val diagnosticControl = AtomicLong()
    private val diagnosticExecutor = Executors.newSingleThreadExecutor { task -> Thread(task, "usb-diagnostic-control").apply { isDaemon = true } }
    private val diagnosticProbeBusy = AtomicBoolean()
    @Volatile private var diagnosticGeneration = 0L
    private var diagnosticSampleAt = 0L
    private var diagnosticClockAt = 0L
    private var diagnosticProbePending = false
    private var diagnosticDrain: MutableList<UsbDiagnosticRecord>? = null

    @Volatile var softwareGain: Float = 1f
        private set
    @Volatile private var volumeDiscoveryBusy = false

    val enabled: Boolean get() = initialized && runCatching { preferences.getBoolean(PREF_KEY, false) }.getOrDefault(false)
    val isClosing: Boolean get() = closing

    fun prepareDetach() {
        closing = true
    }

    val isReady: Boolean
        @Synchronized get() = connection != null && topology != null &&
            (_state.value.status == UsbDriverStatus.READY || _state.value.status == UsbDriverStatus.STREAMING)

    internal class ActiveStream(
        @Volatile var handle: Long,
        @Volatile var alt: UacAlt,
        @Volatile var deviceRate: Int,
        val inputRate: Int,
        val channels: Int,
        val sourceBits: Int,
        @Volatile var bufferMs: Int,
        @Volatile var dither: Boolean,
        @Volatile var bitPref: Int,
        /** 直通 DSD 时的源频率（2.8224 MHz 起），PCM 为 0 */
        val dsdRate: Int = 0,
        @Volatile var dsd: UsbDsdChoice? = null,
    ) {
        @Volatile var closed = false
        @Volatile var reusable = true
        @Volatile var outputGain = 1f
        /** 当前持有这条流的输出编号；0 = 没人用，等着延迟关闭或被下一首复用。 */
        @Volatile var lease = 0L
        /** 原地重启 / 改设置重建后，之前已播放的时长（微秒），保证播放位置连续。 */
        @Volatile var baseUs = 0L
        @Volatile var paused = true
        @Volatile var restarts = 0
        var lastRestartAt = 0L
    }

    /** 输出端拿到的“租约”：流被下一首复用或重启后，旧输出的操作不会再影响它。 */
    internal class StreamLease(val stream: ActiveStream, val id: Long) {
        val current: Boolean get() = stream.lease == id && !stream.closed
    }

    private var leaseCounter = 0L
    private var pendingClose: Runnable? = null
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "usb-worker").apply { isDaemon = true } }

    private fun diagnostic(event: UsbDiagnosticEvent, first: Long, second: Long) {
        if (diagnosticsEnabled) emitDiagnostics(listOf(UsbDiagnosticRecord(event, diagnosticStream, first, second)))
    }

    private fun emitDiagnostics(records: List<UsbDiagnosticRecord>) {
        val drain = diagnosticDrain
        if (drain == null) DiagnosticLogs.recordUsb(records) else drain.addAll(records)
    }

    @Synchronized
    fun captureDiagnostics(force: Boolean = true): List<UsbDiagnosticRecord> {
        val records = ArrayList<UsbDiagnosticRecord>()
        diagnosticDrain = records
        try { collectDiagnosticsLocked(force) } finally { diagnosticDrain = null }
        return records
    }

    private fun diagnosticControlTransfer(
        opened: UsbDeviceConnection, requestType: Int, request: Int, value: Int, index: Int,
        buffer: ByteArray, length: Int, timeout: Int,
        diagnosticTarget: Int = diagnosticStream,
    ): Int {
        if (!diagnosticsEnabled) return opened.controlTransfer(requestType, request, value, index, buffer, length, timeout)
        val id = diagnosticControl.incrementAndGet()
        val generation = diagnosticGeneration
        val started = SystemClock.elapsedRealtime()
        val result = opened.controlTransfer(requestType, request, value, index, buffer, length, timeout)
        if (!diagnosticsEnabled || diagnosticGeneration != generation) return result
        val read = if (requestType and 0x80 == 0) length else result.coerceIn(0, minOf(length, buffer.size))
        var number = 0L
        if (read in 1..4) repeat(read) { number = number or ((buffer[it].toLong() and 255) shl (it * 8)) }
        DiagnosticLogs.recordUsb(listOf(
            UsbDiagnosticRecord(UsbDiagnosticEvent.CONTROL_TARGET, diagnosticTarget, id, ((requestType.toLong() shl 8) or request.toLong())),
            UsbDiagnosticRecord(UsbDiagnosticEvent.CONTROL_INDEX, diagnosticTarget, id, ((value.toLong() shl 16) or index.toLong())),
            UsbDiagnosticRecord(UsbDiagnosticEvent.CONTROL_RESULT, diagnosticTarget, id, ((length.toLong() shl 32) or (result.toLong() and 0xffffffffL))),
            UsbDiagnosticRecord(UsbDiagnosticEvent.CONTROL_VALUE, diagnosticTarget, id, if (read in 1..4) number else -1L),
            UsbDiagnosticRecord(UsbDiagnosticEvent.CONTROL_TIME, diagnosticTarget, id, SystemClock.elapsedRealtime() - started),
        ))
        if (requestType == 0xA1 && request == 2 && result >= 2) {
            val count = (buffer[0].toInt() and 255) or ((buffer[1].toInt() and 255) shl 8)

            val uac2Clock = value shr 8 == 1
            val width = if (uac2Clock) 4 else 2
            val stride = width * 3
            for (part in 0 until minOf(count, (result - 2) / stride, 32)) {
                for (field in 0..2) {
                    val at = 2 + part * stride + field * width
                    var numeric = 0L
                    repeat(width) { numeric = numeric or ((buffer[at + it].toLong() and 255) shl (it * 8)) }
                    if (width == 2) numeric = numeric.toShort().toLong()
                    DiagnosticLogs.recordUsb(listOf(UsbDiagnosticRecord(UsbDiagnosticEvent.RANGE_VALUE, diagnosticTarget, (id shl 16) or (part.toLong() shl 8) or field.toLong(), numeric)))
                }
            }
        }
        return result
    }

    @Synchronized
    fun setDiagnosticsEnabled(enabled: Boolean) {
        if (diagnosticsEnabled == enabled) return
        diagnosticGeneration++
        if (!enabled) collectDiagnosticsLocked(force = true)
        diagnosticsEnabled = enabled
        stream?.let { active -> synchronized(active) {
            if (!active.closed) UsbAudioNative.nativeSetDiagnosticsEnabled(active.handle, enabled)
        } }
        if (enabled) {
            diagnosticSequence = 0
            diagnosticSampleAt = 0
            diagnosticClockAt = 0
            diagnosticProbePending = true
            diagnostic(UsbDiagnosticEvent.DEVICE, (topology?.version ?: 0).toLong(), speed.toLong())
            stream?.let { recordDiagnosticFormat(it.alt, it.deviceRate, it.inputRate) }
            volume?.let {
                diagnostic(UsbDiagnosticEvent.VOLUME_RANGE, it.minDb256.toLong(), it.maxDb256.toLong())
                diagnostic(UsbDiagnosticEvent.VOLUME_RESOLUTION, it.unit.toLong(), it.resDb256.toLong())
            }
        }
    }


    private fun collectDiagnosticsLocked(force: Boolean) {
        if (!diagnosticsEnabled) return
        val active = stream
        if (active != null) synchronized(active) {
            if (!active.closed) {
                val errors = UsbAudioNative.nativeDiagnosticErrors(active.handle)
                val entries = ArrayList<UsbDiagnosticRecord>()
                for (at in 0 until errors.size - 4 step 5) {
                    entries += UsbDiagnosticRecord(UsbDiagnosticEvent.TRANSFER_ERROR, diagnosticStream, errors[at + 1], errors[at + 3])
                    entries += UsbDiagnosticRecord(UsbDiagnosticEvent.ERROR_CONTEXT, diagnosticStream, errors[at + 2], errors[at + 4])
                    entries += UsbDiagnosticRecord(UsbDiagnosticEvent.ERROR_TIME, diagnosticStream, errors[at], 0)
                }
                entries.chunked(120).forEach(::emitDiagnostics)
                val now = SystemClock.elapsedRealtime()
                if (force || now - diagnosticSampleAt >= 1_000) {
                    diagnosticSampleAt = now
                    val snapshot = UsbDiagnosticSnapshot(UsbAudioNative.nativeDiagnosticSnapshot(active.handle))
                    emitDiagnostics(snapshot.records(diagnosticStream, ++diagnosticSequence, now))
                    diagnostic(UsbDiagnosticEvent.GAIN, (_state.value.level).toLong(), (softwareGain * 1_000_000).toLong())
                    diagnostic(UsbDiagnosticEvent.OUTPUT_GAIN, (active.outputGain * 1_000_000).toLong(), (active.outputGain * softwareGain * 1_000_000).toLong())
                }
            }
        }
        val probeAt = SystemClock.elapsedRealtime()
        if (!force && !diagnosticProbeBusy.get() && (diagnosticProbePending || (active != null && probeAt - diagnosticClockAt >= 5_000))) {
            val includeVolume = diagnosticProbePending
            diagnosticProbePending = false
            diagnosticClockAt = probeAt
            val opened = connection
            val parsed = topology
            if (opened != null && parsed != null) scheduleDiagnosticProbe(opened, parsed, active?.alt ?: parsed.alts.firstOrNull(), includeVolume)
        }
    }

    private fun recordDiagnosticFormat(alt: UacAlt, deviceRate: Int, inputRate: Int) {
        diagnostic(UsbDiagnosticEvent.INTERFACE, alt.interfaceNumber.toLong(), alt.alternateSetting.toLong())
        diagnostic(UsbDiagnosticEvent.FORMAT, ((alt.channels.toLong() shl 32) or alt.subslot.toLong()), alt.bits.toLong())
        diagnostic(UsbDiagnosticEvent.DATA_ENDPOINT, alt.dataEndpoint.toLong(), ((alt.interval.toLong() shl 32) or alt.maxPacket.toLong()))
        diagnostic(UsbDiagnosticEvent.FEEDBACK_ENDPOINT, alt.feedbackEndpoint.toLong(), ((alt.feedbackInterval.toLong() shl 32) or alt.feedbackMaxPacket.toLong()))
        diagnostic(UsbDiagnosticEvent.FEEDBACK_MODE, ((alt.syncType.toLong() shl 32) or alt.dataUsage.toLong()), ((alt.feedbackUsage.toLong() shl 32) or alt.synchronizationAddress.toLong()))
        diagnostic(UsbDiagnosticEvent.IMPLICIT_ENDPOINT, alt.implicitFeedbackEndpoint.toLong(), ((alt.implicitFeedbackInterval.toLong() shl 32) or alt.implicitFeedbackMaxPacket.toLong()))
        diagnostic(UsbDiagnosticEvent.CLOCK_REQUEST, inputRate.toLong(), deviceRate.toLong())
        val highSpeed = speed >= 3
        val interval = 1 shl (alt.interval.coerceIn(1, 16) - 1)
        val packets = if (highSpeed) 8000 / interval else 1000
        val feedbackSize = alt.feedbackMaxPacket.takeIf { it in 3..4 } ?: if (highSpeed) 4 else 3
        diagnostic(UsbDiagnosticEvent.TRANSFER_CONFIG, packets.toLong(), (feedbackSize.toLong() shl 32) or (if (highSpeed) interval.toLong() else 1))
    }

    private fun scheduleDiagnosticProbe(opened: UsbDeviceConnection, parsed: UacTopology, alt: UacAlt?, includeVolume: Boolean) {
        if (alt == null || !diagnosticProbeBusy.compareAndSet(false, true)) return
        val generation = diagnosticGeneration
        val streamId = diagnosticStream
        diagnosticExecutor.execute {
            try {
                val current = { diagnosticsEnabled && !closing && connection === opened && diagnosticGeneration == generation }
                UsbDiagnosticControlProbe.run(parsed, alt, includeVolume, current,
                    { type, request, value, index, bytes, length, timeout ->
                        if (current()) diagnosticControlTransfer(opened, type, request, value, index, bytes, length, timeout, streamId) else -1
                    },
                    { event, first, second ->
                        if (current()) DiagnosticLogs.recordUsb(listOf(UsbDiagnosticRecord(event, streamId, first, second)))
                    },
                )
            } catch (_: Exception) {
                if (diagnosticsEnabled && diagnosticGeneration == generation) {
                    DiagnosticLogs.recordUsb(listOf(UsbDiagnosticRecord(UsbDiagnosticEvent.DROPPED, streamId, 2, 1)))
                }
            } finally { diagnosticProbeBusy.set(false) }
        }
    }

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            PREF_KEY -> mainHandler.post { if (enabled) attach() else release(publishOff = true) }
            PREF_BUFFER, PREF_DITHER, PREF_BIT_DEPTH -> reconfigureLive()
            PREF_DSD -> {
                dsdCaps?.refused = false
                reconfigureLive()
            }
            PREF_STEPS -> mainHandler.post { synchronized(this) { _state.value = _state.value.copy(volumeSteps = volumeSteps) } }
            PREF_VOLUME_MODE, PREF_MAX_VOLUME -> mainHandler.post {
                synchronized(this) {
                    applyVolume(_state.value.level)
                    _state.value = _state.value.copy(hardwareVolume = volume != null && effectiveVolumeMode == "HARDWARE")
                }
            }
        }
    }

    private val volumeMode: String get() = if (initialized) preferences.getString(PREF_VOLUME_MODE, null) ?: "HARDWARE" else "HARDWARE"
    private val volumeSteps: Int get() = if (initialized) runCatching { preferences.getInt(PREF_STEPS, 100) }.getOrDefault(100).let { if (it in VOLUME_STEPS) it else 100 } else 100
    private val keyStep: Int get() = if (initialized) runCatching { preferences.getInt(PREF_KEY_STEP, 4) }.getOrDefault(4).coerceIn(1, 20) else 4
    private val maxVolume: Int get() = if (initialized) runCatching { preferences.getInt(PREF_MAX_VOLUME, 100) }.getOrDefault(100).coerceIn(10, 100) else 100

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val changed = deviceFrom(intent)
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> if (enabled && connection == null) attach()
                UsbManager.ACTION_USB_DEVICE_DETACHED -> if (changed != null && changed.deviceName == device?.deviceName) {
                    release(publishOff = false)
                    publish(if (enabled) UsbDriverStatus.NO_DEVICE else UsbDriverStatus.OFF)
                }
                ACTION_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    if (granted && changed != null && enabled) open(changed)
                    else if (!granted) publish(UsbDriverStatus.NEEDS_PERMISSION, changed?.productName, "没有授予 USB 访问权限")
                }
            }
        }
    }

    fun init(context: Context) {
        if (initialized) return
        appContext = context.applicationContext
        usbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
        preferences = appContext.getSharedPreferences("native_settings", Context.MODE_PRIVATE)
        initialized = true
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener)
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_PERMISSION)
        }
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        val saved = runCatching { preferences.getInt(PREF_LEVEL, -1) }.getOrDefault(-1).takeIf { it >= 0 }
            ?: (runCatching { preferences.getInt(PREF_VOLUME, DEFAULT_VOLUME) }.getOrDefault(DEFAULT_VOLUME) * 10)
        _state.value = _state.value.copy(level = saved.coerceIn(0, 1000), volumeSteps = volumeSteps)
        if (enabled) Thread({ runCatching { attach() } }, "usb-init").start()
    }

    fun addReadyListener(listener: () -> Unit) { readyListeners += listener }
    fun removeReadyListener(listener: () -> Unit) { readyListeners -= listener }

    fun ensureAttached() {
        if (!initialized || !enabled) return
        Thread({
            val connected = synchronized(this) { connection != null }
            if (connected) return@Thread
            runCatching { attach() }
            scheduleRetry(0)
        }, "usb-ensure").start()
    }

    private fun scheduleRetry(attempt: Int) {
        if (attempt > 4) return
        retryRunnable?.let(mainHandler::removeCallbacks)
        val runnable = Runnable {
            if (!enabled || isReady || _state.value.status == UsbDriverStatus.NEEDS_PERMISSION) return@Runnable
            Thread({ runCatching { attach() } }, "usb-retry").start()
            scheduleRetry(attempt + 1)
        }
        retryRunnable = runnable
        mainHandler.postDelayed(runnable, 800L)
    }

    @Synchronized
    private fun acquireOwnerLock(): Boolean {
        if (lockToken != null) return true
        return runCatching {
            val handle = RandomAccessFile(File(appContext.filesDir, "usb_owner.lock"), "rw")
            val token = handle.channel.tryLock()
            if (token == null) {
                runCatching { handle.close() }
                false
            } else {
                lockHandle = handle
                lockToken = token
                true
            }
        }.getOrDefault(false)
    }

    @Synchronized
    private fun releaseOwnerLock() {
        runCatching { lockToken?.release() }
        runCatching { lockHandle?.close() }
        lockToken = null
        lockHandle = null
    }

    private fun acquireWakeLock() {
        if (wakeLock != null) return
        val power = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = runCatching {
            power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "olbyine:usb-exclusive").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    private fun notifyReadyChanged() = mainHandler.post { readyListeners.forEach { it() } }

    @Synchronized
    fun attach() {
        if (!initialized || !enabled || connection != null) return
        closing = false
        VerboseLog.i(TAG, "attach: enabled=$enabled connected=${connection != null} status=${_state.value.status}")
        if (!UsbAudioNative.available) {
            publish(UsbDriverStatus.ERROR, detail = "USB 驱动组件加载失败")
            return
        }
        val candidate = usbManager.deviceList.values.firstOrNull(::isAudioOutput)
        if (candidate == null) {
            publish(UsbDriverStatus.NO_DEVICE)
            return
        }
        if (!usbManager.hasPermission(candidate)) {
            publish(UsbDriverStatus.NEEDS_PERMISSION, candidate.productName, "请在弹出的系统对话框里允许访问")
            val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val intent = PendingIntent.getBroadcast(
                appContext, 0, Intent(ACTION_PERMISSION).setPackage(appContext.packageName), flags,
            )
            usbManager.requestPermission(candidate, intent)
            return
        }
        open(candidate)
    }

    @Synchronized
    private fun open(target: UsbDevice) {
        if (connection != null) return
        val name = target.productName ?: "USB DAC"
        if (!acquireOwnerLock()) {
            VerboseLog.w(TAG, "owner lock held by another process")
            publish(UsbDriverStatus.ERROR, name, "USB 设备正被另一个 Olbyine 进程使用")
            return
        }
        val opened = runCatching { usbManager.openDevice(target) }.getOrNull()
        if (opened == null) {
            releaseOwnerLock()
            publish(UsbDriverStatus.ERROR, name, "无法打开 USB 设备")
            return
        }
        val parsed = opened.rawDescriptors?.let { runCatching { UacDescriptors.parse(it) }.getOrNull() }
        if (parsed == null || parsed.alts.isEmpty()) {
            opened.close()
            releaseOwnerLock()
            publish(UsbDriverStatus.UNSUPPORTED, name, "没有找到标准的 USB 音频（UAC）播放接口")
            return
        }
        val numbers = (listOf(parsed.controlInterface) + (parsed.alts + parsed.dsdAlts).map { it.interfaceNumber }).distinct()
        val interfaces = (0 until target.interfaceCount).map(target::getInterface)
        for (number in numbers) {
            val intf = interfaces.firstOrNull { it.id == number && it.alternateSetting == 0 }
                ?: interfaces.firstOrNull { it.id == number } ?: continue
            if (opened.claimInterface(intf, true)) {
                claimed += intf
            } else {
                VerboseLog.w(TAG, "claim $number failed")
                claimed.forEach { opened.releaseInterface(it) }
                claimed.forEach { UsbAudioNative.nativeReattach(opened.fileDescriptor, it.id) }
                claimed.clear()
                opened.close()
                releaseOwnerLock()
                publish(UsbDriverStatus.ERROR, name, "无法独占 USB 接口（可能被其他应用占用）")
                return
            }
        }
        device = target
        connection = opened
        topology = parsed
        speed = UsbAudioNative.nativeSpeed(opened.fileDescriptor)
        val info = readDeviceInfo(target, opened, parsed)
        diagnostic(UsbDiagnosticEvent.DEVICE, parsed.version.toLong(), speed.toLong())
        diagnosticProbePending = diagnosticsEnabled
        clockRates.clear()
        interfaces.filter { intf -> intf.alternateSetting == 0 && (parsed.alts + parsed.dsdAlts).any { it.interfaceNumber == intf.id } }
            .forEach { opened.setInterface(it) }
        setupVolume(parsed)
        dsdCaps = UsbDsdCaps.of(
            parsed, target.vendorId, target.productId,
            supports = { alt, rate -> supports(opened, parsed, alt, rate) },
            fits = ::fits,
        )
        _state.value = UsbDriverState(
            status = UsbDriverStatus.READY,
            deviceName = info.product,
            info = info,
            level = _state.value.level,
            volumeSteps = volumeSteps,
            hardwareVolume = volume != null && volumeMode == "HARDWARE",
            capabilities = describeCapabilities(parsed),
            detail = if (volume == null) "设备没有硬件音量，使用软件音量（音量低于 100% 时不再比特精确）" else null,
        )
        acquireWakeLock()
        notifyReadyChanged()
    }

    @Synchronized
    fun release(publishOff: Boolean) = release(publishOff, reset = true)

    @Synchronized
    fun release(publishOff: Boolean, reset: Boolean) {
        pendingClose?.let(mainHandler::removeCallbacks)
        pendingClose = null
        diagnosticGeneration++
        closing = true
        VerboseLog.i(TAG, "release(publishOff=$publishOff) status=${_state.value.status}")
        stopStreamLocked()
        val opened = connection
        if (opened != null) {
            val fd = opened.fileDescriptor
            claimed.forEach { runCatching { opened.setInterface(it) } }
            claimed.forEach { runCatching { opened.releaseInterface(it) } }
            claimed.forEach { UsbAudioNative.nativeReattach(fd, it.id) }
            // 只有用户关掉驱动或拔出时才重置设备把它还给系统；出错重连时不重置，免得设备重新枚举断开好几秒
            if (reset) {
                val result = runCatching { UsbAudioNative.nativeReset(fd) }.getOrDefault(-1)
                VerboseLog.i(TAG, "usb reset result=$result")
            }
            opened.close()
        }
        claimed.clear()
        connection = null
        device = null
        topology = null
        volume = null
        dsdCaps = null
        dsdActive = false
        softwareGain = 1f
        releaseWakeLock()
        releaseOwnerLock()
        closing = false
        if (publishOff) publish(if (enabled) UsbDriverStatus.NO_DEVICE else UsbDriverStatus.OFF)
        notifyReadyChanged()
    }

    private fun isAudioOutput(candidate: UsbDevice): Boolean = (0 until candidate.interfaceCount).any { i ->
        val intf = candidate.getInterface(i)
        intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO && intf.interfaceSubclass == 2 &&
            (0 until intf.endpointCount).any { e ->
                val endpoint = intf.getEndpoint(e)
                endpoint.direction == UsbConstants.USB_DIR_OUT && endpoint.type == UsbConstants.USB_ENDPOINT_XFER_ISOC
            }
    }

    @Suppress("DEPRECATION")
    private fun deviceFrom(intent: Intent): UsbDevice? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        else intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)

    internal fun openStream(rate: Int, channels: Int, sourceBits: Int): StreamLease? {
        if (closing) return null
        return synchronized(this) {
            val active = reuseStreamLocked(rate, channels, sourceBits) ?: openStreamLocked(rate, channels, sourceBits) ?: return@synchronized null
            active.lease = ++leaseCounter
            StreamLease(active, active.lease)
        }
    }

    private val dsdMode: UsbDsdMode
        get() = runCatching { UsbDsdMode.valueOf(preferences.getString(PREF_DSD, null) ?: "AUTO") }.getOrDefault(UsbDsdMode.AUTO)

    /** DSD 现在为什么不能直通；能直通时返回 null。播放线程每送一块数据都会问，所以只读现成的状态，不加锁。 */
    internal fun dsdObstacle(dsdRate: Int): String? {
        if (!enabled) return "没有开启 USB 独占"
        val caps = dsdCaps
        return when {
            closing || caps == null -> "没有连接 USB DAC"
            dsdMode == UsbDsdMode.PCM -> "「DSD 输出」设成了转 PCM"
            // DSD 没法用软件调音量，直通会突然变成满音量
            volume == null && softwareGain < .99999f -> "DAC 没有硬件音量，直通会变成满音量"
            caps.refused -> "DAC 没有接受 DSD 格式"
            caps.choose(dsdRate, dsdMode) == null -> "DAC 不支持 DSD${dsdRate / 44_100}"
            else -> null
        }
    }

    internal fun refuseDsd() {
        dsdCaps?.refused = true
    }

    /** DSD 不能乘音量，只有“出声”和“静音”两种 */
    internal val dsdMuted: Boolean get() = volumeMode != "FIXED" && _state.value.level == 0

    internal fun openDsdStream(dsdRate: Int, channels: Int): StreamLease? {
        if (closing) return null
        return synchronized(this) {
            val choice = dsdCaps?.choose(dsdRate, dsdMode) ?: return@synchronized null
            val active = reuseStreamLocked(dsdRate / 16, channels, 1, choice) ?: openStreamLocked(dsdRate / 16, channels, 1, choice)
                ?: return@synchronized null
            active.lease = ++leaseCounter
            StreamLease(active, active.lease)
        }
    }

    /** 仅标记当前流。重开接口和等待传输线程退出都留给输出线程，主线程不能阻塞。 */
    internal fun doNotReuseStalledStream() {
        stream?.reusable = false
    }

    private fun currentBufferMs() = runCatching { preferences.getInt(PREF_BUFFER, 240) }.getOrDefault(240).coerceIn(80, 1_000)
    private fun currentDither() = runCatching { preferences.getBoolean(PREF_DITHER, true) }.getOrDefault(true)
    private fun currentBitPref() = runCatching { preferences.getInt(PREF_BIT_DEPTH, 0) }.getOrDefault(0)

    /**
     * 下一首和上一首格式一样时直接沿用正在跑的 USB 流：不切接口、不重设采样率，
     * 这是切歌时丢音、DAC 静音一下的主要原因。
     */
    private fun reuseStreamLocked(rate: Int, channels: Int, sourceBits: Int, dsd: UsbDsdChoice? = null): ActiveStream? {
        val active = stream ?: return null
        if (!active.reusable || active.dsd != dsd) return null
        if (active.closed || active.inputRate != rate || active.channels != channels || active.sourceBits != sourceBits) return null
        if (active.bufferMs != currentBufferMs() || active.dither != currentDither() || active.bitPref != currentBitPref()) return null
        if (synchronized(active) { UsbAudioNative.nativeFailed(active.handle) }) return null
        pendingClose?.let(mainHandler::removeCallbacks)
        pendingClose = null
        synchronized(active) {
            // 先撤销旧输出的写权限，再开始新时间线，避免迟来的 pause / flush 影响下一首。
            active.lease = 0L
            UsbAudioNative.nativeFlush(active.handle)
            UsbAudioNative.nativeSetPaused(active.handle, true)
            active.paused = true
            active.baseUs = 0
        }
        VerboseLog.i(TAG, "reuse stream ${active.deviceRate}Hz")
        return active
    }

    /** 输出释放后流先留 3 秒：接着播下一首就直接复用，真的停了再关。 */
    internal fun closeStream(lease: StreamLease) {
        val active = lease.stream
        synchronized(this) {
            if (stream !== active || active.lease != lease.id) return
            active.lease = 0
            synchronized(active) {
                if (!active.closed) UsbAudioNative.nativeSetPaused(active.handle, true)
                active.paused = true
            }
            pendingClose?.let(mainHandler::removeCallbacks)
            val runnable = Runnable {
                worker.execute { synchronized(this) { if (stream === active && active.lease == 0L) stopStreamLocked() } }
            }
            pendingClose = runnable
            mainHandler.postDelayed(runnable, 3_000L)
        }
    }

    private fun openStreamLocked(rate: Int, channels: Int, sourceBits: Int, dsd: UsbDsdChoice? = null): ActiveStream? {
        val opened = connection ?: return null
        val parsed = topology ?: return null
        pendingClose?.let(mainHandler::removeCallbacks)
        pendingClose = null
        stopStreamLocked()
        diagnosticGeneration++
        diagnosticStream = if (diagnosticStream == Int.MAX_VALUE) 1 else diagnosticStream + 1
        diagnosticSequence = 0
        diagnosticSampleAt = 0
        diagnostic(UsbDiagnosticEvent.STREAM, 1, SystemClock.elapsedRealtime())
        val choice = dsd?.let { it.alt to it.deviceRate } ?: chooseFormat(opened, parsed, rate, channels, sourceBits) ?: run {
            publish(UsbDriverStatus.READY, detail = "DAC 不支持 ${rate / 1000.0} kHz 的任何格式")
            return null
        }
        val (alt, deviceRate) = choice
        recordDiagnosticFormat(alt, deviceRate, rate)
        val intf = device?.let { d -> (0 until d.interfaceCount).map(d::getInterface) }
            ?.firstOrNull { it.id == alt.interfaceNumber && it.alternateSetting == alt.alternateSetting } ?: return null
        val interfaceSelected = opened.setInterface(intf)
        diagnostic(UsbDiagnosticEvent.INTERFACE_RESULT, alt.interfaceNumber.toLong(), if (interfaceSelected) alt.alternateSetting.toLong() else -1)
        // DSD 打不开时设备本身没坏，留在可用状态，马上改用 PCM 播
        val failed = if (dsd != null) UsbDriverStatus.READY else UsbDriverStatus.ERROR
        if (!interfaceSelected) {
            publish(failed, detail = "切换 USB 接口失败")
            return null
        }
        val rateConfirmed = setSampleRate(opened, parsed, alt, deviceRate)
        diagnostic(UsbDiagnosticEvent.CLOCK_CONFIRM, deviceRate.toLong(), if (rateConfirmed) 1 else 0)
        if (!rateConfirmed) {
            VerboseLog.w(TAG, "sample rate $deviceRate not confirmed")
        }
        val highSpeed = speed >= 3
        val interval = 1 shl (alt.interval.coerceIn(1, 16) - 1)
        val packetsPerSecond = if (highSpeed) 8000 / interval else 1000
        val feedback = if (alt.syncType == 1 && alt.feedbackEndpoint != 0) alt.feedbackEndpoint else 0
        val feedbackSize = alt.feedbackMaxPacket.takeIf { it in 3..4 } ?: if (highSpeed) 4 else 3
        val bufferMs = currentBufferMs()
        val dither = currentDither()
        setDsdActive(dsd != null)
        val handle = startNative(opened, alt, deviceRate, if (dsd != null) deviceRate else rate, bufferMs, dither, dsd)
        if (handle == 0L) {
            diagnostic(UsbDiagnosticEvent.STREAM, 4, SystemClock.elapsedRealtime())
            publish(failed, detail = "USB 音频流启动失败")
            return null
        }
        val active = ActiveStream(
            handle, alt, deviceRate, rate, channels, sourceBits, bufferMs, dither, currentBitPref(),
            dsdRate = if (dsd != null) rate * 16 else 0, dsd = dsd,
        )
        stream = active
        diagnosticProbePending = diagnosticsEnabled
        diagnostic(UsbDiagnosticEvent.STREAM, 2, SystemClock.elapsedRealtime())
        publishFormat(active)
        return active
    }

    /** 软件音量管不了 DSD：直通期间 DAC 有硬件音量就先借它用，放回 PCM 时还原 */
    private fun setDsdActive(value: Boolean) {
        if (dsdActive == value) return
        dsdActive = value
        if (volumeMode == "SOFTWARE" && volume != null) applyVolume(_state.value.level)
        _state.value = _state.value.copy(hardwareVolume = volume != null && effectiveVolumeMode == "HARDWARE")
    }

    private fun publishFormat(active: ActiveStream) {
        val alt = active.alt
        val deviceRate = active.deviceRate
        val rate = active.inputRate
        active.dsd?.let { dsd ->
            _state.value = _state.value.copy(
                status = UsbDriverStatus.STREAMING,
                format = buildString {
                    append("DSD${active.dsdRate / 44_100} · ${dsd.label}")
                    if (!dsd.native) append(" ${formatRate(deviceRate)} / 24 bit")
                    append(" · UAC${alt.uacVersion}")
                    append(when (alt.syncType) { 1 -> " 异步"; 2 -> " 自适应"; 3 -> " 同步"; else -> "" })
                },
                bitPerfect = true,
                detail = null,
                dsd = dsd.label,
            )
            return
        }
        val exact = deviceRate == rate && alt.bits >= active.sourceBits.coerceAtMost(24)
        val softwareVolume = softwareGain < 0.99999f
        _state.value = _state.value.copy(
            status = UsbDriverStatus.STREAMING,
            format = buildString {
                append(formatRate(deviceRate))
                append(" · ${alt.bits} bit")
                append(" · UAC${alt.uacVersion}")
                append(when (alt.syncType) { 1 -> " 异步"; 2 -> " 自适应"; 3 -> " 同步"; else -> "" })
                if (deviceRate != rate) append("（由 ${formatRate(rate)} 重采样）")
            },
            bitPerfect = exact && !softwareVolume,
            detail = null,
            dsd = null,
        )
    }

    /**
     * 播放中改了缓冲、位深或抖动：立刻用新参数重建这条 USB 流，不用等下一首。
     * 位深变了会重新选接口；播放位置接着走，只会有不到一个缓冲长度的短暂停顿。
     */
    private fun reconfigureLive() {
        worker.execute {
            synchronized(this) {
                val active = stream ?: return@synchronized
                if (active.closed) return@synchronized
                val bufferMs = currentBufferMs()
                val dither = currentDither()
                val bitPref = currentBitPref()
                // 改成转 PCM 时选不出 DSD 接口，由播放器那边换格式，这里不动
                val dsd = if (active.dsdRate > 0) dsdCaps?.choose(active.dsdRate, dsdMode) ?: return@synchronized else null
                val sameSettings = bufferMs == active.bufferMs && (dsd != null || (dither == active.dither && bitPref == active.bitPref))
                if (sameSettings && dsd == active.dsd) return@synchronized
                val opened = connection ?: return@synchronized
                val parsed = topology ?: return@synchronized
                val d = device ?: return@synchronized
                val choice = dsd?.let { it.alt to it.deviceRate }
                    ?: chooseFormat(opened, parsed, active.inputRate, active.channels, active.sourceBits) ?: return@synchronized
                val (alt, deviceRate) = choice
                synchronized(active) {
                    if (active.handle != 0L) {
                        active.baseUs += UsbAudioNative.nativeFramesPlayed(active.handle) * 1_000_000L / active.deviceRate
                        UsbAudioNative.nativeStop(active.handle)
                    }
                    active.handle = 0
                }
                val interfaces = (0 until d.interfaceCount).map(d::getInterface)
                if (alt.interfaceNumber != active.alt.interfaceNumber || alt.alternateSetting != active.alt.alternateSetting) {
                    interfaces.firstOrNull { it.id == active.alt.interfaceNumber && it.alternateSetting == 0 }?.let { opened.setInterface(it) }
                }
                val intf = interfaces.firstOrNull { it.id == alt.interfaceNumber && it.alternateSetting == alt.alternateSetting }
                val handle = if (intf != null && opened.setInterface(intf)) {
                    setSampleRate(opened, parsed, alt, deviceRate)
                    startNative(opened, alt, deviceRate, if (dsd != null) deviceRate else active.inputRate, bufferMs, dither, dsd)
                } else 0L
                if (handle == 0L) {
                    VerboseLog.w(TAG, "live reconfigure failed")
                    stopStreamLocked()
                    publish(UsbDriverStatus.READY, detail = "新设置在下一首歌开始时生效")
                    return@synchronized
                }
                synchronized(active) {
                    active.alt = alt
                    active.deviceRate = deviceRate
                    active.bufferMs = bufferMs
                    active.dither = dither
                    active.bitPref = bitPref
                    active.dsd = dsd
                    active.handle = handle
                    UsbAudioNative.nativeSetPaused(handle, active.paused)
                }
                VerboseLog.i(TAG, "live reconfigure: ${alt.bits}bit ${deviceRate}Hz buffer=${bufferMs}ms dither=$dither")
                publishFormat(active)
            }
        }
    }

    private fun startNative(
        opened: UsbDeviceConnection, alt: UacAlt, deviceRate: Int, rate: Int, bufferMs: Int, dither: Boolean, dsd: UsbDsdChoice?,
    ): Long {
        val highSpeed = speed >= 3
        val interval = 1 shl (alt.interval.coerceIn(1, 16) - 1)
        val packetsPerSecond = if (highSpeed) 8000 / interval else 1000
        val feedback = if (alt.syncType == 1 && alt.feedbackEndpoint != 0) alt.feedbackEndpoint else 0
        val feedbackSize = alt.feedbackMaxPacket.takeIf { it in 3..4 } ?: if (highSpeed) 4 else 3
        return UsbAudioNative.nativeStart(
            opened.fileDescriptor, alt.dataEndpoint, alt.maxPacket, packetsPerSecond, alt.subslot, alt.bits,
            alt.channels, deviceRate, rate, feedback, feedbackSize, if (highSpeed) 1 else 0,
            if (highSpeed) interval else 1, bufferMs, if (dither) 1 else 0, dsd?.nativeMode ?: UsbAudioNative.DSD_OFF, diagnosticsEnabled,
        )
    }

    /**
     * 传输出错时先原地重启这条流（重新提交传输、重设采样率），播放位置接着走；
     * 10 秒内连续失败 4 次才断开重连。以前一出错就整个重置 USB 设备，会断好几秒。
     */
    private fun restartLocked(active: ActiveStream): Boolean {
        val opened = connection ?: return false
        val parsed = topology ?: return false
        val now = SystemClock.elapsedRealtime()
        if (now - active.lastRestartAt > 10_000) active.restarts = 0
        if (active.restarts >= 4) return false
        active.restarts++
        active.lastRestartAt = now
        synchronized(active) {
            active.baseUs += UsbAudioNative.nativeFramesPlayed(active.handle) * 1_000_000L / active.deviceRate
            UsbAudioNative.nativeStop(active.handle)
            active.handle = 0
        }
        val d = device ?: return false
        val intf = (0 until d.interfaceCount).map(d::getInterface)
            .firstOrNull { it.id == active.alt.interfaceNumber && it.alternateSetting == active.alt.alternateSetting } ?: return false
        if (!opened.setInterface(intf)) return false
        setSampleRate(opened, parsed, active.alt, active.deviceRate)
        val inputRate = if (active.dsd != null) active.deviceRate else active.inputRate
        val handle = startNative(opened, active.alt, active.deviceRate, inputRate, active.bufferMs, active.dither, active.dsd)
        if (handle == 0L) return false
        synchronized(active) {
            active.handle = handle
            UsbAudioNative.nativeSetPaused(handle, active.paused)
        }
        VerboseLog.w(TAG, "stream restarted in place (${active.restarts})")
        return true
    }

    /** 设置页用的实时统计。 */
    fun liveStats(): UsbLiveStats? = synchronized(this) {
        val active = stream ?: return null
        synchronized(active) {
            if (active.closed || active.handle == 0L) return null
            val rate = active.deviceRate.coerceAtLeast(1)
            UsbLiveStats(
                bufferedMs = (UsbAudioNative.nativeFramesQueued(active.handle) * 1000 / rate).toInt(),
                capacityMs = (UsbAudioNative.nativeCapacityFrames(active.handle) * 1000 / rate).toInt(),
                underruns = UsbAudioNative.nativeUnderruns(active.handle),
                measuredRate = UsbAudioNative.nativeMeasuredRate(active.handle),
                restarts = active.restarts,
            )
        }
    }

    private fun stopStreamLocked() {
        val active = stream ?: return
        diagnosticGeneration++
        collectDiagnosticsLocked(force = true)
        diagnostic(UsbDiagnosticEvent.STREAM, 3, SystemClock.elapsedRealtime())
        stream = null
        active.closed = true
        synchronized(active) {
            active.closed = true
            if (active.handle != 0L) UsbAudioNative.nativeStop(active.handle)
        }
        val parsed = topology
        val opened = connection
        val d = device
        if (parsed != null && opened != null && d != null) {
            (0 until d.interfaceCount).map(d::getInterface)
                .firstOrNull { it.id == active.alt.interfaceNumber && it.alternateSetting == 0 }
                ?.let { opened.setInterface(it) }
        }
        if (_state.value.status == UsbDriverStatus.STREAMING) {
            _state.value = _state.value.copy(status = UsbDriverStatus.READY, format = null, dsd = null)
        }
    }

    private val restartBusy = AtomicBoolean()

    internal fun reportFailure(active: ActiveStream, message: String) {
        if (!restartBusy.compareAndSet(false, true)) return
        worker.execute {
            try {
                val recovered = synchronized(this) {
                    if (stream !== active) return@synchronized true
                    VerboseLog.w(TAG, "stream failed: $message")
                    runCatching { restartLocked(active) }.getOrDefault(false)
                }
                if (!recovered) {
                    synchronized(this) {
                        if (stream === active) {
                            release(publishOff = false, reset = false)
                            publish(UsbDriverStatus.ERROR, detail = "USB 传输中断：$message，正在重新连接")
                        }
                    }
                    if (enabled) mainHandler.postDelayed({ ensureAttached() }, 300L)
                }
            } finally {
                restartBusy.set(false)
            }
        }
    }

    private fun chooseFormat(
        opened: UsbDeviceConnection,
        parsed: UacTopology,
        rate: Int,
        channels: Int,
        sourceBits: Int,
    ): Pair<UacAlt, Int>? {
        val preferred = if (initialized) runCatching { preferences.getInt(PREF_BIT_DEPTH, 0) }.getOrDefault(0) else 0
        val wantBits = if (preferred in setOf(16, 24, 32)) preferred else sourceBits.coerceIn(16, 32)
        fun rank(alt: UacAlt) = (if (alt.channels == channels) 0 else if (alt.channels == 2) 1000 else 2000) +
            (if (alt.bits == wantBits) 0 else if (alt.bits >= wantBits) alt.bits - wantBits else 100 + wantBits - alt.bits)
        val exact = parsed.alts.filter { supports(opened, parsed, it, rate) && fits(it, rate) }.minByOrNull(::rank)
        if (exact != null) return exact to rate
        val options = parsed.alts.flatMap { alt -> ratesOf(opened, parsed, alt).filter { fits(alt, it) }.map { alt to it } }
        return options.minWithOrNull(compareBy({ if (it.second >= rate) it.second - rate else 1_000_000 + rate - it.second }, { rank(it.first) }))
    }

    private fun fits(alt: UacAlt, rate: Int): Boolean {
        val interval = 1 shl (alt.interval.coerceIn(1, 16) - 1)
        val pps = if (speed >= 3) 8000 / interval else 1000
        return (rate / pps + 1) * alt.frameBytes <= alt.maxPacket
    }

    private fun supports(opened: UsbDeviceConnection, parsed: UacTopology, alt: UacAlt, rate: Int): Boolean {
        if (alt.uacVersion == 2) return clockRanges(opened, parsed, alt).any { rate in it }
        if (alt.discreteRates.isNotEmpty()) return rate in alt.discreteRates
        return alt.continuousRates?.contains(rate) ?: false
    }

    private fun ratesOf(opened: UsbDeviceConnection, parsed: UacTopology, alt: UacAlt): List<Int> {
        val common = listOf(44_100, 48_000, 88_200, 96_000, 176_400, 192_000, 352_800, 384_000)
        return if (alt.uacVersion == 2) {
            val ranges = clockRanges(opened, parsed, alt)
            common.filter { r -> ranges.any { r in it } }
        } else if (alt.discreteRates.isNotEmpty()) {
            alt.discreteRates
        } else {
            common.filter { alt.continuousRates?.contains(it) == true }
        }
    }

    private fun clockId(opened: UsbDeviceConnection, parsed: UacTopology, alt: UacAlt): Int? {
        var id = parsed.terminalClock[alt.terminalLink] ?: parsed.clockSources.firstOrNull() ?: return null
        repeat(6) {
            when {
                id in parsed.clockSources -> return id
                parsed.clockSelectors.containsKey(id) -> {
                    val inputs = parsed.clockSelectors.getValue(id)
                    val buffer = ByteArray(1)
                    val read = diagnosticControlTransfer(opened, 0xA1, 0x01, 0x0100, (id shl 8) or parsed.controlInterface, buffer, 1, 300)
                    val pin = if (read == 1) buffer[0].toInt() and 0xFF else 1
                    diagnostic(UsbDiagnosticEvent.CLOCK_SELECTOR, id.toLong(), if (read == 1) pin.toLong() else -1)
                    id = inputs.getOrNull(pin - 1) ?: inputs.firstOrNull() ?: return null
                }
                parsed.clockMultipliers.containsKey(id) -> {
                    diagnostic(UsbDiagnosticEvent.CLOCK_MULTIPLIER, id.toLong(), parsed.clockMultipliers.getValue(id).toLong())
                    id = parsed.clockMultipliers.getValue(id)
                }
                else -> return id
            }
        }
        return id
    }

    private fun clockRanges(opened: UsbDeviceConnection, parsed: UacTopology, alt: UacAlt): List<IntRange> {
        val clock = clockId(opened, parsed, alt) ?: return emptyList()
        clockRates[clock]?.let { return it }
        val buffer = ByteArray(2 + 12 * 32)
        val read = diagnosticControlTransfer(opened, 0xA1, 0x02, 0x0100, (clock shl 8) or parsed.controlInterface, buffer, buffer.size, 500)
        val ranges = if (read >= 2) {
            val count = (buffer[0].toInt() and 0xFF) or ((buffer[1].toInt() and 0xFF) shl 8)
            (0 until count).mapNotNull { i ->
                val at = 2 + i * 12
                if (at + 12 > read) return@mapNotNull null
                fun u32(o: Int) = (buffer[o].toLong() and 0xFF) or ((buffer[o + 1].toLong() and 0xFF) shl 8) or
                    ((buffer[o + 2].toLong() and 0xFF) shl 16) or ((buffer[o + 3].toLong() and 0xFF) shl 24)
                u32(at).toInt()..u32(at + 4).toInt()
            }
        } else emptyList()
        clockRates[clock] = ranges
        return ranges
    }

    private fun setSampleRate(opened: UsbDeviceConnection, parsed: UacTopology, alt: UacAlt, rate: Int): Boolean {
        return if (alt.uacVersion == 2) {
            val clock = clockId(opened, parsed, alt) ?: return false
            diagnostic(UsbDiagnosticEvent.CLOCK_SOURCE, clock.toLong(), (parsed.clockControls[clock] ?: 0).toLong())
            val data = byteArrayOf(rate.toByte(), (rate shr 8).toByte(), (rate shr 16).toByte(), (rate shr 24).toByte())
            val index = (clock shl 8) or parsed.controlInterface
            diagnosticControlTransfer(opened, 0x21, 0x01, 0x0100, index, data, 4, 1000)
            repeat(5) {
                val back = ByteArray(4)
                if (diagnosticControlTransfer(opened, 0xA1, 0x01, 0x0100, index, back, 4, 500) == 4) {
                    val value = (back[0].toInt() and 0xFF) or ((back[1].toInt() and 0xFF) shl 8) or
                        ((back[2].toInt() and 0xFF) shl 16) or ((back[3].toInt() and 0xFF) shl 24)
                    diagnostic(UsbDiagnosticEvent.CLOCK_READ, clock.toLong(), value.toLong())
                    if (value == rate) return true
                }
                Thread.sleep(20)
            }
            false
        } else {
            val data = byteArrayOf(rate.toByte(), (rate shr 8).toByte(), (rate shr 16).toByte())
            val sent = diagnosticControlTransfer(opened, 0x22, 0x01, 0x0100, alt.dataEndpoint, data, 3, 1000)
            sent == 3 || (alt.discreteRates.size <= 1 && alt.continuousRates == null)
        }
    }

    private class VolumeControl(val unit: Int, val channels: List<Int>, val minDb256: Int, val maxDb256: Int, val resDb256: Int, val uac2: Boolean)

    private fun setupVolume(parsed: UacTopology) {
        val opened = connection ?: return
        val unitInfo = parsed.volumeUnit(parsed.alts.first().terminalLink)
        volume = null
        if (unitInfo != null) {
            val channels = if (unitInfo.masterVolume) listOf(0) else unitInfo.channelVolumes
            val probe = channels.first()
            val index = (unitInfo.unitId shl 8) or parsed.controlInterface
            val wValue = (0x02 shl 8) or probe
            val range: Triple<Int, Int, Int>? = if (parsed.version == 2) {
                val buffer = ByteArray(2 + 6 * 8)
                var read = diagnosticControlTransfer(opened, 0xA1, 0x02, wValue, index, buffer, buffer.size, 500)
                var attempt = 0
                while (read < 8 && attempt < 2) {
                    attempt++
                    read = diagnosticControlTransfer(opened, 0xA1, 0x02, wValue, index, buffer, buffer.size, 500)
                }
                if (read >= 8) {
                    fun s16(o: Int) = ((buffer[o].toInt() and 0xFF) or (buffer[o + 1].toInt() shl 8)).toShort().toInt()
                    val min = s16(2)
                    val max = s16(4)
                    if (max > min) Triple(min, max, s16(6).coerceAtLeast(1)) else null
                } else null
            } else {
                fun get(request: Int): Int? {
                    val buffer = ByteArray(2)
                    return if (diagnosticControlTransfer(opened, 0xA1, request, wValue, index, buffer, 2, 500) == 2) {
                        ((buffer[0].toInt() and 0xFF) or (buffer[1].toInt() shl 8)).toShort().toInt()
                    } else null
                }
                val min = get(0x82)
                val max = get(0x83)
                if (min != null && max != null) Triple(min, max, (get(0x84) ?: 1).coerceAtLeast(1)) else null
            }
            if (range != null && range.second > range.first) {
                volume = VolumeControl(unitInfo.unitId, channels, range.first, range.second, range.third, parsed.version == 2)
                if (unitInfo.masterMute) {
                    diagnosticControlTransfer(opened, 0x21, 0x01, 0x0100, index, byteArrayOf(0), 1, 300)
                }
            }
        }
        diagnosticProbePending = diagnosticsEnabled
        volume?.let { diagnostic(UsbDiagnosticEvent.VOLUME_RANGE, it.minDb256.toLong(), it.maxDb256.toLong()); diagnostic(UsbDiagnosticEvent.VOLUME_RESOLUTION, it.unit.toLong(), it.resDb256.toLong()) }
        applyVolume(_state.value.level)
    }

    /** [value] 按当前级数算，0 到 [UsbDriverState.volumeSteps] */
    @Synchronized
    fun setVolume(value: Int) {
        if (volumeMode == "FIXED") {
            applyVolume(1000)
            return
        }
        val level = (value * 1000 / volumeSteps).coerceIn(0, maxVolume * 10)
        if (initialized) preferences.edit().putInt(PREF_LEVEL, level).putInt(PREF_VOLUME, level / 10).apply()
        _state.value = _state.value.copy(level = level)
        applyVolume(level)
    }

    private val effectiveVolumeMode: String
        get() = volumeMode.let { if (it == "SOFTWARE" && dsdActive && volume != null) "HARDWARE" else it }

    private fun applyVolume(requested: Int) {
        val mode = effectiveVolumeMode
        val level = if (mode == "FIXED") 1000 else requested.coerceAtMost(maxVolume * 10)
        val p = level / 1000f
        val control = volume
        val opened = connection
        if (control == null || opened == null || mode == "SOFTWARE") {
            if (control != null && opened != null) {
                setHardwareDb(opened, control, control.maxDb256)
                softwareGain = (p * p).coerceIn(0f, 1f)
                return
            }
            if (mode == "HARDWARE") {
                if (!volumeDiscoveryBusy) {
                    volumeDiscoveryBusy = true
                    try {
                        topology?.let { parsed -> if (volume == null) setupVolume(parsed) }
                    } finally {
                        volumeDiscoveryBusy = false
                    }
                }
                val retried = volume
                val reopened = connection
                if (retried != null && reopened != null) {
                    softwareGain = 1f
                    val hardwareDb = if (p <= 0f) retried.minDb256 / 256.0 else retried.maxDb256 / 256.0 + 20.0 * log10((p * p).toDouble())
                    setHardwareDb(reopened, retried, (hardwareDb * 256.0).roundToInt().coerceIn(retried.minDb256, retried.maxDb256))
                    return
                }
                softwareGain = 1f
                return
            }
            softwareGain = (p * p).coerceIn(0f, 1f)
            return
        }
        softwareGain = 1f
        val db = if (p <= 0f) control.minDb256 / 256.0 else control.maxDb256 / 256.0 + 20.0 * log10((p * p).toDouble())
        val raw = (db * 256.0).roundToInt().coerceIn(control.minDb256, control.maxDb256)
        setHardwareDb(opened, control, raw)
    }

    private fun setHardwareDb(opened: UsbDeviceConnection, control: VolumeControl, db256: Int) {
        diagnosticProbePending = diagnosticsEnabled
        diagnostic(UsbDiagnosticEvent.VOLUME_REQUEST, control.unit.toLong(), db256.toLong())
        val stepped = control.minDb256 + ((db256 - control.minDb256) / control.resDb256) * control.resDb256
        val data = byteArrayOf(stepped.toByte(), (stepped shr 8).toByte())
        val index = (control.unit shl 8) or (topology?.controlInterface ?: 0)
        control.channels.forEach { channel ->
            diagnosticControlTransfer(opened, 0x21, 0x01, (0x02 shl 8) or channel, index, data, 2, 300)
        }
    }

    /** 按一下音量键；[direction] 为 1 或 -1 */
    fun nudgeVolume(direction: Int) = setVolume(_state.value.volume + direction * keyStep)

    /** 设置页“重新连接”：放到后台线程，免得 USB 控制传输卡住界面。 */
    fun retry() {
        if (!initialized) return
        worker.execute {
            synchronized(this) { if (connection != null && _state.value.status == UsbDriverStatus.ERROR) release(publishOff = false, reset = false) }
            runCatching { attach() }
        }
    }

    /** 没打开设备时也尽量给出名字（插着但还没授权时显示用）。 */
    fun pluggedDeviceName(): String? = if (!initialized) null else
        usbManager.deviceList.values.firstOrNull(::isAudioOutput)?.let { d ->
            runCatching { d.productName }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: UsbVendors.name(d.vendorId)?.let { "$it USB 音频设备" }
                ?: "USB 音频设备（%04X:%04X）".format(d.vendorId, d.productId)
        }

    private fun readDeviceInfo(target: UsbDevice, opened: UsbDeviceConnection, parsed: UacTopology): UsbDeviceInfo {
        val raw = opened.rawDescriptors ?: ByteArray(0)
        fun u8(i: Int) = if (i < raw.size) raw[i].toInt() and 0xFF else 0
        val fd = opened.fileDescriptor
        fun str(index: Int) = if (index > 0) runCatching { UsbAudioNative.nativeStringDescriptor(fd, index) }.getOrNull()?.trim()?.takeIf { it.isNotBlank() } else null
        val vid = target.vendorId
        val pid = target.productId
        val manufacturer = str(u8(14)) ?: runCatching { target.manufacturerName }.getOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: UsbVendors.name(vid)
        val product = str(u8(15)) ?: runCatching { target.productName }.getOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: UsbVendors.name(vid)?.let { "$it USB DAC" } ?: "USB DAC"
        val serial = str(u8(16))
        val bcd = u8(2) or (u8(3) shl 8)
        val usbVersion = if (bcd > 0) "USB ${bcd shr 8}.${(bcd shr 4) and 0xF}" else null
        val speedLabel = when (speed) { 1 -> "低速"; 2 -> "全速 12 Mbps"; 3 -> "高速 480 Mbps"; 5 -> "超高速 5 Gbps"; 6 -> "超高速 10 Gbps"; else -> null }
        return UsbDeviceInfo(
            product = product, manufacturer = manufacturer?.takeIf { it != product }, vendorId = vid, productId = pid,
            serial = serial, usbVersion = usbVersion, speed = speedLabel, uac = parsed.version,
            outputs = outputTerminals(raw), chip = UsbVendors.chip(vid),
        )
    }

    /** 从音频控制接口里找输出端类型（耳机、扬声器、线路输出、数字输出……）。 */
    private fun outputTerminals(raw: ByteArray): List<String> {
        val out = LinkedHashSet<String>()
        var i = 0
        var inControl = false
        while (i + 1 < raw.size) {
            val len = raw[i].toInt() and 0xFF
            if (len < 2 || i + len > raw.size) break
            val type = raw[i + 1].toInt() and 0xFF
            if (type == 4 && len >= 9) inControl = (raw[i + 5].toInt() and 0xFF) == 1 && (raw[i + 6].toInt() and 0xFF) == 1
            if (inControl && type == 0x24 && len >= 6 && (raw[i + 2].toInt() and 0xFF) == 0x03) {
                val term = (raw[i + 4].toInt() and 0xFF) or ((raw[i + 5].toInt() and 0xFF) shl 8)
                when (term) {
                    0x0301 -> "扬声器"; 0x0302 -> "耳机"; 0x0304 -> "桌面扬声器"; 0x0402 -> "耳麦"
                    0x0603 -> "线路输出"; 0x0602, 0x0605 -> "数字输出（S/PDIF）"; 0x0604 -> "旧式音频接口"
                    0x0300 -> "模拟输出"; else -> null
                }?.let(out::add)
            }
            i += len
        }
        return out.toList()
    }

    private fun publish(status: UsbDriverStatus, name: String? = _state.value.deviceName, detail: String? = null) {
        _state.value = _state.value.copy(status = status, deviceName = name, detail = detail, format = null, bitPerfect = false, dsd = null)
    }

    private fun formatRate(rate: Int): String =
        if (rate % 1000 == 0) "${rate / 1000} kHz" else String.format(java.util.Locale.ROOT, "%.1f kHz", rate / 1000.0)

    private fun describeCapabilities(parsed: UacTopology): String {
        val opened = connection ?: return ""
        return parsed.alts.map { alt ->
            val rates = ratesOf(opened, parsed, alt).joinToString("/") { (it / 1000.0).let { k -> if (k % 1.0 == 0.0) k.toInt().toString() else k.toString() } }
            "${alt.channels}ch ${alt.bits}bit @ $rates kHz"
        }.distinct().plus(listOfNotNull(dsdCaps?.describe())).joinToString("；") + " · UAC${parsed.version}" + if (speed >= 3) " · 高速" else " · 全速"
    }

    @Suppress("unused")
    private fun percentFromDb(db: Double, max: Double): Int = (10.0.pow((db - max) / 40.0) * 100).roundToInt()
}
