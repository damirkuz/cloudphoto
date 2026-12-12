package cloudphoto

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

private fun Album.json() = buildJsonObject { put("id", id); put("name", name) }
private fun Photo.json() = buildJsonObject { put("id", id); put("name", name); put("link", link) }
private fun JsonObject.field(key: String): String =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }?.content
        ?: throw Invalid("Требуется строка $key")

private suspend fun ApplicationCall.body(): JsonObject {
    val bytes = receiveChannel().readRemaining(8193L).readByteArray()
    if (bytes.size > 8192) throw Invalid("Слишком длинный запрос")
    return try { Json.parseToJsonElement(bytes.decodeToString()).jsonObject }
    catch (_: IllegalArgumentException) { throw Invalid("Некорректный JSON") }
}

private suspend fun ApplicationCall.handle(status: Int, action: suspend () -> JsonElement?) {
    try {
        val result = withContext(Dispatchers.IO) { action() }
        if (result == null) respond(HttpStatusCode.NoContent)
        else respondText(result.toString(), ContentType.Application.Json, HttpStatusCode.fromValue(status))
    } catch (e: Exception) {
        val (number, code, message) = when (e) {
            is CancellationException -> throw e
            is Invalid -> Triple(400, "BAD_REQUEST", e.message)
            is Missing -> Triple(404, "NOT_FOUND", e.message)
            is UnsupportedImage -> Triple(415, "UNSUPPORTED_MEDIA_TYPE", "Ожидается JPEG до 12 МиБ")
            is DownloadFailure -> Triple(502, "BAD_GATEWAY", "Не удалось скачать изображение")
            else -> Triple(500, "INTERNAL_ERROR", "Ошибка обработки запроса")
        }
        val json = buildJsonObject {
            putJsonObject("error") { put("code", code); put("message", message) }
        }
        respondText(json.toString(), ContentType.Application.Json, HttpStatusCode.fromValue(number))
    }
}

fun Application.routes(api: Library, download: (String) -> ByteArray = ::downloadJpeg) {
    routing {
        route("/albums") {
            post { call.handle(201) { api.create(call.body().field("name")).json() } }
            get { call.handle(200) {
                buildJsonObject { put("albums", JsonArray(api.albums().map { it.json() })) }
            } }
            route("/{id}") {
                delete { call.handle(204) { api.deleteAlbum(call.parameters["id"]!!); null } }
                route("/photos") {
                    post { call.handle(201) {
                        val id = call.parameters["id"]!!
                        val data = call.body()
                        api.add(id, data.field("photo")) { download(data.field("url")) }.json()
                    } }
                    get { call.handle(200) {
                        val (album, photos) = api.photos(call.parameters["id"]!!)
                        buildJsonObject {
                            put("id", album.id)
                            put("name", album.name)
                            put("photos", JsonArray(photos.map { it.json() }))
                        }
                    } }
                    delete("/{photo_id}") { call.handle(204) {
                        api.deletePhoto(call.parameters["id"]!!, call.parameters["photo_id"]!!)
                        null
                    } }
                }
            }
        }
    }
}

fun main() {
    val port = System.getenv("PORT")?.toInt() ?: 8080
    ObjectStorage().use { store ->
        val library = Library(store, env("PUBLIC_BASE"))
        embeddedServer(CIO, host = "0.0.0.0", port = port) { routes(library) }.start(wait = true)
    }
}
