package com.cinehub.exoplayer

import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback

/**
 * Platform-level navigation policy shared by the native Mobile and TV shells.
 *
 * Screen navigation remains owned by the active Tauri session; this hook only
 * translates the Android Back action into the existing session contract.
 */
internal object ComposePlatformHooks {
    internal enum class BackAction {
        NAVIGATE_BACK,
        EXIT_SESSION,
        FINISH_ACTIVITY
    }

    internal fun isForegroundEligible(
        isResumed: Boolean,
        isFinishing: Boolean,
        isDestroyed: Boolean
    ): Boolean = isResumed && !isFinishing && !isDestroyed

    internal fun resolveBackAction(sessionId: String?, screen: String): BackAction =
        when {
            sessionId == null -> BackAction.FINISH_ACTIVITY
            screen != "home" -> BackAction.NAVIGATE_BACK
            else -> BackAction.EXIT_SESSION
        }

    fun installBackHandler(
        activity: ComponentActivity,
        sessionId: () -> String?,
        screen: () -> String,
        emit: (String, String, Map<String, String>) -> Boolean
    ) {
        activity.onBackPressedDispatcher.addCallback(
            activity,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val activeSession = sessionId()
                    when (resolveBackAction(activeSession, screen())) {
                        BackAction.NAVIGATE_BACK -> {
                            activeSession?.let {
                                emit(it, "navigate", mapOf("route" to "back"))
                            }
                        }
                        BackAction.EXIT_SESSION -> {
                            activeSession?.let { emit(it, "exit", emptyMap()) }
                            // The hidden Tauri WebView is the runtime below this shell.
                            // Finishing only this Activity would reveal its legacy UI.
                            activity.finishAffinity()
                        }
                        BackAction.FINISH_ACTIVITY -> activity.finish()
                    }
                }
            }
        )
    }
}
