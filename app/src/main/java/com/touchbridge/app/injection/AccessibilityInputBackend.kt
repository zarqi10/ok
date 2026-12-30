package com.touchbridge.app.injection

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import com.touchbridge.app.engine.TouchCommand
import com.touchbridge.app.model.BackendType
import com.touchbridge.app.service.TouchBridgeAccessibilityService
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Legitimate no-root backend using AccessibilityService.dispatchGesture().
 *
 * Platform limitation: Android's Accessibility gesture API cannot hold arbitrary
 * independent simultaneous multi-touch pointers indefinitely and cancels any
 * in-flight gesture if another is dispatched immediately. This adapter skips
 * overlapping continuous PointerMove spam so taps/swipes complete cleanly.
 */
class AccessibilityInputBackend : InputBackend {

    override val type: BackendType = BackendType.ACCESSIBILITY_GESTURE
    override val displayName: String = "Accessibility Gesture Service"
    override val supportsContinuousMultiTouch: Boolean = false

    private val gestureInFlight = AtomicBoolean(false)

    override val isReady: Boolean
        get() = TouchBridgeAccessibilityService.instance != null

    override val statusDescription: String
        get() = if (isReady) {
            "Active (taps & swipes ready; limited simultaneous multi-touch)"
        } else {
            "Enable TouchBridge Input Service in Android Accessibility settings"
        }

    override suspend fun dispatch(
        command: TouchCommand,
        screenWidth: Int,
        screenHeight: Int
    ): InjectionResult {
        val service = TouchBridgeAccessibilityService.instance
            ?: return InjectionResult(
                success = false,
                backend = type,
                message = "AccessibilityService is not running."
            )

        if (command is TouchCommand.SwitchMode || command is TouchCommand.PointerUp) {
            return InjectionResult(true, type, "Acknowledged")
        }

        // Prevent rapid analog PointerMove streams from cancelling active gestures
        if (command is TouchCommand.PointerMove && gestureInFlight.get()) {
            return InjectionResult(true, type, "Skipped overlapping move (use Shizuku for continuous stick)")
        }

        val gesture = when (command) {
            is TouchCommand.Tap -> {
                val x = (command.point.x * screenWidth).coerceIn(1f, (screenWidth - 1).coerceAtLeast(1).toFloat())
                val y = (command.point.y * screenHeight).coerceIn(1f, (screenHeight - 1).coerceAtLeast(1).toFloat())
                buildSinglePointGesture(x, y, command.durationMs.coerceIn(25L, 200L))
            }
            is TouchCommand.DoubleTap -> {
                val x = (command.point.x * screenWidth).coerceIn(1f, (screenWidth - 1).coerceAtLeast(1).toFloat())
                val y = (command.point.y * screenHeight).coerceIn(1f, (screenHeight - 1).coerceAtLeast(1).toFloat())
                val path = Path().apply { moveTo(x, y); lineTo(x + 0.5f, y + 0.5f) }
                GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0L, 45L))
                    .addStroke(GestureDescription.StrokeDescription(path, 110L, 45L))
                    .build()
            }
            is TouchCommand.PointerDown -> {
                val x = (command.point.x * screenWidth).coerceIn(1f, (screenWidth - 1).coerceAtLeast(1).toFloat())
                val y = (command.point.y * screenHeight).coerceIn(1f, (screenHeight - 1).coerceAtLeast(1).toFloat())
                buildSinglePointGesture(x, y, 60L)
            }
            is TouchCommand.PointerMove -> {
                val x = (command.point.x * screenWidth).coerceIn(1f, (screenWidth - 1).coerceAtLeast(1).toFloat())
                val y = (command.point.y * screenHeight).coerceIn(1f, (screenHeight - 1).coerceAtLeast(1).toFloat())
                buildSinglePointGesture(x, y, 25L)
            }
            is TouchCommand.Swipe -> {
                val pts = command.stroke.points
                if (pts.size < 2) {
                    return InjectionResult(false, type, "Invalid swipe stroke")
                }
                val path = Path().apply {
                    moveTo(
                        (pts.first().x * screenWidth).coerceIn(1f, (screenWidth - 1).coerceAtLeast(1).toFloat()),
                        (pts.first().y * screenHeight).coerceIn(1f, (screenHeight - 1).coerceAtLeast(1).toFloat())
                    )
                    pts.drop(1).forEach { p ->
                        lineTo(
                            (p.x * screenWidth).coerceIn(1f, (screenWidth - 1).coerceAtLeast(1).toFloat()),
                            (p.y * screenHeight).coerceIn(1f, (screenHeight - 1).coerceAtLeast(1).toFloat())
                        )
                    }
                }
                GestureDescription.Builder()
                    .addStroke(
                        GestureDescription.StrokeDescription(
                            path,
                            0L,
                            command.stroke.durationMs.coerceIn(40L, 1200L)
                        )
                    )
                    .build()
            }
            else -> return InjectionResult(true, type)
        }

        if (!gestureInFlight.compareAndSet(false, true)) {
            return InjectionResult(true, type, "Gesture queued/skipped while previous completes")
        }

        val ok = try {
            suspendCancellableCoroutine<Boolean> { cont ->
                val dispatched = service.dispatchGesture(
                    gesture,
                    object : android.accessibilityservice.AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            gestureInFlight.set(false)
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            gestureInFlight.set(false)
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    null
                )
                if (!dispatched) {
                    gestureInFlight.set(false)
                    if (cont.isActive) cont.resume(false)
                }
            }
        } finally {
            gestureInFlight.set(false)
        }

        return InjectionResult(
            success = ok,
            backend = type,
            message = if (ok) "Gesture dispatched" else "Gesture cancelled or rejected by OS",
            supportsMultiTouch = false
        )
    }

    override suspend fun releaseAll(screenWidth: Int, screenHeight: Int) {
        gestureInFlight.set(false)
    }

    override fun shutdown() {
        gestureInFlight.set(false)
    }

    private fun buildSinglePointGesture(x: Float, y: Float, durationMs: Long): GestureDescription {
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 0.5f, y + 0.5f)
        }
        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
            .build()
    }
}
