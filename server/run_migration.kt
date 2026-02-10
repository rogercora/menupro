import java.sql.DriverManager
import java.io.File

fun main() {
    val dbUrl = "jdbc:postgresql://localhost:5432/mesadigital"
    val dbUser = "postgres"
    val dbPassword = "Wers2223@"
    
    val migrationFile = File("../database/migration_add_payment_fields.sql")
    val sql = migrationFile.readText()
    
    DriverManager.getConnection(dbUrl, dbUser, dbPassword).use { conn ->
        conn.autoCommit = false
        try {
            // Executar cada comando SQL separadamente
            sql.split(";")
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("--") }
                .forEach { statement ->
                    if (statement.isNotBlank()) {
                        conn.createStatement().use { stmt ->
                            println("Executando: ${statement.take(50)}...")
                            stmt.execute(statement)
                        }
                    }
                }
            conn.commit()
            println("✅ Migração executada com sucesso!")
        } catch (e: Exception) {
            conn.rollback()
            println("❌ Erro na migração: ${e.message}")
            e.printStackTrace()
        }
    }
}
