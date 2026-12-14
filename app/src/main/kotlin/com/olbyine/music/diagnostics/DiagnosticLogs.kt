package com.olbyine.music.diagnostics

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import com.olbyine.music.BuildConfig
import com.olbyine.music.OlbyineApplication
import com.olbyine.music.playback.usb.UsbAudioDriver
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

object DiagnosticLogs {
    private data class Command(
        val event: DiagnosticEvent? = null,
        val first: Int = 0,
        val second: Int = 0,
        val action: Int = 0,
        val reply: CompletableDeferred<DiagnosticSnapshot>? = null,
        val export: CompletableDeferred<ByteArray?>? = null,
        val usb: List<UsbDiagnosticRecord>? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val commands = Channel<Command>(256)
    private val dropped = AtomicLong()
    private val mutableState = MutableStateFlow(DiagnosticSnapshot())
    private val mutableDetailed = MutableStateFlow(false)
    val detailed: StateFlow<Boolean> = mutableDetailed.asStateFlow()
    @Volatile
    private var directory: File? = null
    val state: StateFlow<DiagnosticSnapshot> = mutableState.asStateFlow()
    @Volatile
    private var initialized = false

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        val directory = File(context.noBackupFilesDir, "diagnostics")
        this.directory = directory
        VerboseLog.install(directory)
        mutableDetailed.value = runCatching { context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE).getBoolean("detailed", false) }.getOrDefault(false)
        VerboseLog.configure(false, mutableDetailed.value)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            VerboseLog.e("Crash", "uncaught thread=${thread.name} state=${mutableState.value.recording} detailed=${mutableDetailed.value}", error)
            previousHandler?.uncaughtException(thread, error)
        }
        val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        initialized = true
        scope.launch {
            val store = DiagnosticLogStore(directory, elapsed = SystemClock::elapsedRealtime, bootCount = { boot })
            store.record(DiagnosticEvent.APP_PROCESS)
            mutableState.value = store.snapshot()
            UsbAudioDriver.setDiagnosticsEnabled(mutableState.value.recording)
            for (command in commands) {
                val lost = dropped.getAndSet(0)
                if (lost > 0) store.recordUsb(listOf(UsbDiagnosticRecord(UsbDiagnosticEvent.DROPPED, 0, 1, lost)))
                if (command.action == 2 || command.export != null) {
                    store.recordUsb(UsbAudioDriver.captureDiagnostics())
                }
                VerboseLog.configure(
                    when {
                        command.action == 1 -> true
                        command.action == 2 -> false
                        else -> mutableState.value.recording
                    },
                    mutableDetailed.value,
                )
                when {
                    command.usb != null -> store.recordUsb(command.usb)
                    command.event != null -> store.record(command.event, command.first, command.second)
                    command.action == 1 -> {
                        val wasRecording = store.snapshot().recording
                        store.start()
                        if (!wasRecording) captureState(store)
                    }
                    command.action == 2 -> store.stop()
                    command.action == 3 -> store.recordUsb(UsbAudioDriver.captureDiagnostics(force = false))
                }
                command.export?.complete(mergeVerbose(store.export()))
                val snapshot = store.snapshot()
                mutableState.value = snapshot
                VerboseLog.configure(snapshot.recording, mutableDetailed.value)
                UsbAudioDriver.setDiagnosticsEnabled(snapshot.recording)
                command.reply?.complete(snapshot)
            }
        }
        scope.launch {
            while (true) {
                delay(200)
                if (state.value.recording) {
                    commands.trySend(Command(action = 3))
                }
            }
        }
    }

    fun setDetailed(context: Context, value: Boolean) {
        mutableDetailed.value = value
        runCatching { context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE).edit().putBoolean("detailed", value).apply() }
        VerboseLog.configure(state.value.recording, value)
    }

    private fun mergeVerbose(structured: ByteArray?): ByteArray? {
        val folder = directory ?: return structured
        val current = runCatching { File(folder, "verbose.log").takeIf { it.isFile }?.readBytes() }.getOrNull()
        val previous = runCatching { File(folder, "verbose.old.log").takeIf { it.isFile }?.readBytes() }.getOrNull()
        if ((current == null || current.isEmpty()) && (previous == null || previous.isEmpty())) return structured
        val out = java.io.ByteArrayOutputStream()
        structured?.let { out.write(it) }
        previous?.let {
            out.write("\n--- VERBOSE previous segment (MM-dd HH:mm:ss.SSS pid tid level tag: message) ---\n".toByteArray())
            out.write(it)
        }
        current?.let {
            out.write("\n--- VERBOSE (MM-dd HH:mm:ss.SSS pid tid level tag: message) ---\n".toByteArray())
            out.write(it)
        }
        return out.toByteArray()
    }

    fun record(event: DiagnosticEvent, first: Int = 0, second: Int = 0) {
        if (!state.value.recording) return
        VerboseLog.d("Diag", "${event.name} $first $second")
        if (commands.trySend(Command(event = event, first = first, second = second)).isFailure) dropped.incrementAndGet()
    }

    fun recordUsb(records: List<UsbDiagnosticRecord>) {
        if (!state.value.recording) return
        for (batch in records.chunked(128)) {
            if (commands.trySend(Command(usb = batch)).isFailure) dropped.addAndGet(batch.size.toLong())
        }
    }

    suspend fun start(): DiagnosticSnapshot {
        if (!initialized) return DiagnosticSnapshot(reason = DiagnosticStopReason.IO_ERROR)
        val reply = CompletableDeferred<DiagnosticSnapshot>()
        commands.send(Command(action = 1, reply = reply))
        return reply.await()
    }

    suspend fun stop(): DiagnosticSnapshot {
        if (!initialized) return state.value
        val reply = CompletableDeferred<DiagnosticSnapshot>()
        commands.send(Command(action = 2, reply = reply))
        return reply.await()
    }

    suspend fun export(): ByteArray? {
        if (!initialized) return null
        val reply = CompletableDeferred<ByteArray?>()
        commands.send(Command(export = reply))
        return reply.await()
    }

    private fun captureState(store: DiagnosticLogStore) {
        store.record(DiagnosticEvent.PLATFORM_API, Build.VERSION.SDK_INT)
        store.record(DiagnosticEvent.APP_VERSION, BuildConfig.VERSION_CODE)
        OlbyineApplication.instance?.let { app ->
            val playback = app.playback.state.value
            store.record(DiagnosticEvent.PLAYBACK_CONNECTED, if (playback.connected) 1 else 0)
            store.record(DiagnosticEvent.PLAYBACK_STATE, playback.playbackState, if (playback.isPlaying) 1 else 0)
            store.record(DiagnosticEvent.USB_SYSTEM_STATE, app.playback.usbBitPerfectState.value.status.ordinal)
        }
        store.record(DiagnosticEvent.USB_DRIVER_STATE, UsbAudioDriver.state.value.status.ordinal)
        VerboseLog.i("Diagnostics", "session start model=${Build.MODEL} manufacturer=${Build.MANUFACTURER} android=${Build.VERSION.RELEASE} api=${Build.VERSION.SDK_INT} app=${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE}) abi=${Build.SUPPORTED_ABIS.joinToString("/")}")
    }
}
