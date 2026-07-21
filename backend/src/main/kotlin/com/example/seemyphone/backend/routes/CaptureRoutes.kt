package com.example.seemyphone.backend.routes

import com.example.seemyphone.backend.db.Captures
import com.example.seemyphone.backend.db.Devices
import com.example.seemyphone.backend.storage.PhotoStorage
import io.ktor.http.*
import io.ktor.http.content.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.select
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.deleteWhere
import java.io.InputStream
@Serializable
data class CaptureResponse(
    val filePath: String,
    val cameraFacing: String,
    val timestamp: Long
)

@Serializable
data class CaptureUploadNotification(
    val type: String, // "capture"
    val filePath: String,
    val cameraFacing: String,
    val timestamp: Long
)

fun Route.captureRoutes(photoStorage: PhotoStorage) {
    route("/capture") {
        post("/upload") {
            val deviceId = call.request.headers["X-Device-Id"] ?: return@post call.respond(HttpStatusCode.BadRequest, "Missing X-Device-Id")
            val token = call.request.headers["X-Device-Token"] ?: return@post call.respond(HttpStatusCode.BadRequest, "Missing X-Device-Token")
            
            // Verify device
            val isAuthorized = transaction {
                Devices.select { (Devices.id eq deviceId) and (Devices.token eq token) }.any()
            }
            if (!isAuthorized) {
                return@post call.respond(HttpStatusCode.Unauthorized, "Unauthorized device")
            }

            var cameraFacing = "unknown"
            var fileName: String? = null
            
            try {
                val multipart = call.receiveMultipart()
                multipart.forEachPart { part ->
                    when (part) {
                        is PartData.FormItem -> {
                            if (part.name == "camera") {
                                cameraFacing = part.value
                            }
                        }
                        is PartData.FileItem -> {
                            if (part.name == "image") {
                                val bytes = part.streamProvider().readBytes()
                                if (bytes.isEmpty()) {
                                    throw Exception("Received 0 bytes from client")
                                }
                                fileName = photoStorage.savePhotoBytes(deviceId, cameraFacing, bytes)
                            }
                        }
                        else -> {}
                    }
                    part.dispose()
                }
                
                if (fileName == null) {
                    return@post call.respond(HttpStatusCode.BadRequest, "Missing image file")
                }

                val timestamp = System.currentTimeMillis()
                
                // Insert into database
                transaction {
                    Captures.insert {
                        it[Captures.deviceId] = deviceId
                        it[Captures.filePath] = fileName!!
                        it[Captures.cameraFacing] = cameraFacing
                        it[Captures.timestamp] = timestamp
                    }
                }
                
                // Broadcast to dashboard
                val updateMsg = Json.encodeToString(
                    CaptureUploadNotification(
                        type = "capture",
                        filePath = fileName!!,
                        cameraFacing = cameraFacing,
                        timestamp = timestamp
                    )
                )
                DeviceSessionRegistry.broadcastToDashboards(deviceId, updateMsg)
                
                call.respond(HttpStatusCode.OK, mapOf("status" to "ok", "file" to fileName))
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, mapOf("status" to "error", "message" to e.localizedMessage))
            }
        }

        get("/list") {
            val deviceId = call.request.queryParameters["deviceId"] ?: return@get call.respond(HttpStatusCode.BadRequest, "Missing deviceId")
            
            val sessionToken = call.request.headers["Authorization"]?.removePrefix("Bearer ")
            if (!SessionManager.validateSession(sessionToken)) {
                return@get call.respond(HttpStatusCode.Unauthorized, "Unauthorized dashboard")
            }
            
            val list = transaction {
                Captures.select { Captures.deviceId eq deviceId }
                    .orderBy(Captures.timestamp to SortOrder.DESC)
                    .map {
                        CaptureResponse(
                            filePath = it[Captures.filePath],
                            cameraFacing = it[Captures.cameraFacing],
                            timestamp = it[Captures.timestamp]
                        )
                    }
            }
            call.respond(list)
        }

        get("/view/{filename}") {
            val filename = call.parameters["filename"] ?: return@get call.respond(HttpStatusCode.BadRequest, "Missing filename")
            val file = photoStorage.getPhotoFile(filename)
            if (file.exists()) {
                call.respondFile(file)
            } else {
                call.respond(HttpStatusCode.NotFound, "File not found")
            }
        }

        delete("/delete/{filename}") {
            val filename = call.parameters["filename"] ?: return@delete call.respond(HttpStatusCode.BadRequest, "Missing filename")
            val sessionToken = call.request.headers["Authorization"]?.removePrefix("Bearer ")
            if (!SessionManager.validateSession(sessionToken)) {
                return@delete call.respond(HttpStatusCode.Unauthorized, "Unauthorized dashboard")
            }

            try {
                // Delete from DB first
                val deletedCount = transaction {
                    Captures.deleteWhere { filePath eq filename }
                }
                
                if (deletedCount > 0) {
                    // Delete from disk
                    photoStorage.deletePhoto(filename)
                    call.respond(HttpStatusCode.OK, mapOf("status" to "ok"))
                } else {
                    call.respond(HttpStatusCode.NotFound, mapOf("status" to "error", "message" to "Photo not found in DB"))
                }
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, mapOf("status" to "error", "message" to e.localizedMessage))
            }
        }
    }
}
