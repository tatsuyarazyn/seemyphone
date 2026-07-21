val ktor_version = "2.3.12"
val kotlin_version = "2.0.21"
val logback_version = "1.4.14"
val exposed_version = "0.41.1"
val sqlite_jdbc_version = "3.42.0.0"

plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    application
}

group = "com.example.seemyphone"
version = "0.0.1"


dependencies {
    implementation("io.ktor:ktor-server-core-jvm:$ktor_version")
    implementation("io.ktor:ktor-server-netty-jvm:$ktor_version")
    implementation("io.ktor:ktor-server-websockets-jvm:$ktor_version")
    implementation("io.ktor:ktor-server-content-negotiation-jvm:$ktor_version")
    implementation("io.ktor:ktor-serialization-kotlinx-json-jvm:$ktor_version")
    implementation("io.ktor:ktor-server-cors-jvm:$ktor_version")
    implementation("io.ktor:ktor-server-host-common-jvm:$ktor_version")
    implementation("io.ktor:ktor-server-status-pages-jvm:$ktor_version")
    
    // Database
    implementation("org.jetbrains.exposed:exposed-core:$exposed_version")
    implementation("org.jetbrains.exposed:exposed-dao:$exposed_version")
    implementation("org.jetbrains.exposed:exposed-jdbc:$exposed_version")
    implementation("org.xerial:sqlite-jdbc:$sqlite_jdbc_version")
    
    // Logging
    implementation("ch.qos.logback:logback-classic:$logback_version")
    
    testImplementation("io.ktor:ktor-server-tests-jvm:$ktor_version")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:$kotlin_version")
}

kotlin {
    jvmToolchain(21)
}

application {
    mainClass.set("com.example.seemyphone.backend.ApplicationKt")
}
