package com.example.seemyphone.backend.routes

import io.ktor.server.websocket.*
import io.ktor.websocket.*
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.launch
import kotlinx.coroutines.GlobalScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

@Serializable
data class SocketCommand(
    val command: String, // "capture", "ring", "stop_ring"
    val camera: String? = null // "front" or "back"
)

object DeviceSessionRegistry {
    val deviceSessions = ConcurrentHashMap<String, DefaultWebSocketServerSession>()
    val dashboardSessions = ConcurrentHashMap<String, MutableSet<DefaultWebSocketServerSession>>()

    fun registerDevice(deviceId: String, session: DefaultWebSocketServerSession) {
        deviceSessions[deviceId] = session
    }

    fun removeDevice(deviceId: String) {
        deviceSessions.remove(deviceId)
        // Let the dashboards know immediately
        kotlinx.coroutines.GlobalScope.launch {
            broadcastToDashboards(deviceId, """{"type":"offline", "deviceId":"$deviceId"}""")
        }
    }

    fun registerDashboard(deviceId: String, session: DefaultWebSocketServerSession) {
        dashboardSessions.computeIfAbsent(deviceId) { ConcurrentHashMap.newKeySet() }.add(session)
    }

    fun removeDashboard(deviceId: String, session: DefaultWebSocketServerSession) {
        dashboardSessions[deviceId]?.remove(session)
    }

    suspend fun sendCommandToDevice(deviceId: String, command: SocketCommand): Boolean {
        val session = deviceSessions[deviceId]
        return if (session != null) {
            try {
                val jsonStr = Json.encodeToString(command)
                session.send(Frame.Text(jsonStr))
                true
            } catch (e: Exception) {
                deviceSessions.remove(deviceId)
                false
            }
        } else {
            false
        }
    }

    suspend fun broadcastToDashboards(deviceId: String, message: String) {
        dashboardSessions[deviceId]?.forEach { session ->
            try {
                session.send(Frame.Text(message))
            } catch (e: Exception) {
                // Ignore failure (handled on disconnect)
            }
        }
    }
}
