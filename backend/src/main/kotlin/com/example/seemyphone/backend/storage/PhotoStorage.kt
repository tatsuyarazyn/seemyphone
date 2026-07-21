package com.example.seemyphone.backend.storage

import com.example.seemyphone.backend.db.Captures
import org.jetbrains.exposed.sql.SortOrder
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction
import java.io.File
import java.io.InputStream
import java.util.UUID

class PhotoStorage(private val photoDirPath: String, private val maxPhotos: Int) {
    private val photoDir = File(photoDirPath)

    init {
        if (!photoDir.exists()) {
            photoDir.mkdirs()
        }
    }

    fun savePhotoBytes(deviceId: String, cameraFacing: String, bytes: ByteArray): String {
        val fileName = "${deviceId}_${UUID.randomUUID()}_$cameraFacing.jpg"
        val file = File(photoDir, fileName)
        file.writeBytes(bytes)
        
        // Register in DB
        transaction {
            Captures.insert {
                it[this.deviceId] = deviceId
                it[this.filePath] = fileName
                it[this.cameraFacing] = cameraFacing
                it[this.timestamp] = System.currentTimeMillis()
            }
        }
        
        rotatePhotos()
        return fileName
    }

    private fun rotatePhotos() {
        transaction {
            // Find all captures
            val allCaptures = Captures.selectAll()
                .orderBy(Captures.timestamp to SortOrder.DESC)
                .map { 
                    Triple(it[Captures.id].value, it[Captures.filePath], it[Captures.timestamp])
                }
            
            if (allCaptures.size > maxPhotos) {
                val toDelete = allCaptures.drop(maxPhotos)
                
                for (cap in toDelete) {
                    val file = File(photoDir, cap.second)
                    if (file.exists()) {
                        file.delete()
                    }
                    Captures.deleteWhere { id eq cap.first }
                }
            }
        }
    }

    fun getPhotoFile(fileName: String): File {
        return File(photoDir, fileName)
    }

    fun deletePhoto(fileName: String): Boolean {
        // Prevent directory traversal
        if (fileName.contains("/") || fileName.contains("\\") || fileName.contains("..")) {
            return false
        }
        val file = File(photoDir, fileName)
        return if (file.exists() && file.isFile) {
            file.delete()
        } else {
            false
        }
    }
}
