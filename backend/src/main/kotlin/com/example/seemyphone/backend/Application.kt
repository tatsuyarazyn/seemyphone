package com.example.seemyphone.backend

import com.example.seemyphone.backend.db.DbFactory
import com.example.seemyphone.backend.db.Devices
import com.example.seemyphone.backend.routes.*
import com.example.seemyphone.backend.storage.PhotoStorage
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.routing.*
import io.ktor.server.response.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.select
import org.jetbrains.exposed.sql.transactions.transaction

fun main(args: Array<String>): Unit = io.ktor.server.netty.EngineMain.main(args)

fun Application.module() {
    val dbUrl = environment.config.property("app.database.url").getString()
    val dbDriver = environment.config.property("app.database.driver").getString()
    val password = environment.config.property("app.auth.dashboardPassword").getString()
    val photoDir = environment.config.property("app.storage.photoDir").getString()
    val maxPhotos = environment.config.property("app.storage.maxPhotos").getString().toInt()

    // Initialize Database
    DbFactory.init(dbUrl, dbDriver)

    // Photo storage manager
    val photoStorage = PhotoStorage(photoDir, maxPhotos)

    // Install Plugins
    install(WebSockets)
    
    install(ContentNegotiation) {
        json(Json {
            prettyPrint = true
            isLenient = true
            ignoreUnknownKeys = true
        })
    }

    install(CORS) {
        anyHost()
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
        allowHeader("X-Device-Id")
        allowHeader("X-Device-Token")
        allowMethod(HttpMethod.Options)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Patch)
        allowMethod(HttpMethod.Delete)
    }

    routing {
        authRoutes(password)
        locationRoutes()
        captureRoutes(photoStorage)

        // WebSocket endpoint for device
        webSocket("/ws/device") {
            val deviceId = call.request.queryParameters["deviceId"]
            val token = call.request.queryParameters["token"]
            
            if (deviceId == null || token == null) {
                close(CloseReason(CloseReason.Codes.CANNOT_ACCEPT, "Missing params"))
                return@webSocket
            }
            
            val authorized = transaction {
                Devices.select { (Devices.id eq deviceId) and (Devices.token eq token) }.any()
            }
            
            if (!authorized) {
                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Unauthorized device"))
                return@webSocket
            }
            
            DeviceSessionRegistry.registerDevice(deviceId, this)
            
            try {
                for (frame in incoming) {
                    if (frame is Frame.Text) {
                        // Keep connection alive, consume messages if any
                        frame.readText()
                    }
                }
            } catch (e: Exception) {
                // Connection closed
            } finally {
                DeviceSessionRegistry.removeDevice(deviceId)
            }
        }

        // WebSocket endpoint for dashboard
        webSocket("/ws/dashboard") {
            val deviceId = call.request.queryParameters["deviceId"]
            val sessionToken = call.request.queryParameters["token"]
            
            if (deviceId == null || sessionToken == null) {
                close(CloseReason(CloseReason.Codes.CANNOT_ACCEPT, "Missing params"))
                return@webSocket
            }
            
            if (!SessionManager.validateSession(sessionToken)) {
                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Unauthorized dashboard"))
                return@webSocket
            }
            
            DeviceSessionRegistry.registerDashboard(deviceId, this)
            
            try {
                for (frame in incoming) {
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        try {
                            val command = Json.decodeFromString<SocketCommand>(text)
                            DeviceSessionRegistry.sendCommandToDevice(deviceId, command)
                        } catch (e: Exception) {
                            // Invalid command format
                        }
                    }
                }
            } catch (e: Exception) {
                // Connection closed
            } finally {
                DeviceSessionRegistry.removeDashboard(deviceId, this)
            }
        }

        // Foolproof manual static resources serving
        get("/") {
            val resource = this::class.java.classLoader.getResourceAsStream("static/index.html")
            if (resource != null) {
                call.respondBytes(resource.readAllBytes(), ContentType.Text.Html)
            } else {
                call.respondText("Dashboard not found", status = HttpStatusCode.NotFound)
            }
        }

        get("/{file...}") {
            val file = call.parameters.getAll("file")?.joinToString("/")
            if (file != null) {
                // Avoid directory traversal attacks just in case
                if (file.contains("..")) {
                    call.respond(HttpStatusCode.Forbidden)
                    return@get
                }
                val resource = this::class.java.classLoader.getResourceAsStream("static/$file")
                if (resource != null) {
                    val contentType = when {
                        file.endsWith(".html") -> ContentType.Text.Html
                        file.endsWith(".css") -> ContentType.Text.CSS
                        file.endsWith(".js") -> ContentType.Text.JavaScript
                        file.endsWith(".png") -> ContentType.Image.PNG
                        file.endsWith(".svg") -> ContentType.Image.SVG
                        else -> ContentType.Any
                    }
                    call.respondBytes(resource.readAllBytes(), contentType)
                } else {
                    call.respond(HttpStatusCode.NotFound)
                }
            } else {
                call.respond(HttpStatusCode.NotFound)
            }
        }
    }
}
