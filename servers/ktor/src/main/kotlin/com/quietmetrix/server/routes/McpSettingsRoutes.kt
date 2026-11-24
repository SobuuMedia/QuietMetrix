package com.quietmetrix.server.routes

import com.quietmetrix.server.domain.ErrorResponse
import com.quietmetrix.server.persistence.UserRepository
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.route
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.koin.ktor.ext.inject
import com.quietmetrix.server.util.receiveBounded as receive

@Serializable
data class McpAdminSettings(@SerialName("admin_enabled") val adminEnabled: Boolean)

/** A dashboard session alone may delegate/revoke its account's MCP management permission. */
fun Routing.configureMcpSettingsRoutes() {
    val users by inject<UserRepository>()
    authenticate("auth-jwt") {
        route("/api/v1/settings/mcp") {
            get {
                val principal = call.principal<JWTPrincipal>() ?: return@get
                val userId = principal.payload.getClaim("userId").asString().toLong()
                val user = users.findById(userId)
                call.respond(McpAdminSettings(user?.get("role") == "admin" && user["mcpAdminEnabled"] == true))
            }
            patch {
                val principal = call.principal<JWTPrincipal>() ?: return@patch
                val userId = principal.payload.getClaim("userId").asString().toLong()
                val request = try {
                    call.receive<McpAdminSettings>()
                } catch (exception: Exception) {
                    if (exception is com.quietmetrix.server.util.RequestTooLarge || exception is com.quietmetrix.server.util.RequestBodyTimedOut) throw exception
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("invalid_json", "admin_enabled must be a boolean"))
                    return@patch
                }
                if (!users.setMcpAdminEnabled(userId, request.adminEnabled)) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponse("forbidden", "Only an active admin can enable MCP management"))
                    return@patch
                }
                call.respond(request)
            }
        }
    }
}
