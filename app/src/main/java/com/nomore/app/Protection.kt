package com.nomore.app

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.PowerManager
import android.os.UserManager
import android.provider.Settings as SystemSettings
import android.util.Log

/** Camadas que impedem a remoção do app: administrador, acessibilidade e, opcionalmente, dono do aparelho. */
object Protection {
    private const val TAG = "Protection"

    fun admin(context: Context) = ComponentName(context, AdminReceiver::class.java)
    private fun policies(context: Context) = context.getSystemService(DevicePolicyManager::class.java)

    fun isAdmin(context: Context) = policies(context).isAdminActive(admin(context))
    fun isDeviceOwner(context: Context) = policies(context).isDeviceOwnerApp(context.packageName)

    fun isGuardEnabled(context: Context): Boolean {
        val own = ComponentName(context, GuardService::class.java)
        return SystemSettings.Secure
            .getString(context.contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == own }
    }

    fun ignoresBattery(context: Context) =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /** Um DNS particular fixo é usado pelo Android no lugar do DNS da VPN. */
    fun privateDnsHost(context: Context): String? {
        if (Build.VERSION.SDK_INT < 28) return null
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        return connectivity.getLinkProperties(connectivity.activeNetwork)?.privateDnsServerName
    }

    fun arm(context: Context) {
        Settings.armed = true
        applyOwnerPolicies(context)
    }

    /** Só tem efeito no modo "dono do aparelho", ativado por adb (veja o README). */
    fun applyOwnerPolicies(context: Context) {
        if (!Settings.armed || !isDeviceOwner(context)) return
        val policies = policies(context)
        val admin = admin(context)
        attempt("desinstalação") { policies.setUninstallBlocked(admin, context.packageName, true) }
        attempt("modo de segurança") { policies.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT) }
        attempt("VPN sempre ativa") { policies.setAlwaysOnVpnPackage(admin, context.packageName, false) }
        if (Build.VERSION.SDK_INT >= 29) attempt("DNS particular") {
            policies.setGlobalPrivateDnsModeOpportunistic(admin)
            policies.addUserRestriction(admin, UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
        }
        if (Build.VERSION.SDK_INT >= 30) attempt("forçar parada") {
            policies.setUserControlDisabledPackages(admin, listOf(context.packageName))
        }
    }

    /** Desfaz tudo. Só deve ser chamado depois de conferir a senha. */
    fun disarm(context: Context) {
        Settings.pauseGuard()
        Settings.armed = false
        val policies = policies(context)
        val admin = admin(context)
        if (isDeviceOwner(context)) {
            attempt("desinstalação") { policies.setUninstallBlocked(admin, context.packageName, false) }
            attempt("modo de segurança") { policies.clearUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT) }
            attempt("VPN sempre ativa") { policies.setAlwaysOnVpnPackage(admin, null, false) }
            if (Build.VERSION.SDK_INT >= 29) attempt("DNS particular") {
                policies.clearUserRestriction(admin, UserManager.DISALLOW_CONFIG_PRIVATE_DNS)
            }
            if (Build.VERSION.SDK_INT >= 30) attempt("forçar parada") {
                policies.setUserControlDisabledPackages(admin, emptyList())
            }
            @Suppress("DEPRECATION")
            attempt("dono do aparelho") { policies.clearDeviceOwnerApp(context.packageName) }
        }
        if (isAdmin(context)) policies.removeActiveAdmin(admin)
        BlockerVpnService.stop(context)
    }

    private fun attempt(what: String, action: () -> Unit) {
        try {
            action()
        } catch (e: SecurityException) {
            Log.w(TAG, "Política recusada: $what", e)
        } catch (e: UnsupportedOperationException) {
            Log.w(TAG, "Política não suportada: $what", e)
        } catch (e: PackageManager.NameNotFoundException) {
            Log.w(TAG, "Política não aplicada: $what", e)
        }
    }
}
