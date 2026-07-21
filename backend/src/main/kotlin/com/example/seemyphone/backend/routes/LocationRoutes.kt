package com.example.seemyphone.backend.routes

import com.example.seemyphone.backend.db.Devices
import com.example.seemyphone.backend.db.Locations
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.transactions.transaction

@Serializable
data class LocationUploadRequest(
    val lat: Double,
    val lng: Double,
    val accuracy: Double,
    val battery: Int,
    val timestamp: Long
)

@Serializable
data class LocationResponse(
    val id: Int? = null,
    val deviceId: String,
    val lat: Double,
    val lng: Double,
    val accuracy: Double,
    val timestamp: Long
)

@Serializable
data class DeviceStatusUpdate(
    val type: String, // "status"
    val lat: Double,
    val lng: Double,
    val accuracy: Double,
    val battery: Int,
    val timestamp: Long
)

fun Route.locationRoutes() {
    route("/location") {
        post {
            val deviceId = call.request.headers["X-Device-Id"] ?: return@post call.respond(HttpStatusCode.BadRequest, "Missing X-Device-Id")
            val token = call.request.headers["X-Device-Token"] ?: return@post call.respond(HttpStatusCode.BadRequest, "Missing X-Device-Token")
            
            // Verify device
            val isAuthorized = transaction {
                Devices.select { (Devices.id eq deviceId) and (Devices.token eq token) }.any()
            }
            if (!isAuthorized) {
                return@post call.respond(HttpStatusCode.Unauthorized, "Unauthorized device")
            }
            
            val req = call.receive<LocationUploadRequest>()
            
            // Save to DB
            transaction {
                Locations.insert {
                    it[this.deviceId] = deviceId
                    it[this.lat] = req.lat
                    it[this.lng] = req.lng
                    it[this.accuracy] = req.accuracy
                    it[this.timestamp] = req.timestamp
                }
                
                Devices.update({ Devices.id eq deviceId }) {
                    it[lastSeen] = System.currentTimeMillis()
                    it[battery] = req.battery
                }
            }
            
            // Broadcast to connected dashboards
            val updateMsg = Json.encodeToString(
                DeviceStatusUpdate(
                    type = "status",
                    lat = req.lat,
                    lng = req.lng,
                    accuracy = req.accuracy,
                    battery = req.battery,
                    timestamp = req.timestamp
                )
            )
            DeviceSessionRegistry.broadcastToDashboards(deviceId, updateMsg)
            
            call.respond(HttpStatusCode.OK, mapOf("status" to "ok"))
        }

        get("/latest") {
            val deviceId = call.request.queryParameters["deviceId"] ?: return@get call.respond(HttpStatusCode.BadRequest, "Missing deviceId")
            
            val sessionToken = call.request.headers["Authorization"]?.removePrefix("Bearer ")
            if (!SessionManager.validateSession(sessionToken)) {
                return@get call.respond(HttpStatusCode.Unauthorized, "Unauthorized dashboard")
            }
            
            val latest = transaction {
                Locations.select { Locations.deviceId eq deviceId }
                    .orderBy(Locations.timestamp to SortOrder.DESC)
                    .limit(1)
                    .map {
                        LocationResponse(
                            id = it[Locations.id].value,
                            deviceId = it[Locations.deviceId],
                            lat = it[Locations.lat],
                            lng = it[Locations.lng],
                            accuracy = it[Locations.accuracy],
                            timestamp = it[Locations.timestamp]
                        )
                    }
                    .singleOrNull()
            }
            
            if (latest != null) {
                call.respond(latest)
            } else {
                call.respond(HttpStatusCode.NotFound, "No location history found")
            }
        }

        get("/history") {
            val deviceId = call.request.queryParameters["deviceId"] ?: return@get call.respond(HttpStatusCode.BadRequest, "Missing deviceId")
            
            val sessionToken = call.request.headers["Authorization"]?.removePrefix("Bearer ")
            if (!SessionManager.validateSession(sessionToken)) {
                return@get call.respond(HttpStatusCode.Unauthorized, "Unauthorized dashboard")
            }
            
            val history = transaction {
                Locations.select { Locations.deviceId eq deviceId }
                    .orderBy(Locations.timestamp to SortOrder.DESC)
                    .limit(100)
                    .map {
                        LocationResponse(
                            id = it[Locations.id].value,
                            deviceId = it[Locations.deviceId],
                            lat = it[Locations.lat],
                            lng = it[Locations.lng],
                            accuracy = it[Locations.accuracy],
                            timestamp = it[Locations.timestamp]
                        )
                    }
            }
            call.respond(history)
        }
    }
}
