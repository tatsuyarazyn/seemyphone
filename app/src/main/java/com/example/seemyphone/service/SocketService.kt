package com.example.seemyphone.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import okhttp3.*
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class SocketService : Service() {

    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private lateinit var captureManager: CaptureManager
    private lateinit var ringManager: RingManager
    private val scope = CoroutineScope(Dispatchers.IO)
    private var isRunning = false

    companion object {
        const val CHANNEL_ID = "SocketServiceChannel"
        const val NOTIFICATION_ID = 1002
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        captureManager = CaptureManager(this)
        ringManager = RingManager(this)
        isRunning = true
        connectWebSocket()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!isRunning) {
            connectWebSocket()
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val restartServiceIntent = Intent(applicationContext, SocketService::class.java).apply {
            setPackage(packageName)
        }
        val restartServicePendingIntent = PendingIntent.getService(
            this, 1, restartServiceIntent, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarmService = getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        alarmService.set(
            android.app.AlarmManager.ELAPSED_REALTIME,
            android.os.SystemClock.elapsedRealtime() + 1000,
            restartServicePendingIntent
        )
        super.onTaskRemoved(rootIntent)
    }

    // Removed onTaskRemoved to prevent ForegroundServiceStartNotAllowedException on Android 12+

    private fun connectWebSocket() {
        if (!isRunning) return

        val prefs: SharedPreferences = getSharedPreferences("seemyphone_prefs", Context.MODE_PRIVATE)
        val serverUrl = prefs.getString("server_url", "") ?: ""
        val deviceId = prefs.getString("device_id", "") ?: ""
        val deviceToken = prefs.getString("device_token", "") ?: ""

        if (serverUrl.isEmpty() || deviceId.isEmpty() || deviceToken.isEmpty()) return

        // Convert Server REST URL into WebSocket URL
        var wsUrl = serverUrl.replace("http://", "ws://").replace("https://", "wss://")
        if (!wsUrl.endsWith("/")) {
            wsUrl += "/"
        }
        wsUrl += "ws/device?deviceId=$deviceId&token=$deviceToken"

        val request = Request.Builder().url(wsUrl).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                // Connection opened successfully
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleCommand(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                reconnect()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                reconnect()
            }
        })
    }

    private fun handleCommand(jsonStr: String) {
        try {
            val json = JSONObject(jsonStr)
            val command = json.optString("command", "")
            when (command) {
                "capture" -> {
                    val camera = json.optString("camera", "front")
                    scope.launch(Dispatchers.Main) {
                        captureManager.capturePhoto(camera)
                    }
                }
                "ring" -> {
                    scope.launch(Dispatchers.Main) {
                        ringManager.startAlarm()
                    }
                }
                "stop_ring" -> {
                    scope.launch(Dispatchers.Main) {
                        ringManager.stopAlarm()
                    }
                }
            }
        } catch (e: Exception) {
            // JSON Parse Error
        }
    }

    private fun reconnect() {
        if (isRunning) {
            scope.launch {
                delay(5000)
                connectWebSocket()
            }
        }
    }

    private fun buildNotification(): Notification {
        val intent = Intent(this, com.example.seemyphone.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent, PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Network Sync Service")
            .setContentText("Connected to security network")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Device Command Service Channel",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        webSocket?.close(1000, "Service destroyed")
        ringManager.stopAlarm()
        scope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
