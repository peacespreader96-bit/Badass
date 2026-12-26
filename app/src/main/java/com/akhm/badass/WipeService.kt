package com.akhm.badass

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.Process

class WipeService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onTaskRemoved(rootIntent: Intent?) {
        Wiper.wipe(applicationContext)
        stopSelf()
        Process.killProcess(Process.myPid())
    }
}
