package com.menupro.server.database

import java.io.File
import java.sql.DriverManager

fun main(args: Array<String>) {
    val dbUrl = "jdbc:postgresql://localhost:5432/mesadigital"
    val dbUser = "postgres"
    val dbPassword = "Wers2223@"
    
    val sqlFileName = args.getOrNull(0) ?: "migration_add_payment_fields.sql"
    val migrationFile = File("database/$sqlFileName")
    if (!migrationFile.exists()) {
        // Tentar no diretório pai também
        val altFile = File("../database/$sqlFileName")
        if (altFile.exists()) {
            altFile.copyTo(migrationFile, overwrite = true)
        } else {
            println("❌ Arquivo não encontrado: ${migrationFile.absolutePath}")
            return
        }
    }
    
    val sql = migrationFile.readText()
    
    DriverManager.getConnection(dbUrl, dbUser, dbPassword).use { conn ->
        conn.autoCommit = false
        try {
            println("🔄 Executando migração...")
            
            // Dividir por ponto e vírgula, mas preservar blocos DO $$
            val statements = mutableListOf<String>()
            var currentStatement = StringBuilder()
            var inDoBlock = false
            
            sql.lines().forEach { line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("--")) return@forEach // Ignorar comentários
                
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
            
            // Adicionar último statement se houver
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
            e.printStackTrace()
            throw e
        }
    }
}
