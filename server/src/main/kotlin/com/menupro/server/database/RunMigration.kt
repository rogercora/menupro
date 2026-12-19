package com.menupro.server.database

import java.io.File
import java.sql.DriverManager

fun main(args: Array<String>) {
    val env = DatabaseFactory.loadEnv()
    val dbUrl = System.getenv("DATABASE_URL") ?: env["DATABASE_URL"]
        ?: error("DATABASE_URL não definida. Configure server/.env ou variável de ambiente.")
    val dbUser = System.getenv("DATABASE_USER") ?: env["DATABASE_USER"]
        ?: error("DATABASE_USER não definida. Configure server/.env ou variável de ambiente.")
    val dbPassword = System.getenv("DATABASE_PASSWORD") ?: env["DATABASE_PASSWORD"]
        ?: error("DATABASE_PASSWORD não definida. Configure server/.env ou variável de ambiente.")

    val sqlFileName = args.getOrNull(0) ?: "migration_add_payment_fields.sql"
    val migrationFile = listOf(File("database/$sqlFileName"), File("../database/$sqlFileName"))
        .firstOrNull { it.exists() }
        ?: run {
            println("❌ Arquivo não encontrado: $sqlFileName")
            return
        }

    val sql = migrationFile.readText()

    DriverManager.getConnection(dbUrl, dbUser, dbPassword).use { conn ->
        conn.autoCommit = false
        try {
            println("🔄 Executando migração: ${migrationFile.path}")

            val statements = mutableListOf<String>()
            var currentStatement = StringBuilder()
            var inDoBlock = false

            sql.lines().forEach { line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("--")) return@forEach

                if (trimmed.startsWith("DO $$")) {
                    inDoBlock = true
                    currentStatement.append(line).append("\n")
                } else if (inDoBlock && trimmed.contains("END $$")) {
                    currentStatement.append(line)
                    statements.add(currentStatement.toString())
                    currentStatement = StringBuilder()
                    inDoBlock = false
                } else if (trimmed.endsWith(";") && !inDoBlock) {
                    currentStatement.append(line)
                    if (currentStatement.isNotBlank()) {
                        statements.add(currentStatement.toString().trimEnd(';'))
                    }
                    currentStatement = StringBuilder()
                } else {
                    currentStatement.append(line).append("\n")
                }
            }

            if (currentStatement.isNotBlank()) {
                statements.add(currentStatement.toString().trimEnd(';'))
            }

            statements.filter { it.isNotBlank() }.forEachIndexed { index, statement ->
                val preview = statement.take(80).replace("\n", " ")
                println("  [${index + 1}/${statements.size}] Executando: $preview...")
                conn.createStatement().use { stmt ->
                    stmt.execute(statement)
                }
            }

            conn.commit()
            println("✅ Migração executada com sucesso!")
        } catch (e: Exception) {
            conn.rollback()
            println("❌ Erro na migração: ${e.message}")
            throw e
        }
    }
}
