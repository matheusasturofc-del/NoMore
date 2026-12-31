package com.nomore.app

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.core.content.edit
import com.nomore.app.core.PasswordHash

/** Estado persistente do app. Também controla a senha e a pausa temporária da vigilância. */
object Settings {
    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    val hasPassword: Boolean get() = prefs.contains("password")

    /** Verdadeiro depois que a configuração termina; a partir daí tudo exige a senha. */
    var armed: Boolean
        get() = prefs.getBoolean("armed", false)
        set(value) = prefs.edit(commit = true) { putBoolean("armed", value) }

    var userBlocked: Set<String>
        get() = prefs.getStringSet("blocked", null).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet("blocked", value) }

    var userAllowed: Set<String>
        get() = prefs.getStringSet("allowed", null).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet("allowed", value) }

    var blockedCount: Long
        get() = prefs.getLong("count", 0)
        set(value) = prefs.edit { putLong("count", value) }

    fun setPassword(password: String) =
        prefs.edit(commit = true) { putString("password", PasswordHash.create(password)) }

    /** Milissegundos até poder tentar a senha de novo. */
    fun lockoutRemaining(): Long {
        val wait = PasswordHash.lockoutMillis(prefs.getInt("failures", 0))
        // Mudar o relógio para trás não prolonga a espera além do previsto.
        return (prefs.getLong("failedAt", 0) + wait - System.currentTimeMillis()).coerceIn(0, wait)
    }

    /** Lento de propósito (PBKDF2): chame fora da thread principal. */
    @Synchronized
    fun checkPassword(password: String): Boolean {
        if (lockoutRemaining() > 0) return false
        val ok = PasswordHash.verify(password, prefs.getString("password", null) ?: return false)
        prefs.edit(commit = true) {
            putInt("failures", if (ok) 0 else prefs.getInt("failures", 0) + 1)
            putLong("failedAt", System.currentTimeMillis())
        }
        return ok
    }

    @Volatile
    private var guardPausedUntil = 0L
    val guardPaused: Boolean get() = SystemClock.elapsedRealtime() < guardPausedUntil

    fun pauseGuard() {
        guardPausedUntil = SystemClock.elapsedRealtime() + GUARD_PAUSE_MS
    }

    const val GUARD_PAUSE_MS = 3 * 60_000L
}
