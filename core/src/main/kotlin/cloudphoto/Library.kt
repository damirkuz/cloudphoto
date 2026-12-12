package cloudphoto

import java.security.SecureRandom
import java.util.UUID

data class Album(val id: String, val name: String)
data class Photo(val id: String, val name: String, val link: String)

class Missing(what: String) : RuntimeException("$what не найден")
class Invalid(message: String) : RuntimeException(message)

private val random = SecureRandom()
private val idFormat = Regex("[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
fun uuid7() = UUID(
    (System.currentTimeMillis() shl 16) or 0x7000L or random.nextLong().and(0xfffL),
    (random.nextLong() ushr 2) or Long.MIN_VALUE
).toString()

interface Store : AutoCloseable {
    fun put(key: String, text: String)
    fun read(key: String): String?
    fun keys(prefix: String): List<String>
    fun delete(key: String)
    fun upload(key: String, bytes: ByteArray, type: String)
    fun removeFile(key: String)
    override fun close() {}
}

class Library(private val store: Store, publicBase: String) {
    private val base = publicBase.trimEnd('/')
    private fun name(value: String): String {
        if (value.isBlank()) throw Invalid("Укажите имя")
        return value
    }
    private fun ids(prefix: String) = store.keys(prefix).map { it.removePrefix(prefix) }.filter(idFormat::matches)
    private fun photo(id: String, name: String) = Photo(id, name, "$base/photos/$id")

    fun create(title: String): Album {
        val album = Album(uuid7(), name(title))
        store.put("albums/${album.id}", album.name)
        return album
    }

    fun albums() = ids("albums/").mapNotNull { id ->
        store.read("albums/$id")?.let { Album(id, it) }
    }.sortedBy { it.name }

    fun album(id: String): Album {
        if (!idFormat.matches(id)) throw Missing("Альбом")
        return Album(id, store.read("albums/$id") ?: throw Missing("Альбом"))
    }

    fun add(id: String, title: String, type: String = "image/jpeg", load: () -> ByteArray): Photo {
        album(id)
        val entry = photo(uuid7(), name(title))
        val data = load()
        val key = "photos/${entry.id}"
        store.upload(key, data, type)
        try {
            store.put("photos/$id/${entry.id}", entry.name)
        } catch (failure: Exception) {
            try { store.removeFile(key) } catch (cleanup: Exception) { failure.addSuppressed(cleanup) }
            throw failure
        }
        return entry
    }

    fun photos(id: String): Pair<Album, List<Photo>> {
        val album = album(id)
        return album to ids("photos/$id/").mapNotNull { pid ->
            store.read("photos/$id/$pid")?.let { photo(pid, it) }
        }.sortedBy { it.name }
    }

    private fun erase(id: String, pid: String) {
        store.removeFile("photos/$pid")
        store.delete("photos/$id/$pid")
    }

    fun deletePhoto(id: String, pid: String) {
        album(id)
        if (!idFormat.matches(pid) || store.read("photos/$id/$pid") == null) throw Missing("Снимок")
        erase(id, pid)
    }

    fun deleteAlbum(id: String) {
        album(id)
        // Fetch all pages before deleting keys so continuation tokens stay valid.
        ids("photos/$id/").forEach { erase(id, it) }
        store.delete("albums/$id")
    }
}
