package com.menupro.server.database

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.transactions.experimental.newSuspendedTransaction
import java.io.File
import java.util.Properties

object DatabaseFactory {

    fun loadEnv(): Map<String, String> {
        val envFile = listOf(File(".env"), File("server/.env")).firstOrNull { it.exists() }
        if (envFile == null) {
            return emptyMap()
        }

        val props = Properties()
        envFile.inputStream().use { props.load(it) }
        return props.entries.associate { it.key.toString() to it.value.toString() }
    }

    fun init() {
        val env = loadEnv()
        if (env.isEmpty()) {
            println("⚠️  .env file not found, using system environment variables")
        }

        val dbUrl = System.getenv("DATABASE_URL")
            ?: env["DATABASE_URL"]
            ?: "jdbc:postgresql://localhost:5432/mesadigital"
        val dbUser = System.getenv("DATABASE_USER")
            ?: env["DATABASE_USER"]
            ?: "postgres"
        val dbPassword = System.getenv("DATABASE_PASSWORD")
            ?: env["DATABASE_PASSWORD"]
            ?: "postgres"

        val config = HikariConfig().apply {
            jdbcUrl = dbUrl
            username = dbUser
            password = dbPassword
            driverClassName = "org.postgresql.Driver"
            maximumPoolSize = 10
            isAutoCommit = false
            transactionIsolation = "TRANSACTION_REPEATABLE_READ"
            validate()
        }

        val dataSource = HikariDataSource(config)
        Database.connect(dataSource)

        println("✅ Connected to PostgreSQL at $dbUrl")
    }

    suspend fun <T> dbQuery(block: suspend () -> T): T =
        newSuspendedTransaction(Dispatchers.IO) { block() }
}
