package com.yegorkapomidorka.headswap.aaserver

import android.content.Context
import android.os.SystemClock
import com.yegorkapomidorka.headswap.R
import com.yegorkapomidorka.headswap.aa.AaState

/**
 * Decides when Android Auto's head unit server is switched on and off, see docs/FORK.md.
 * The only signal to start it is a failed connection of the bridge, so it works the same over cable, Wi-Fi and boxes.
 */
class HeadUnitServer(
    private val memory: Memory,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    private val serverDown: () -> Boolean = { AaState.serverFailures.needsStart() },
) {
    /** Survives the end of the process. */
    interface Memory {
        /** A trip has begun and the server was not switched off since. */
        var stopOwed: Boolean
    }

    /** The part that needs Android; [ServerTapService] while the accessibility switch is on. */
    interface Phone {
        /** Screen on and not locked: only then can the menu be used. */
        val unlocked: Boolean

        /** Presses Start in the background. [stillWanted] is asked once, right before the first press. */
        fun turnOn(stillWanted: () -> Boolean)

        /** The same for Stop. [done] is told whether the visit worked, also if there was nothing to press. */
        fun turnOff(stillWanted: () -> Boolean, done: (Boolean) -> Unit)
        fun later(ms: Long, action: () -> Unit)
    }

    private var phone: Phone? = null
    private var lastStart = LONG_AGO
    private var startBeforeLast = LONG_AGO
    private var trip: Any? = null
    private var tripEndedAt = LONG_AGO
    private var failedStops = 0

    private val starting get() = clock() - lastStart < START_MS

    /** False when the accessibility switch is off, or after two starts of one trip within [GIVE_UP_MS]: then the person has to do it. */
    val willStart: Boolean
        @Synchronized get() = phone != null && (starting || clock() - startBeforeLast >= GIVE_UP_MS)

    @Synchronized
    fun connect(phone: Phone?) {
        this.phone = phone
    }

    /** The bridge found the server down. Returns the text for the car's screen, or null for the original manual instruction. */
    @Synchronized
    fun start(): Int? {
        val phone = phone
        if (phone == null || !willStart) return null
        if (starting) return R.string.aa_ph_connecting
        if (!phone.unlocked) return R.string.aaserver_unlock
        startBeforeLast = lastStart
        lastStart = clock()
        phone.turnOn(serverDown)
        return R.string.aa_ph_connecting
    }

    /** [trip] is the bridge's host: it lives from the car's connection until Android Auto is closed. */
    @Synchronized
    fun tripStarted(trip: Any) {
        this.trip = trip
        memory.stopOwed = true
        failedStops = 0
        // starts of earlier trips are no failed tries of this one; one that is still running remains known
        startBeforeLast = LONG_AGO
        if (!starting) lastStart = LONG_AGO
    }

    /** The end of an older trip, reported after the next one has begun, is ignored. */
    @Synchronized
    fun tripEnded(trip: Any?) {
        if (trip !== this.trip) return
        this.trip = null
        tripEndedAt = clock()
        stopIfOwed()
    }

    /** Also called at every unlock, because the menu cannot be used before that. */
    @Synchronized
    fun stopIfOwed() {
        val phone = phone ?: return
        if (!memory.stopOwed || trip != null) return
        val wait = tripEndedAt + KEEP_MS - clock()
        if (wait > 0) return phone.later(wait, ::stopIfOwed)
        if (!phone.unlocked) return
        memory.stopOwed = false
        phone.turnOff(::noTrip, ::stopEnded)
    }

    @Synchronized
    private fun noTrip() = trip == null

    /** Somebody was using the phone, or it was locked half-way: the next unlock tries again. */
    @Synchronized
    private fun stopEnded(worked: Boolean) {
        if (!worked && ++failedStops < STOP_TRIES) memory.stopOwed = true
    }

    private class Saved(context: Context) : Memory {
        private val prefs = context.applicationContext.getSharedPreferences("aaserver", Context.MODE_PRIVATE)
        override var stopOwed: Boolean
            get() = prefs.getBoolean("stopOwed", false)
            set(value) = prefs.edit().putBoolean("stopOwed", value).apply()
    }

    companion object {
        private var shared: HeadUnitServer? = null

        @Synchronized
        fun of(context: Context) = shared ?: HeadUnitServer(Saved(context)).also { shared = it }

        /** Time for one start: the presses and the next attempts of the bridge. */
        const val START_MS = 25_000L

        /** No third start within this time: two that did not help are enough visits to Android Auto's settings. */
        const val GIVE_UP_MS = 600_000L

        /** The server stays on this long after a trip, for a short stop on the way. */
        const val KEEP_MS = 300_000L

        /** Per trip. */
        const val STOP_TRIES = 3

        private const val LONG_AGO = -GIVE_UP_MS
    }
}
