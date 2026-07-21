package com.example.seemyphone.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.seemyphone.service.LocationService
import com.example.seemyphone.service.SocketService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val locationIntent = Intent(context, LocationService::class.java)
            val socketIntent = Intent(context, SocketService::class.java)
            
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(locationIntent)
                context.startForegroundService(socketIntent)
            } else {
                context.startService(locationIntent)
                context.startService(socketIntent)
            }
        }
    }
}
