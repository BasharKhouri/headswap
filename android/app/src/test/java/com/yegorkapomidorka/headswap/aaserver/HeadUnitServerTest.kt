package com.yegorkapomidorka.headswap.aaserver

import com.yegorkapomidorka.headswap.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadUnitServerTest {
    private inner class FakePhone : HeadUnitServer.Phone {
        override var unlocked = true
        val visits = mutableListOf<String>()
        val timers = mutableListOf<Pair<Long, () -> Unit>>()
        var stopStillWanted = { false }
        var stopDone: (Boolean) -> Unit = {}

        override fun turnOn(stillWanted: () -> Boolean) {
            visits += "start"
        }

        override fun turnOff(stillWanted: () -> Boolean, done: (Boolean) -> Unit) {
            visits += "stop"
            stopStillWanted = stillWanted
            stopDone = done
        }

        override fun later(ms: Long, action: () -> Unit) {
            timers += now + ms to action
        }
    }

    private class FakeMemory(override var stopOwed: Boolean = false) : HeadUnitServer.Memory

    private var now = 0L
    private val phone = FakePhone()
    private val memory = FakeMemory()
    private val server = HeadUnitServer(memory, clock = { now }, serverDown = { true })

    /** Moves the clock and lets the timers fire that are due. */
    private fun pass(ms: Long) {
        now += ms
        val due = phone.timers.filter { it.first <= now }
        phone.timers -= due.toSet()
        due.forEach { it.second() }
    }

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

    @Test
    fun stopsFiveMinutesAfterTheTrip() {
        server.connect(phone)
        server.tripStarted("trip")
        pass(3_600_000)
        server.stopIfOwed()
        assertEquals("not during a trip", emptyList<String>(), phone.visits)
        server.tripEnded("trip")
        pass(HeadUnitServer.KEEP_MS - 1)
        assertEquals(emptyList<String>(), phone.visits)
        pass(1)
        assertEquals(listOf("stop"), phone.visits)
        assertTrue(phone.stopStillWanted())
        phone.stopDone(true)
        server.stopIfOwed()
        assertEquals("once", listOf("stop"), phone.visits)
    }

    @Test
    fun aLockedPhoneStopsAtTheNextUnlock() {
        server.connect(phone)
        server.tripStarted("trip")
        server.tripEnded("trip")
        phone.unlocked = false
        pass(HeadUnitServer.KEEP_MS)
        assertEquals(emptyList<String>(), phone.visits)
        phone.unlocked = true
        server.stopIfOwed()
        assertEquals(listOf("stop"), phone.visits)
    }

    @Test
    fun anUnlockBeforeTheFiveMinutesDoesNotStopEarly() {
        server.connect(phone)
        server.tripStarted("trip")
        server.tripEnded("trip")
        pass(60_000)
        server.stopIfOwed()
        pass(60_000)
        assertEquals(emptyList<String>(), phone.visits)
        pass(180_000)
        assertEquals("both timers fire, one stop", listOf("stop"), phone.visits)
    }

    @Test
    fun anInterruptedStopIsRepeatedAtTheNextUnlock() {
        server.connect(phone)
        server.tripStarted("trip")
        server.tripEnded("trip")
        pass(HeadUnitServer.KEEP_MS)
        phone.stopDone(false)
        server.stopIfOwed()
        assertEquals(listOf("stop", "stop"), phone.visits)
    }

    @Test
    fun aNewTripKeepsTheServer() {
        server.connect(phone)
        server.tripStarted("first")
        server.tripEnded("first")
        pass(HeadUnitServer.KEEP_MS - 1)
        server.tripStarted("second")
        pass(1)
        assertEquals(emptyList<String>(), phone.visits)
        server.tripEnded("second")
        pass(HeadUnitServer.KEEP_MS)
        assertEquals(listOf("stop"), phone.visits)
        server.tripStarted("third")
        assertFalse("a stop that is already under way finds out", phone.stopStillWanted())
    }

    @Test
    fun theLateEndOfAnOlderTripIsIgnored() {
        server.connect(phone)
        server.tripStarted("first")
        server.tripStarted("second")
        server.tripEnded("first")
        pass(HeadUnitServer.KEEP_MS)
        server.stopIfOwed()
        assertEquals(emptyList<String>(), phone.visits)
    }

    @Test
    fun aStopIsStillOwedAfterTheProcessWasKilled() {
        server.tripStarted("trip")      // also without the service
        assertTrue(memory.stopOwed)
        val restarted = HeadUnitServer(memory, clock = { now }, serverDown = { true })
        restarted.stopIfOwed()
        assertTrue("waits for the service", memory.stopOwed)
        restarted.connect(phone)
        restarted.stopIfOwed()
        assertEquals(listOf("stop"), phone.visits)
        assertFalse(memory.stopOwed)
    }

    @Test
    fun aStopThatKeepsFailingIsLeftUntilTheNextTrip() {
        server.connect(phone)
        repeat(2) {
            phone.visits.clear()
            server.tripStarted("trip")
            server.tripEnded("trip")
            pass(HeadUnitServer.KEEP_MS)
            repeat(10) {
                phone.stopDone(false)
                server.stopIfOwed()
            }
            assertEquals(List(HeadUnitServer.STOP_TRIES) { "stop" }, phone.visits)
        }
    }

    @Test
    fun startsAndStopsOfEarlierTripsAreNoFailedTries() {
        server.connect(phone)
        server.tripStarted("first")
        server.start()
        server.tripEnded("first")
        pass(HeadUnitServer.KEEP_MS)
        pass(5_000)
        server.tripStarted("second")
        server.start()
        pass(HeadUnitServer.START_MS)
        server.start()
        assertEquals(listOf("start", "stop", "start", "start"), phone.visits)
        pass(HeadUnitServer.START_MS)
        assertNull("two tries in this trip", server.start())
    }

    @Test
    fun aNewTripWaitsForAStartThatIsStillRunning() {
        server.connect(phone)
        server.tripStarted("first")
        server.start()
        server.tripEnded("first")
        pass(HeadUnitServer.START_MS - 1)
        server.tripStarted("second")
        assertEquals(R.string.aa_ph_connecting, server.start())
        assertEquals(listOf("start"), phone.visits)
    }
}
