package com.akhm.badass

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import java.io.File

class RestartActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (savedInstanceState != null) {
            finish()
            return
        }

        val mainPid = intent.getIntExtra(EXTRA_MAIN_PID, -1)
        if (mainPid > 0 && mainPid != Process.myPid()) {
            Process.killProcess(mainPid)
        }

        val deadline = System.currentTimeMillis() + MAX_WAIT_MS
        val poll = object : Runnable {
            override fun run() {
                if (mainPid > 0 && isProcessAlive(mainPid) && System.currentTimeMillis() < deadline) {
                    Process.killProcess(mainPid)
                    handler.postDelayed(this, POLL_INTERVAL_MS)
                } else {
                    handler.postDelayed({ relaunch() }, SETTLE_DELAY_MS)
                }
            }
        }
        handler.post(poll)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun isProcessAlive(pid: Int): Boolean {
        val statusFile = File("/proc/$pid/status")
        if (!statusFile.exists()) return false
        return try {
            val stateLine = statusFile.useLines { lines ->
                lines.firstOrNull { it.startsWith("State:") }
            }
            stateLine == null || !stateLine.contains("\tZ")
        } catch (_: Throwable) {
            false
        }
    }

    private fun relaunch() {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
        }
        startActivity(launchIntent)
        finish()
        Process.killProcess(Process.myPid())
    }

    companion object {
        private const val EXTRA_MAIN_PID = "extra_main_pid"
        private const val POLL_INTERVAL_MS = 15L
        private const val SETTLE_DELAY_MS = 50L
        private const val MAX_WAIT_MS = 1_000L

        fun launch(context: Context) {
            val intent = Intent(context, RestartActivity::class.java).apply {
                putExtra(EXTRA_MAIN_PID, Process.myPid())
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            context.startActivity(intent)
        }
    }
}
