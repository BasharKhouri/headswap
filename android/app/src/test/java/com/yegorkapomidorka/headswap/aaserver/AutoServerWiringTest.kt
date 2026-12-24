package com.yegorkapomidorka.headswap.aaserver

import com.yegorkapomidorka.headswap.R
import com.yegorkapomidorka.headswap.aa.AaBridgeCore
import com.yegorkapomidorka.headswap.aa.AaConnector
import com.yegorkapomidorka.headswap.aa.AapCredentials
import com.yegorkapomidorka.headswap.aa.AapOptions
import com.yegorkapomidorka.headswap.aa.AapSession
import com.yegorkapomidorka.headswap.aa.FakeLink
import com.yegorkapomidorka.headswap.aa.ServerFailures
import com.yegorkapomidorka.headswap.ui.HomeLogic
import com.yegorkapomidorka.headswap.ui.Inputs
import com.yegorkapomidorka.headswap.ui.Phase
import com.yegorkapomidorka.headswap.ui.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyPairGenerator
import java.util.concurrent.atomic.AtomicInteger

/** The few lines in the original's files that call this package: the bridge's connector and the home screen. */
class AutoServerWiringTest {
    // the connection fails before any certificate is needed, so this runs without the real ones
    private val creds = AapCredentials("test", emptyArray(), KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private)
    private val link = FakeLink()
    private val asked = AtomicInteger()

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!condition()) {
            assertTrue(what, System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    private fun run(text: String?, socket: () -> Socket, endReason: (String) -> String = { it }, check: (AaConnector) -> Unit) {
        val core = AaBridgeCore({ _, _ -> }).also { it.attach(link) }
        val connector = AaConnector(
            core, creds, { _, _ -> },
            options = { AapOptions() },
            startServer = { asked.incrementAndGet(); text },
            retryMs = 20,
            failures = ServerFailures(),
            sessionFactory = { sink, options, log, end ->
                AapSession(creds, sink, options, log, socketFactory = socket, onEnd = { reason, flag -> end(endReason(reason), flag) })
            },
        )
        connector.start()
        try {
            check(connector)
        } finally {
            connector.stop()
        }
    }

    private val refused = { throw ConnectException("Connection refused") }

    @Test
    fun aRefusedConnectionStartsTheServerAndShowsItsText() = run("starting", refused) {
        waitFor("asked at every attempt") { asked.get() >= 3 }
        assertEquals(listOf(AaBridgeCore.TEXT_CONNECTING, "starting"), link.texts.toList())
    }

    @Test
    fun withoutAnAutomaticStartTheOriginalInstructionStays() = run(null, refused) {
        waitFor("asked at every attempt") { asked.get() >= 3 }
        assertEquals(listOf(AaBridgeCore.TEXT_CONNECTING, AaBridgeCore.TEXT_START_SERVER), link.texts.toList())
    }

    @Test
    fun aHungServerIsRestartedAndTriedAgainWithoutGrowingPauses() {
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { server ->
            Thread { runCatching { while (true) server.accept().close() } }.start()
            run("starting", { Socket(server.inetAddress, server.localPort) }, { AapSession.NO_VERSION_RESPONSE_REASON }) { connector ->
                waitFor("asked once two attempts got no answer") { asked.get() >= 3 }
                assertTrue("pauses do not grow: ${connector.bareEofs}", connector.bareEofs <= 1)
                assertTrue(link.texts.toString(), "starting" in link.texts)
            }
        }
    }

    private fun home(running: Boolean = false, status: String = "", serverRunning: Boolean? = null, ended: Boolean = false, hangs: Int = 0, auto: Boolean = true) =
        HomeLogic.compute(
            Inputs(
                running, status, protocolKnown = true, serverRunning, ended, graceLeftS = -1, graceTotalS = 8, usbAudio = true,
                refusedForMs = if (hangs == 0) 60_000 else 0, versionHangs = hangs, serverWorked = true, refusedFresh = true, autoServer = auto,
            ),
        )

    @Test
    fun theHomeScreenDoesNotAskForTheServerBeforeATrip() {
        for (state in listOf(home(), home(serverRunning = false), home(ended = true))) {
            assertEquals(UiText.res(R.string.home_title_ready), state.title)
            assertNull(state.primary)
        }
        assertEquals(UiText.res(R.string.home_title_off), home(serverRunning = false, auto = false).title)
    }

    @Test
    fun theHomeScreenShowsConnectingWhileTheServerStarts() {
        val waiting = "мост: жду сервер ГУ AA"
        for (state in listOf(home(true, waiting), home(true, waiting, hangs = 5), home(true, "мост: AA отключился", hangs = 5))) {
            assertEquals(Phase.WAITING, state.phase)
            assertEquals(UiText.res(R.string.home_title_connecting), state.title)
            assertEquals(UiText.res(R.string.home_sub_cable_ok), state.sub)
            assertNull(state.primary)
        }
        assertEquals(Phase.ERROR, home(true, waiting, auto = false).phase)
    }
}
