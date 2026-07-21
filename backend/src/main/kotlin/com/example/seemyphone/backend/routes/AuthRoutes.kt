package com.example.seemyphone.backend.routes

import com.example.seemyphone.backend.db.Devices
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.select
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import org.jetbrains.exposed.sql.update
import java.util.UUID

@Serializable
data class DeviceAuthRequest(val id: String, val token: String)

@Serializable
data class DashboardAuthRequest(val password: String)

@Serializable
data class AuthResponse(val status: String, val token: String? = null, val message: String? = null)

@Serializable
data class DeviceInfo(val id: String, val battery: Int, val lastSeen: Long? = null)

object SessionManager {
    val sessions = mutableSetOf<String>()
    
    fun generateSession(): String {
        val token = UUID.randomUUID().toString()
        sessions.add(token)
        return token
    }
    
    fun validateSession(token: String?): Boolean {
        return token != null && sessions.contains(token)
    }
}

fun Route.authRoutes(configuredPassword: String) {
    route("/auth") {
        post("/device") {
            try {
                val req = call.receive<DeviceAuthRequest>()
                var authorized = false
                transaction {
                    val device = Devices.select { Devices.id eq req.id }.singleOrNull()
                    if (device == null) {
                        Devices.insert {
                            it[id] = req.id
                            it[token] = req.token
                            it[lastSeen] = System.currentTimeMillis()
                        }
                        authorized = true
                    } else {
                        if (device[Devices.token] == req.token) {
                            Devices.update({ Devices.id eq req.id }) {
                                it[lastSeen] = System.currentTimeMillis()
                            }
                            authorized = true
                        }
                    }
                }
                
                if (authorized) {
                    call.respond(AuthResponse("ok"))
                } else {
                    call.respond(HttpStatusCode.Unauthorized, AuthResponse("fail", message = "Invalid device token"))
                }
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, AuthResponse("fail", message = e.localizedMessage))
            }
        }

        post("/dashboard") {
            try {
                val req = call.receive<DashboardAuthRequest>()
                if (req.password == configuredPassword) {
                    val token = SessionManager.generateSession()
                    call.respond(AuthResponse("ok", token = token))
                } else {
                    call.respond(HttpStatusCode.Unauthorized, AuthResponse("fail", message = "Invalid password"))
                }
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, AuthResponse("fail", message = e.localizedMessage))
            }
        }

        get("/devices") {
            val sessionToken = call.request.headers["Authorization"]?.removePrefix("Bearer ")
            if (!SessionManager.validateSession(sessionToken)) {
                call.respond(HttpStatusCode.Unauthorized, "Unauthorized dashboard")
            } else {
                val list = transaction {
                    Devices.selectAll().map {
                        DeviceInfo(
                            id = it[Devices.id],
                            battery = it[Devices.battery],
                            lastSeen = it[Devices.lastSeen]
                        )
                    }
                }
                call.respond(list)
            }
        }
    }
}
