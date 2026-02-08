package com.menupro.server.database

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.transactions.transaction
import java.io.File
import java.util.Properties

object DatabaseFactory {
    
    private fun loadEnv(): Map<String, String> {
        val envFile = File(".env")
        if (!envFile.exists()) {
            println("⚠️  .env file not found, using system environment variables")
            return emptyMap()
        }
        
        val props = Properties()
        envFile.inputStream().use { props.load(it) }
        return props.entries.associate { it.key.toString() to it.value.toString() }
    }
    
    fun init() {
        val env = loadEnv()
        
        val dbUrl = env["DATABASE_URL"] ?: System.getenv("DATABASE_URL") ?: "jdbc:postgresql://localhost:5432/mesadigital"
        val dbUser = env["DATABASE_USER"] ?: System.getenv("DATABASE_USER") ?: "postgres"
        val dbPassword = env["DATABASE_PASSWORD"] ?: System.getenv("DATABASE_PASSWORD") ?: "postgres"
        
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
    
    fun <T> dbQuery(block: () -> T): T = transaction { block() }
}
