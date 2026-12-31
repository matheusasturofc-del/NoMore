package com.nomore.app

import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) = Protection.applyOwnerPolicies(context)

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        context.getString(R.string.admin_disable_warning)
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!Settings.armed) return
        Protection.applyOwnerPolicies(context)
        if (!BlockerVpnService.start(context)) BlockerVpnService.notifyInactive(context)
    }
}
