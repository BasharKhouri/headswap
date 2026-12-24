package com.yegorkapomidorka.headswap.aaserver

import com.yegorkapomidorka.headswap.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadUnitServerTest {
    private class FakePhone : HeadUnitServer.Phone {
        override var unlocked = true
        val visits = mutableListOf<String>()

        override fun turnOn(stillWanted: () -> Boolean) {
            visits += "start"
        }
    }

    private var now = 0L
    private val phone = FakePhone()
    private val server = HeadUnitServer(clock = { now }, serverDown = { true })

    @Test
    fun withoutTheServiceThePersonHasToStartIt() {
        assertFalse(server.willStart)
        assertNull(server.start())
        server.connect(phone)
        assertTrue(server.willStart)
        server.connect(null)
        assertNull(server.start())
    }

    @Test
    fun oneStartCoversTheNextAttemptsOfTheBridge() {
        server.connect(phone)
        repeat(8) {
            assertEquals(R.string.aa_ph_connecting, server.start())
            now += 3_000
        }
        assertEquals(1, phone.visits.size)
    }

    @Test
    fun aLockedPhoneAsksToBeUnlockedAndIsNotCountedAsATry() {
        server.connect(phone)
        phone.unlocked = false
        repeat(100) {
            assertEquals(R.string.aaserver_unlock, server.start())
            now += 3_000
        }
        assertEquals(0, phone.visits.size)
        phone.unlocked = true
        assertEquals(R.string.aa_ph_connecting, server.start())
        assertEquals(1, phone.visits.size)
    }

    @Test
    fun givesUpAfterTwoStartsAndTriesAgainTenMinutesAfterTheFirst() {
        server.connect(phone)
        server.start()
        now = HeadUnitServer.START_MS
        server.start()
        assertEquals(2, phone.visits.size)
        now = 2 * HeadUnitServer.START_MS - 1
        assertEquals("the second start is still running", R.string.aa_ph_connecting, server.start())
        now = 2 * HeadUnitServer.START_MS
        assertFalse(server.willStart)
        assertNull(server.start())
        now = HeadUnitServer.GIVE_UP_MS
        assertEquals(R.string.aa_ph_connecting, server.start())
        assertEquals(3, phone.visits.size)
    }
}
