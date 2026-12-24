package com.yegorkapomidorka.headswap.aaserver

/** What [ServerMenu] can see and do. Everything except [openSettings] and [back] is limited to Android Auto's front window. */
interface Screen {
    /** Id of the front window, or null if it is not Android Auto's. */
    val window: Int?

    /** Texts and descriptions in the front window. */
    fun texts(): List<String>

    /** Taps the item with this text or description; false if there is none. */
    fun tap(label: Label): Boolean

    /** Opens Android Auto's settings as a new page. */
    fun openSettings()
    fun back()
    fun now(): Long
    fun sleep(ms: Long)
}

/** An item's possible texts: the whole text has to match, because Android Auto has similar ones ("Head unit server running"). */
class Label(vararg texts: String?) {
    private val texts = texts.filterNotNull().toSet()

    fun matches(text: CharSequence?): Boolean = text != null && texts.any { it.contentEquals(text, ignoreCase = true) }

    override fun toString() = texts.joinToString(" / ")
}

class MenuLabels(val more: Label, val start: Label, val stop: Label)

/** The item was not on the screen in time. Nothing else is pressed after that. */
class MenuException(message: String) : Exception(message)

/** One visit to Android Auto's settings to switch the head unit server, the way a person would. */
class ServerMenu(private val screen: Screen, private val labels: MenuLabels) {
    private val deadline = screen.now() + LIMIT_MS

    /** A server that is on but does not answer is stopped first. False if nothing had to be pressed any more. */
    fun turnOn(stillWanted: () -> Boolean): Boolean {
        var on = openMenu()
        if (!stillWanted()) return closeMenu()
        while (on) {
            tap(labels.stop)
            screen.sleep(STOP_MS)
            on = openMenu()
        }
        tap(labels.start)
        leave()
        return true
    }

    /** False if the server was off already or if a new trip needs it. */
    fun turnOff(stillWanted: () -> Boolean): Boolean {
        if (!openMenu() || !stillWanted()) return closeMenu()
        tap(labels.stop)
        leave()
        return true
    }

    /** Opens the three-dots menu on a new page. True if the server is on, that is if the menu offers to stop it. */
    private fun openMenu(): Boolean {
        val old = screen.window
        screen.openSettings()
        // the old page still answers while it closes: a menu opened on it would vanish with it
        waitFor("settings page") { screen.window.let { it != null && it != old } }
        tap(labels.more)
        var tapped = screen.now()
        waitFor("${labels.start} or ${labels.stop}") {
            // a page that is still being drawn can lose the tap; an open menu has no such button
            if (screen.now() - tapped >= MENU_MS && screen.tap(labels.more)) tapped = screen.now()
            shows(labels.start) || shows(labels.stop)
        }
        return shows(labels.stop)
    }

    private fun closeMenu(): Boolean {
        screen.back()
        leave()
        return false
    }

    private fun leave() {
        screen.sleep(SETTLE_MS)
        if (screen.window != null) screen.back()
    }

    private fun tap(label: Label) = waitFor("$label") { screen.tap(label) }

    private fun shows(label: Label) = screen.texts().any(label::matches)

    private fun waitFor(what: String, condition: () -> Boolean) {
        while (!condition()) {
            if (screen.now() >= deadline) throw MenuException("no \"$what\", on the screen: ${screen.texts()}")
            screen.sleep(POLL_MS)
        }
    }

    companion object {
        /** For the whole visit. */
        const val LIMIT_MS = 15_000L

        /** The menu opens much faster than this. */
        const val MENU_MS = 2_000L

        /** Android Auto needs a moment before the menu offers Start again. */
        const val STOP_MS = 800L

        /** The menu closes and the settings page comes back to the front. */
        const val SETTLE_MS = 700L

        private const val POLL_MS = 150L
    }
}
