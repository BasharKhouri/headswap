package com.yegorkapomidorka.headswap.aaserver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerMenuTest {
    private val labels = MenuLabels(more = Label("More options"), start = Label("Start head unit server"), stop = Label("Stop head unit server"))

    /** Android Auto with its settings page and menu. Presses on a page that is already closing are lost, as on a phone. */
    private inner class FakeAndroidAuto(var serverOn: Boolean = false) : Screen {
        private var time = 0L
        private var pages = 0
        private var opensAt = Long.MAX_VALUE
        private var menu: String? = null
        private var page: Int? = null
        private var staleStopMenus = 0
        private var lostTaps = 0
        val pressed = mutableListOf<String>()

        /** The page closes by itself after an item was pressed. */
        var closesItself = false
        var hasMenuItem = true
        var opens = true

        fun alreadyOpen() = apply { page = ++pages }
        fun showsStopAgain(times: Int) = apply { staleStopMenus = times }

        fun losesTheFirstTap() = apply { lostTaps = 1 }

        private fun settle() {
            if (time >= opensAt) {
                opensAt = Long.MAX_VALUE
                page = ++pages
                menu = null
            }
        }

        override val window: Int? get() {
            settle()
            return page?.let { if (menu != null) it * 100 else it }
        }

        override fun texts(): List<String> {
            settle()
            return when {
                page == null -> emptyList()
                menu != null -> listOfNotNull("Developer settings", menu.takeIf { hasMenuItem })
                else -> listOf("Settings", "Head unit server running", "More options")
            }
        }

        override fun tap(label: Label): Boolean {
            val text = texts().firstOrNull(label::matches) ?: return false
            pressed += text
            val closing = opensAt != Long.MAX_VALUE
            when (text) {
                "More options" -> if (lostTaps > 0) lostTaps-- else menu = if (serverOn || staleStopMenus > 0) "Stop head unit server" else "Start head unit server"
                else -> {
                    if (!closing) {
                        if (text.startsWith("Stop") && !serverOn) staleStopMenus--
                        serverOn = text.startsWith("Start")
                    }
                    menu = null
                    if (closesItself) page = null
                }
            }
            return true
        }

        override fun openSettings() {
            if (opens) opensAt = time + 400
        }

        override fun back() {
            settle()
            pressed += "back"
            if (menu != null) menu = null else page = null
        }

        override fun now() = time

        override fun sleep(ms: Long) {
            time += ms
        }
    }

    private fun FakeAndroidAuto.turnOn(wanted: Boolean = true) = ServerMenu(this, labels).turnOn { wanted }
    private fun FakeAndroidAuto.turnOff(wanted: Boolean = true) = ServerMenu(this, labels).turnOff { wanted }

    @Test
    fun startsAServerThatIsOffAndLeaves() {
        val aa = FakeAndroidAuto()
        assertTrue(aa.turnOn())
        assertTrue(aa.serverOn)
        assertEquals(listOf("More options", "Start head unit server", "back"), aa.pressed)
        assertNull(aa.window)
    }

    @Test
    fun tapsTheThreeDotsAgainWhenNoMenuOpened() {
        val aa = FakeAndroidAuto().losesTheFirstTap()
        aa.turnOn()
        assertTrue(aa.serverOn)
        assertEquals(listOf("More options", "More options", "Start head unit server", "back"), aa.pressed)
    }

    @Test
    fun restartsAServerThatHangs() {
        val aa = FakeAndroidAuto(serverOn = true)
        aa.turnOn()
        assertTrue(aa.serverOn)
        assertEquals(
            listOf("More options", "Stop head unit server", "More options", "Start head unit server", "back"), aa.pressed,
        )
    }

    @Test
    fun waitsForTheNewPageWhenAnOldOneStillAnswers() {
        val aa = FakeAndroidAuto().alreadyOpen()
        aa.turnOn()
        assertTrue(aa.serverOn)
        assertEquals("the menu is opened once, on the new page", 1, aa.pressed.count { it == "More options" })
    }

    @Test
    fun stopsAgainWhenTheMenuStillOffersIt() {
        val aa = FakeAndroidAuto(serverOn = true).showsStopAgain(1)
        aa.turnOn()
        assertTrue(aa.serverOn)
        assertEquals(2, aa.pressed.count { it.startsWith("Stop") })
    }

    @Test
    fun doesNotPressBackWhenAndroidAutoClosedItsPage() {
        val aa = FakeAndroidAuto().apply { closesItself = true }
        aa.turnOn()
        assertTrue(aa.serverOn)
        assertFalse(aa.pressed.contains("back"))
    }

    @Test
    fun changesNothingWhenTheServerIsNoLongerNeeded() {
        for (on in listOf(false, true)) {
            val aa = FakeAndroidAuto(serverOn = on)
            assertFalse(aa.turnOn(wanted = false))
            assertEquals(on, aa.serverOn)
            assertEquals("closes the menu, then the page", listOf("More options", "back", "back"), aa.pressed)
            assertNull(aa.window)
        }
    }

    @Test
    fun stopsAServerThatIsOnAndLeaves() {
        val aa = FakeAndroidAuto(serverOn = true)
        assertTrue(aa.turnOff())
        assertFalse(aa.serverOn)
        assertEquals(listOf("More options", "Stop head unit server", "back"), aa.pressed)
        assertNull(aa.window)
    }

    @Test
    fun doesNotStopWhenItIsOffAlreadyOrATripHasBegun() {
        for ((on, wanted) in listOf(false to true, true to false)) {
            val aa = FakeAndroidAuto(serverOn = on)
            assertFalse(aa.turnOff(wanted))
            assertEquals(on, aa.serverOn)
            assertEquals(listOf("More options", "back", "back"), aa.pressed)
        }
    }

    @Test
    fun pressesNothingWhenTheItemIsMissing() {
        val aa = FakeAndroidAuto().apply { hasMenuItem = false }
        val e = assertThrows(MenuException::class.java) { aa.turnOn() }
        assertEquals(listOf("More options"), aa.pressed)
        assertTrue(e.message, e.message!!.contains("Start head unit server") && e.message!!.contains("Developer settings"))
        assertTrue(aa.now() in ServerMenu.LIMIT_MS..ServerMenu.LIMIT_MS + 1_000)
    }

    @Test
    fun pressesNothingWhenThePageDoesNotOpen() {
        val aa = FakeAndroidAuto().alreadyOpen().apply { opens = false }
        assertThrows(MenuException::class.java) { aa.turnOn() }
        assertEquals(emptyList<String>(), aa.pressed)
    }

    @Test
    fun labelsMatchTheWholeTextOnly() {
        val start = Label("Start head unit server", null)
        assertTrue(start.matches("start head unit server"))
        assertFalse(start.matches("Start head unit server now"))
        assertFalse(start.matches("Head unit server running"))
        assertFalse(start.matches(null))
    }
}
