package com.yegorkapomidorka.headswap.aaserver

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.LocaleManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.yegorkapomidorka.headswap.AppLog
import java.util.concurrent.Executors

/**
 * Presses the head unit server item in Android Auto's menu: the server's component is not exported, so without root there is
 * no other way to switch it. The system switch for this service is the only switch for all of this.
 */
class ServerTapService : AccessibilityService(), HeadUnitServer.Phone {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val server get() = HeadUnitServer.of(this)
    private val unlocks = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = server.stopIfOwed()
    }

    override fun onCreate() {
        super.onCreate()
        // exported, because the system's lock screen is an app of its own; no other app may send this broadcast
        registerReceiver(unlocks, IntentFilter(Intent.ACTION_USER_PRESENT), Context.RECEIVER_EXPORTED)
    }

    override fun onServiceConnected() {
        AppLog.init(this)
        server.connect(this)
        log("service on")
    }

    override fun onDestroy() {
        unregisterReceiver(unlocks)
        server.connect(null)
        worker.shutdown()
        log("service off")
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override val unlocked: Boolean
        get() = getSystemService(PowerManager::class.java).isInteractive &&
            !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    override fun turnOn(stillWanted: () -> Boolean) = visit("start") { it.turnOn(stillWanted) }

    override fun turnOff(stillWanted: () -> Boolean, done: (Boolean) -> Unit) = visit("stop", done) { it.turnOff(stillWanted) }

    override fun later(ms: Long, action: () -> Unit) {
        main.postDelayed(action, ms)
    }

    private fun visit(name: String, done: (Boolean) -> Unit = {}, block: (ServerMenu) -> Boolean) = worker.execute {
        val began = SystemClock.elapsedRealtime()
        val pressed = runCatching { block(ServerMenu(AaScreen(), labels())) }
        val result = pressed.fold({ if (it) "pressed" else "not needed" }, { "failed, $it" })
        log("$name: $result, ${SystemClock.elapsedRealtime() - began} ms")
        done(pressed.isSuccess)
    }

    private fun log(line: String) = AppLog.i("AASERVER $line", ui = false)

    /**
     * The menu's texts from Android Auto itself, in the phone's language (this app can have its own on Android 13+).
     * The English ones remain if Google renames the resources.
     */
    private fun labels(): MenuLabels {
        val aa = if (Build.VERSION.SDK_INT >= 33) {
            val phoneLanguage = Configuration().apply { setLocales(getSystemService(LocaleManager::class.java).systemLocales) }
            createPackageContext(AA, 0).createConfigurationContext(phoneLanguage).resources
        } else {
            packageManager.getResourcesForApplication(AA)
        }
        return MenuLabels(
            more = Label(
                aa.text("abc_action_menu_overflow_description", AA),
                aa.text("action_menu_overflow_description", "android"),      // Samsung shows this one
                "More options",
            ),
            start = Label(aa.text("menu_action_developer_head_unit_network_server", AA), "Start head unit server"),
            stop = Label(aa.text("menu_action_developer_head_unit_network_server_stop", AA), "Stop head unit server"),
        )
    }

    @Suppress("DiscouragedApi")      // another app's resources can only be found by name
    private fun Resources.text(name: String, pkg: String): String? =
        getIdentifier(name, "string", pkg).takeIf { it != 0 }?.let(::getString)

    private inner class AaScreen : Screen {
        /** The front window can be any app's: the package limit in server_tap_service.xml applies to events only. */
        private val root: AccessibilityNodeInfo? get() = rootInActiveWindow?.takeIf { it.packageName == AA }

        override val window: Int? get() = root?.windowId

        override fun texts() = nodes().flatMap { listOfNotNull(it.text, it.contentDescription) }.map { it.toString() }.toList()

        override fun tap(label: Label): Boolean {
            val item = nodes().firstOrNull { label.matches(it.text) || label.matches(it.contentDescription) }
            // a menu item's text is not clickable itself, its row is
            return generateSequence(item) { it.parent }.firstOrNull { it.isClickable }
                ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
        }

        override fun openSettings() = startActivity(
            Intent().setComponent(ComponentName(AA, AA_SETTINGS))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )

        override fun back() {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }

        override fun now() = SystemClock.elapsedRealtime()

        override fun sleep(ms: Long) = Thread.sleep(ms)

        private fun nodes(): Sequence<AccessibilityNodeInfo> = sequence {
            val queue = ArrayDeque(listOfNotNull(root))
            while (queue.isNotEmpty()) {
                val node = queue.removeFirst()
                yield(node)
                for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
            }
        }
    }

    private companion object {
        const val AA = "com.google.android.projection.gearhead"
        const val AA_SETTINGS = "$AA.companion.settings.DefaultSettingsActivity"
    }
}
