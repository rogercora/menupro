package com.menupro.server.routes

import com.menupro.server.database.DatabaseFactory.dbQuery
import com.menupro.server.database.tables.Mesas
import com.menupro.server.models.ApiResponse
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.jetbrains.exposed.sql.update
import java.util.*

fun Route.mesasExtrasRoutes() {
    route("/api/mesas") {

        // POST /api/mesas/{id}/pedir-conta - marca mesa como conta_pedida
        post("/{id}/pedir-conta") {
            val mesaId = call.parameters["id"]
            if (mesaId == null) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    ApiResponse<Map<String, String>>(success = false, error = "mesaId required")
                )
                return@post
            }

            try {
                dbQuery {
                    val idUuid = UUID.fromString(mesaId)
                    Mesas.update({ Mesas.id eq idUuid }) {
                        it[status] = "conta_pedida"
                    }
                }

                call.respond(
                    ApiResponse(
                        success = true,
                        data = mapOf("mesaId" to mesaId, "status" to "conta_pedida"),
                        message = "Mesa marcada como conta pedida"
                    )
                )
            } catch (e: Exception) {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiResponse<Map<String, String>>(success = false, error = e.message)
                )
            }
        }
    }
}

