package com.nomore.app

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        Blocklist.init(this)
        MaintenanceJob.schedule(this)
    }
}
