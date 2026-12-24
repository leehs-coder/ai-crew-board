package com.example.aitaskwidget

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter

class WidgetApplication : Application() {
    private val screenEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_SCREEN_ON && intent.action != Intent.ACTION_USER_PRESENT) return
            if (context.shouldRefresh()) runRefresh(context, goAsync(), automatic = true)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Process lifetime only. No foreground service, polling or wake-up alarms.
        val events = IntentFilter(Intent.ACTION_USER_PRESENT).apply {
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiver(screenEvents, events, Context.RECEIVER_NOT_EXPORTED)
    }
}
