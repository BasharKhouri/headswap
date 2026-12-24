package com.yegorkapomidorka.headswap.aaserver

import android.os.SystemClock
import com.yegorkapomidorka.headswap.R
import com.yegorkapomidorka.headswap.aa.AaState

/**
 * Decides when Android Auto's head unit server is switched on, see docs/FORK.md.
 * The only signal is a failed connection of the bridge, so it works the same over cable, Wi-Fi and boxes.
 */
class HeadUnitServer(
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    private val serverDown: () -> Boolean = { AaState.serverFailures.needsStart() },
) {
    /** The part that needs Android; [ServerTapService] while the accessibility switch is on. */
    interface Phone {
        /** Screen on and not locked: only then can the menu be used. */
        val unlocked: Boolean

        /** Presses Start in the background. [stillWanted] is asked once, right before the first press. */
        fun turnOn(stillWanted: () -> Boolean)
    }

    private var phone: Phone? = null
    private var lastStart = LONG_AGO
    private var startBeforeLast = LONG_AGO

    private val starting get() = clock() - lastStart < START_MS

    /** False when the accessibility switch is off, or after two starts within [GIVE_UP_MS]: then the person has to do it. */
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

    companion object {
        val shared = HeadUnitServer()

        /** Time for one start: the presses and the next attempts of the bridge. */
        const val START_MS = 25_000L

        /** No third start within this time: two that did not help are enough visits to Android Auto's settings. */
        const val GIVE_UP_MS = 600_000L

        private const val LONG_AGO = -GIVE_UP_MS
    }
}
