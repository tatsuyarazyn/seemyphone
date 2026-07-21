package com.example.seemyphone.backend.db

import org.jetbrains.exposed.dao.id.IntIdTable
import org.jetbrains.exposed.sql.Table

object Devices : Table("devices") {
    val id = varchar("id", 255)
    val token = varchar("token", 255)
    val lastSeen = long("last_seen").nullable()
    val battery = integer("battery").default(100)
    
    override val primaryKey = PrimaryKey(id)
}

object Locations : IntIdTable("locations") {
    val deviceId = varchar("device_id", 255)
    val lat = double("lat")
    val lng = double("lng")
    val accuracy = double("accuracy")
    val timestamp = long("timestamp")
}

object Captures : IntIdTable("captures") {
    val deviceId = varchar("device_id", 255)
    val filePath = varchar("file_path", 512)
    val cameraFacing = varchar("camera_facing", 50)
    val timestamp = long("timestamp")
}
