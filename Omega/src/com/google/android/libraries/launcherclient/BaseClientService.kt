/*
 * This file is part of Neo Launcher
 * Copyright (c) 2023   Neo Launcher Team
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.google.android.libraries.launcherclient

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import com.neoapps.neolauncher.preferences.NeoPrefs

open class BaseClientService(val context: Context, flags: Int) : ServiceConnection {
    private var isConnected = false
    private val mFlags = flags
    val prefs = NeoPrefs.getInstance()
    private var isEnabled = false
    // Pixel Bridge returns IBridge, not ILauncherOverlay. Always bind through
    // LauncherClientBridge so the handshake is performed when needed.
    private val mBridge: ServiceConnection = LauncherClientBridge(this, mFlags)

    // Reconnect backoff: when the bridge / overlay process keeps dying (lmkd kills it under
    // memory pressure, then every return to the home screen would cold-start it again) stop
    // restarting it automatically for a while. User initiated connects bypass this.
    private val deathTimes = ArrayDeque<Long>()
    private var backoffUntil = 0L

    fun isBound(): Boolean = isConnected

    /** True while automatic (non forced) reconnects are suppressed. */
    fun isBackedOff(): Boolean = SystemClock.elapsedRealtime() < backoffUntil

    @JvmOverloads
    fun connect(force: Boolean = true): Boolean {
        if (!isConnected) {
            if (!force && isBackedOff()) {
                Log.i(TAG, "connect skipped, backing off for " +
                        (backoffUntil - SystemClock.elapsedRealtime()) + "ms")
                return false
            }
            try {
                isEnabled = prefs.feedProvider.getValue()
                val provider = prefs.feedProvider.getStringValue()
                if (isEnabled && provider.isNotBlank()) {
                    isConnected = context.bindService(
                        LauncherClient.getIntent(context, true),
                        mBridge,
                        mFlags
                    )
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Unable to connect to overlay service", e)
            }
        }
        return isConnected
    }

    fun disconnect() {
        if (isConnected) {
            context.unbindService(mBridge)
            isConnected = false
        }
    }

    /** Called (main thread) whenever the bound bridge / overlay process went away. */
    fun onBridgeLost() {
        val now = SystemClock.elapsedRealtime()
        deathTimes.addLast(now)
        while (deathTimes.isNotEmpty() && now - deathTimes.first() > DEATH_WINDOW_MS) {
            deathTimes.removeFirst()
        }
        val n = deathTimes.size
        if (n >= DEATHS_BEFORE_BACKOFF) {
            val shift = (n - DEATHS_BEFORE_BACKOFF).coerceAtMost(4)
            val backoff = (BASE_BACKOFF_MS shl shift).coerceAtMost(MAX_BACKOFF_MS)
            backoffUntil = now + backoff
            Log.w(TAG, "bridge died $n times within ${DEATH_WINDOW_MS / 1000}s, " +
                    "no automatic reconnect for ${backoff}ms")
        }
    }

    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {}

    override fun onServiceDisconnected(name: ComponentName?) {}

    companion object {
        private const val TAG = "LauncherClient"
        private const val DEATH_WINDOW_MS = 120_000L
        private const val DEATHS_BEFORE_BACKOFF = 2
        private const val BASE_BACKOFF_MS = 10_000L
        private const val MAX_BACKOFF_MS = 60_000L
    }
}
