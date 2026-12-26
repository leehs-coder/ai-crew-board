package com.example.aitaskwidget

import android.app.*
import android.content.Context
import java.time.ZonedDateTime

fun Context.notifyChanges(old:TaskSnapshot,s:TaskSnapshot) {
    val prefs = getSharedPreferences("task_snapshot",0)
    val manager = getSystemService(NotificationManager::class.java) ?: return
    if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
        != android.content.pm.PackageManager.PERMISSION_GRANTED) return
    val quiet = ZonedDateTime.now(BoardTabs.kst).hour !in 8..21
    val channel = if (quiet) "crewQuiet" else "crew"
    manager.createNotificationChannel(NotificationChannel(channel,if(quiet) "야간 업무" else "업무 변경",
        if(quiet) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_DEFAULT))
    for ((key,label) in TaskPresentation.labels) {
        if (!prefs.getBoolean("notify$key",false)) continue
        val changes = Insights.events(old,s,key)
        if (changes.isEmpty()) continue
        val message = changes.joinToString(" · ")
        manager.notify(key,140,Notification.Builder(this,channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("$label · 업무 현황").setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setVisibility(Notification.VISIBILITY_PRIVATE).build())
    }
}
