plugins {
    kotlin("jvm") version "2.0.0"
    kotlin("plugin.serialization") version "2.0.0"
    id("io.ktor.plugin") version "2.3.12"
    application
}

group = "com.menupro"
version = "1.0.0"

application {
    mainClass.set("com.menupro.server.ApplicationKt")
}

repositories {
    mavenCentral()
}

val ktorVersion = "2.3.12"
val exposedVersion = "0.52.0"
val postgresVersion = "42.7.3"
val logbackVersion = "1.5.6"

dependencies {
    // Ktor Server
    implementation("io.ktor:ktor-server-core:$ktorVersion")
    implementation("io.ktor:ktor-server-netty:$ktorVersion")
    implementation("io.ktor:ktor-server-content-negotiation:$ktorVersion")
    implementation("io.ktor:ktor-serialization-kotlinx-json:$ktorVersion")
    implementation("io.ktor:ktor-server-cors:$ktorVersion")
    implementation("io.ktor:ktor-server-forwarded-header:$ktorVersion")
    implementation("io.ktor:ktor-server-status-pages:$ktorVersion")
    implementation("io.ktor:ktor-server-call-logging:$ktorVersion")
    implementation("io.ktor:ktor-server-websockets:$ktorVersion")
    
    // JWT Authentication
    implementation("io.ktor:ktor-server-auth:$ktorVersion")
    implementation("io.ktor:ktor-server-auth-jwt:$ktorVersion")
    
    // Password Hashing
    implementation("org.mindrot:jbcrypt:0.4")
    
    // Database - Exposed ORM
    implementation("org.jetbrains.exposed:exposed-core:$exposedVersion")
    implementation("org.jetbrains.exposed:exposed-dao:$exposedVersion")
    implementation("org.jetbrains.exposed:exposed-jdbc:$exposedVersion")
    implementation("org.jetbrains.exposed:exposed-java-time:$exposedVersion")
    
    // PostgreSQL Driver
    implementation("org.postgresql:postgresql:$postgresVersion")
    
    // Connection Pool
    implementation("com.zaxxer:HikariCP:5.1.0")
    
    // Logging
    implementation("ch.qos.logback:logback-classic:$logbackVersion")
    
    // JSON
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.1")
    
    // Testing
    testImplementation("io.ktor:ktor-server-tests:$ktorVersion")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.0.0")
}

// Use the Java version from JAVA_HOME
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile> {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Task para executar migração do banco
tasks.register<JavaExec>("runMigration") {
    group = "database"
    description = "Executa migração do banco de dados"
    mainClass.set("com.menupro.server.database.RunMigrationKt")
    classpath = sourceSets["main"].runtimeClasspath
}

// Task para criar pedido de teste
tasks.register<JavaExec>("createTestOrder") {
    group = "database"
    description = "Cria pedido de teste (Mesa 1, Cliente Roger)"
    mainClass.set("com.menupro.server.database.RunMigrationKt")
    classpath = sourceSets["main"].runtimeClasspath
    args = listOf("create_test_order.sql")
}
