package com.nomore.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings as SystemSettings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.nomore.app.core.GuardPolicy

/**
 * Pede a senha quando se abre uma tela capaz de remover o NoMore, e religa a VPN se ela cair.
 * Só recebe eventos dos apps de Configurações, do desinstalador e dos diálogos de VPN.
 */
class GuardService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var policy: GuardPolicy
    private var lastReminder = 0L
    private var asking = false

    override fun onServiceConnected() {
        policy = GuardPolicy(
            getString(R.string.app_name),
            listOf(getString(R.string.guard_description), getString(R.string.admin_description)),
        )
        serviceInfo = serviceInfo.apply { packageNames = guardedPackages().toTypedArray() }
        handler.post(watchdog)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // Enquanto o pedido de senha abre, um novo "voltar" acabaria fechando o próprio pedido.
        if (asking) return
        if (dangerousScreenVisible()) {
            askForPassword()
        } else {
            // Parte do conteúdo só aparece depois do evento.
            handler.removeCallbacks(inspectLater)
            handler.postDelayed(inspectLater, 300)
        }
    }

    private val inspectLater = Runnable { if (dangerousScreenVisible()) askForPassword() }

    private fun askForPassword() {
        asking = true
        handler.removeCallbacks(inspectLater)
        performGlobalAction(GLOBAL_ACTION_BACK)
        openApp(MainActivity.REASON_GUARD)
        handler.postDelayed(confirmLeft, 800)
    }

    /**
     * Se "voltar" não bastou, sai para a tela inicial. Não é a primeira opção porque depois dela o
     * Android segura por 5 s a abertura de apps.
     */
    private val confirmLeft = Runnable {
        asking = false
        if (dangerousScreenVisible()) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            openApp(MainActivity.REASON_GUARD)
        }
    }

    private fun dangerousScreenVisible(): Boolean {
        if (!Settings.armed || Settings.guardPaused) return false
        val roots = windows.mapNotNull { it.root }.ifEmpty { listOfNotNull(rootInActiveWindow) }
        return roots.any { root ->
            val name = root.packageName?.toString()
            name != null && name in serviceInfo.packageNames &&
                policy.shouldBlock(name, textsOf(root), BlockerVpnService.running.value)
        }
    }

    private fun textsOf(root: AccessibilityNodeInfo): List<String> {
        val texts = mutableListOf<String>()
        val pending = ArrayDeque(listOf(root))
        var visited = 0
        while (pending.isNotEmpty() && visited++ < 600) {
            val node = pending.removeFirst()
            node.text?.let { texts += it.toString() }
            node.contentDescription?.let { texts += it.toString() }
            for (i in 0 until node.childCount) node.getChild(i)?.let(pending::add)
        }
        return texts
    }

    private val watchdog = object : Runnable {
        override fun run() {
            handler.postDelayed(this, 20_000)
            if (!Settings.armed || BlockerVpnService.running.value || Settings.guardPaused) return
            if (BlockerVpnService.start(this@GuardService)) return
            val now = SystemClock.elapsedRealtime()
            if (lastReminder == 0L || now - lastReminder > 120_000) {
                lastReminder = now
                openApp(MainActivity.REASON_VPN_OFF)
            }
        }
    }

    private fun openApp(reason: String) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(MainActivity.EXTRA_REASON, reason),
        )
    }

    /** Os fabricantes trocam os apps de sistema, então pergunta ao Android quem abre cada tela. */
    private fun guardedPackages(): Set<String> {
        val self = Uri.fromParts("package", packageName, null)
        val resolved = listOf(
            Intent(SystemSettings.ACTION_SETTINGS),
            Intent(SystemSettings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent(SystemSettings.ACTION_VPN_SETTINGS),
            Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, self),
            Intent(Intent.ACTION_DELETE, self),
        ).mapNotNull { it.resolveActivity(packageManager)?.packageName }
        return resolved.toSet() - "android" + setOf(
            "com.android.settings", "com.android.vpndialogs",
            "com.android.packageinstaller", "com.google.android.packageinstaller",
            "com.samsung.accessibility", "com.miui.securitycenter",
        )
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
