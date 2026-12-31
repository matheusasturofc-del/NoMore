package com.nomore.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nomore.app.ui.NoMoreApp
import com.nomore.app.ui.NoMoreTheme

class MainActivity : ComponentActivity() {
    /** Muda a cada retorno ao app, para reler as permissões dadas nas telas do sistema. */
    private var resumes by mutableIntStateOf(0)
    private var unlocked by mutableStateOf(false)
    private var reason by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // O tema é sempre escuro, então os ícones do sistema precisam ser claros.
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        if (savedInstanceState == null) reason = intent.getStringExtra(EXTRA_REASON)
        setContent {
            NoMoreTheme {
                NoMoreApp(
                    resumes = resumes,
                    unlocked = unlocked,
                    onUnlockedChange = { unlocked = it },
                    reason = reason,
                    onReasonHandled = { reason = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        reason = intent.getStringExtra(EXTRA_REASON)
    }

    override fun onResume() {
        super.onResume()
        if (Settings.armed) BlockerVpnService.start(this)
        resumes++
    }

    /** Sair do app tranca de novo a área protegida. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) unlocked = false
    }

    companion object {
        const val EXTRA_REASON = "reason"
        const val REASON_GUARD = "guard"
        const val REASON_VPN_OFF = "vpn_off"
    }
}
