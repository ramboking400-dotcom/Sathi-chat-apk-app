package com.example.security

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import java.util.function.Consumer

/**
 * Applies FLAG_SECURE and registers Android 14+ screenshot / Android 15+ screen recording
 * detection callbacks where supported by the operating system.
 *
 * Platform Limitation Disclosure:
 * - FLAG_SECURE prevents standard screenshots and system screen recordings on non-rooted Android.
 * - No app can prevent an external camera from photographing the display or rooted OS hooks.
 */
@Composable
fun SecureScreenEffect(
    enabled: Boolean = true,
    onCaptureDetected: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? Activity ?: return

    DisposableEffect(activity, enabled) {
        if (enabled) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }

        var captureCallback: Any? = null
        var recordingCallback: Consumer<Int>? = null

        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                val cb = Activity.ScreenCaptureCallback {
                    onCaptureDetected("Screenshot capture detected by Android system")
                }
                activity.registerScreenCaptureCallback(activity.mainExecutor, cb)
                captureCallback = cb
            }
        }

        if (enabled && Build.VERSION.SDK_INT >= 35) {
            runCatching {
                val wm = activity.windowManager
                val cb = Consumer<Int> { state ->
                    // SCREEN_RECORDING_STATE_VISIBLE == 1
                    if (state == 1) {
                        onCaptureDetected("Screen recording session detected by Android 15")
                    }
                }
                val addMethod = wm.javaClass.getMethod(
                    "addScreenRecordingCallback",
                    java.util.concurrent.Executor::class.java,
                    Consumer::class.java
                )
                addMethod.invoke(wm, activity.mainExecutor, cb)
                recordingCallback = cb
            }
        }

        onDispose {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                (captureCallback as? Activity.ScreenCaptureCallback)?.let { cb ->
                    runCatching { activity.unregisterScreenCaptureCallback(cb) }
                }
            }
            if (Build.VERSION.SDK_INT >= 35) {
                recordingCallback?.let { cb ->
                    runCatching {
                        val wm = activity.windowManager
                        val removeMethod = wm.javaClass.getMethod(
                            "removeScreenRecordingCallback",
                            Consumer::class.java
                        )
                        removeMethod.invoke(wm, cb)
                    }
                }
            }
        }
    }
}
