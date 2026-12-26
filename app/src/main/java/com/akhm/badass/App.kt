package com.akhm.badass

import android.app.Application

class App : Application() {
    override fun onCreate() {
        if (getProcessName() == packageName) {
            Wiper.wipe(this)
        }
        super.onCreate()
    }
}
