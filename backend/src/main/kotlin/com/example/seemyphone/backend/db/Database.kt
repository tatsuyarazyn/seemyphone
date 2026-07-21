package com.example.seemyphone.backend.db

import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.transactions.transaction

object DbFactory {
    fun init(url: String, driver: String) {
        Database.connect(url, driver)
        transaction {
            SchemaUtils.create(Devices, Locations, Captures)
        }
    }
}
