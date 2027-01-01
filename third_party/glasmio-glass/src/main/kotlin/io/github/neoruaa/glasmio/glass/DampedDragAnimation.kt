package io.github.neoruaa.glasmio.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatorMutex
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

class DampedDragAnimation(
    private val animationScope: CoroutineScope,
    val initialValue: Float,
    val valueRange: ClosedRange<Float>,
    val visibilityThreshold: Float,
    val initialScale: Float,
    val pressedScale: Float,
    val onDragStarted: DampedDragAnimation.(position: Offset) -> Unit,
    val onDragStopped: DampedDragAnimation.() -> Unit,
    val onDrag: DampedDragAnimation.(size: IntSize, dragAmount: Offset) -> Unit,
    consumeGestures: Boolean = false,
    val onDragCancelled: DampedDragAnimation.() -> Unit = onDragStopped,
    private val dragCoordinateSpace: (() -> LayoutCoordinates?)? = null,
    sharedValueAnimation: Animatable<Float, AnimationVector1D>? = null,
    horizontalDragOnly: Boolean = false,
    private val lensStyle: NativeControlLensStyle? = null,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {

    // The switch thumb travels on UIKit's own spring, as in Glasmio 0.1.8.
    private val valueAnimationSpec =
        if (lensStyle == NativeControlLensStyle.SwitchThumb) spring(.75f, 438.64908f, visibilityThreshold)
        else spring(1f, 1000f, visibilityThreshold)
    private val velocityAnimationSpec =
        spring(0.5f, 300f, visibilityThreshold * 10f)
    // UIKit's lens spec supplies distinct lift/unlift springs for its small variant.
    private val nativeLiftSpec = lensStyle?.let {
        when (it) {
            NativeControlLensStyle.SwitchThumb, NativeControlLensStyle.SliderThumb ->
                spring(.625f, 541.54208f, .001f)
            NativeControlLensStyle.SegmentedIndicator, NativeControlLensStyle.TabBarIndicator ->
                spring(1f, 631.65468f, .001f)
        }
    }
    private val nativeUnliftSpec = lensStyle?.let {
        when (it) {
            NativeControlLensStyle.SwitchThumb, NativeControlLensStyle.SliderThumb ->
                spring(.7f, 157.91367f, .001f)
            NativeControlLensStyle.SegmentedIndicator, NativeControlLensStyle.TabBarIndicator ->
                spring(1f, 631.65468f, .001f)
        }
    }
    private val pressProgressAnimationSpec = nativeLiftSpec ?: spring(1f, 1000f, 0.001f)
    private val releaseProgressAnimationSpec = nativeUnliftSpec ?: pressProgressAnimationSpec
    private val scaleXAnimationSpec =
        nativeLiftSpec ?: spring(0.6f, 250f, 0.001f)
    private val scaleYAnimationSpec =
        nativeLiftSpec ?: spring(0.7f, 250f, 0.001f)
    private val releaseScaleXAnimationSpec = nativeUnliftSpec ?: scaleXAnimationSpec
    private val releaseScaleYAnimationSpec = nativeUnliftSpec ?: scaleYAnimationSpec

    private val valueAnimation =
        sharedValueAnimation ?: Animatable(initialValue, visibilityThreshold)
    // Input must accumulate before the animation coroutine gets a chance to run.
    private var requestedTarget by mutableFloatStateOf(valueAnimation.targetValue)
    private var targetRequest = 0L
    private val velocityAnimation =
        Animatable(0f, 5f)
    private val pressProgressAnimation =
        Animatable(0f, 0.001f)
    private val scaleXAnimation =
        Animatable(initialScale, 0.001f)
    private val scaleYAnimation =
        Animatable(initialScale, 0.001f)

    private val mutatorMutex = MutatorMutex()
    private var releaseJob: Job? = null
    private var releaseGeneration = 0L
    private var nativeLiftStarted: TimeMark? = null
    private var nativeWantsLifted = false
    var isDragging: Boolean = false
        private set

    private val velocityTracker = VelocityTracker()

    val value: Float get() = valueAnimation.value
    val progress: Float get() = (value - valueRange.start) / (valueRange.endInclusive - valueRange.start)
    val targetValue: Float get() = requestedTarget
    val pressProgressState: State<Float> = pressProgressAnimation.asState()
    val pressProgress: Float get() = pressProgressState.value
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value
    val velocity: Float get() = velocityAnimation.value

    private var dragCoordinates: LayoutCoordinates? = null

    val modifier: Modifier = Modifier
        .then(if (dragCoordinateSpace != null) {
            Modifier.onGloballyPositioned { dragCoordinates = it }
        } else Modifier)
        .pointerInput(this) {
            inspectDragGestures(
                consumeGestures = consumeGestures,
                horizontalDragOnly = horizontalDragOnly,
                onDragStart = { down ->
                    isDragging = true
                    onDragStarted(down.position)
                    press()
                },
                onDragEnd = {
                    isDragging = false
                    onDragStopped()
                    release()
                },
                onDragCancel = {
                    isDragging = false
                    onDragCancelled()
                    release()
                }
            ) { change, dragAmount ->
                val source = dragCoordinates
                val destination = dragCoordinateSpace?.invoke()
                val amount = if (source?.isAttached == true && destination?.isAttached == true) {
                    // Convert a vector at the current transform; subtract origins so the
                    // moving indicator itself cannot contribute extra finger travel.
                    destination.localPositionOf(source, dragAmount) -
                        destination.localPositionOf(source, Offset.Zero)
                } else dragAmount
                onDrag(size, amount)
            }
        }

    fun press() {
        releaseGeneration++
        releaseJob?.cancel()
        releaseJob = null
        if (lensStyle != null) {
            if (!nativeWantsLifted) nativeLiftStarted = timeSource.markNow()
            nativeWantsLifted = true
        }
        velocityTracker.resetTracking()
        animationScope.launch {
            launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(pressedScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(pressedScale, scaleYAnimationSpec) }
        }
    }

    fun release() {
        releaseGeneration++
        val generation = releaseGeneration
        releaseJob?.cancel()
        val liftStarted = nativeLiftStarted
        val operation = animationScope.launch {
            if (lensStyle == null) {
                withFrameNanos { }
                if (value != targetValue) {
                    val threshold = (valueRange.endInclusive - valueRange.start) * 0.025f
                    snapshotFlow { valueAnimation.value }
                        .filter { abs(it - targetValue) < threshold }
                        .first()
                }
            } else {
                // UIKit's hang time is a minimum lifted lifetime, not a post-up delay.
                while (liftStarted != null && liftStarted.elapsedNow() < 220.milliseconds) {
                    withFrameNanos { }
                }
                if (generation != releaseGeneration) return@launch
                nativeWantsLifted = false
            }
            coroutineScope {
                launch { pressProgressAnimation.animateTo(0f, releaseProgressAnimationSpec) }
                launch { scaleXAnimation.animateTo(initialScale, releaseScaleXAnimationSpec) }
                launch { scaleYAnimation.animateTo(initialScale, releaseScaleYAnimationSpec) }
            }
            if (generation == releaseGeneration) {
                velocityAnimation.animateTo(0f, velocityAnimationSpec)
                pressProgressAnimation.snapTo(0f)
                scaleXAnimation.snapTo(initialScale)
                scaleYAnimation.snapTo(initialScale)
                velocityAnimation.snapTo(0f)
            }
        }
        releaseJob = operation
    }

    fun updateValue(value: Float) {
        val targetValue = value.coerceIn(valueRange)
        requestedTarget = targetValue
        val request = ++targetRequest
        animationScope.launch {
            if (request != targetRequest) return@launch
            valueAnimation.animateTo(targetValue, valueAnimationSpec) { updateVelocity(request) }
        }
    }

    fun animateToValue(value: Float, animatePress: Boolean = true) {
        val targetValue = value.coerceIn(valueRange)
        requestedTarget = targetValue
        val request = ++targetRequest
        animationScope.launch {
            if (request != targetRequest) return@launch
            mutatorMutex.mutate {
                if (request != targetRequest) return@mutate
                if (animatePress) press()
                launch {
                    if (request == targetRequest) {
                        valueAnimation.animateTo(targetValue, valueAnimationSpec)
                        if (request == targetRequest) velocityAnimation.animateTo(0f, velocityAnimationSpec)
                    }
                }
                if (animatePress || (!isDragging && (nativeWantsLifted || pressProgressAnimation.targetValue > 0f))) {
                    release()
                }
            }
        }
    }

    private fun updateVelocity(request: Long) {
        if (request != targetRequest) return
        velocityTracker.addPosition(
            Clock.System.now().toEpochMilliseconds(),
            Offset(value, 0f)
        )
        val targetVelocity = velocityTracker.calculateVelocity().x / (valueRange.endInclusive - valueRange.start)
        animationScope.launch { velocityAnimation.animateTo(targetVelocity, velocityAnimationSpec) }
    }
}
