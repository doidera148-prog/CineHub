package com.cinehub.exoplayer

import android.content.Context
import android.os.Looper
import androidx.annotation.MainThread

/**
 * Owns the one native Compose playback session.
 *
 * Player creation and release stay on Android's main thread. Replacing an item always releases the
 * previous player before allocating another decoder, surface or allocator.
 */
internal object Media3PlayerSessionOwner {
    private var activeSession: Media3PlayerSession? = null

    @MainThread
    fun replaceWithProxyPlayback(context: Context): Media3PlayerSession {
        checkMainThread()
        activeSession?.release()
        activeSession = null

        return Media3PlayerSession.createForNativeProxy(context).also { session ->
            activeSession = session
        }
    }

    @MainThread
    fun release(session: Media3PlayerSession) {
        checkMainThread()
        if (activeSession === session) {
            activeSession = null
        }
        session.release()
    }

    @MainThread
    fun releaseActive() {
        checkMainThread()
        activeSession?.release()
        activeSession = null
    }

    private fun checkMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "Sessões Media3 devem ser criadas e encerradas na thread principal."
        }
    }
}
