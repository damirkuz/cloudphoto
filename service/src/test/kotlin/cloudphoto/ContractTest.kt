package cloudphoto

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.*
import java.net.InetAddress
import java.util.UUID
import kotlin.test.*

private class Memory : Store {
    val meta = mutableMapOf<String,String>()
    val files = mutableMapOf<String,ByteArray>()
    var failWrite = false
    override fun put(key: String, text: String) { check(!failWrite); meta[key] = text }
    override fun read(key: String) = meta[key]
    override fun keys(prefix: String) = meta.keys.filter { it.startsWith(prefix) }
    override fun delete(key: String) { meta.remove(key) }
    override fun upload(key: String, bytes: ByteArray, type: String) { files[key] = bytes }
    override fun removeFile(key: String) { files.remove(key) }
}

class ContractTest {
    private val mem = Memory()
    private val base = "https://example.org"
    private val library = Library(mem,base)
    private val output = mutableListOf<String>()
    private val errors = mutableListOf<String>()
    private fun cli(vararg args: String) = runCli(args.toList(), { output.add(it) }, { errors.add(it) }, { mem }, { base })

    @Test fun uuidLayoutAndUniqueness() {
        val ids = List(10000) { UUID.fromString(uuid7()) }
        assertEquals(10000, ids.toSet().size)
        assertTrue(ids.all { it.version() == 7 && it.variant() == 2 })
    }
    @Test fun emptyAndInvalidCli() {
        assertEquals(0, cli("--list-albums"))
        assertTrue(output.isEmpty())
        listOf(listOf("--add-album"), listOf("--list-albums","oops"), listOf("--not-real"), listOf("--list-photos","../")).forEach {
            assertNotEquals(0, cli(*it.toTypedArray()))
        }
        assertEquals(4,errors.size)
        assertTrue(output.isEmpty())
        assertEquals(0,cli("--help"))
        assertEquals(6, output.size)
    }
    @Test fun duplicatesAndOrdering() {
        val x = library.create("Весна")
        val y = library.create("Весна")
        assertNotEquals(x.id,y.id)
        library.create(" А ")
        assertEquals(listOf(" А ","Весна","Весна"),library.albums().map { it.name })
        repeat(2) { library.add(x.id,"а.jpg") { byteArrayOf(7) } }
        val photos = library.photos(x.id).second
        assertEquals(2,photos.map { it.id }.distinct().size)
        assertFailsWith<Missing> { library.deletePhoto(y.id,photos.first().id) }
        assertEquals(2,mem.files.size)
        library.deleteAlbum(x.id)
        assertEquals(listOf(" А ","Весна"),library.albums().map { it.name })
        assertTrue(mem.files.isEmpty())
    }
    @Test fun failedMetadataWriteRemovesNewFile() {
        val x = library.create("a")
        mem.failWrite = true
        assertFails { library.add(x.id,"example") { byteArrayOf(1) } }
        assertTrue(mem.files.isEmpty())
    }
    @Test fun localAddressesExcluded() {
        listOf("127.0.0.1","169.254.169.254","192.168.0.5","100.64.0.1","::1","10.1.0.1","172.22.0.1").forEach {
            assertFalse(allowed(InetAddress.getByName(it)))
        }
        assertTrue(allowed(InetAddress.getByName("8.8.8.8")))
        assertFailsWith<Invalid> { downloadJpeg("file:///tmp/x") }
    }
    @Test fun crossClientLifecycle() = testApplication {
        application { routes(library) { byteArrayOf(1,2,3) } }
        assertEquals(0,cli("--add-album","Еда"))
        assertTrue(output.isEmpty())
        val album = library.albums().single()
        val url = "/albums/${album.id}/photos"
        val albums = client.get("/albums")
        assertEquals(200,albums.status.value)
        assertTrue(albums.bodyAsText().contains(album.id))
        val picture = client.post(url) { contentType(ContentType.Application.Json); setBody("""{"photo":"Яблоко","url":"https://example.org/a.jpg"}""") }
        assertEquals(201,picture.status.value)
        val id = Json.parseToJsonElement(picture.bodyAsText()).jsonObject.getValue("id").jsonPrimitive.content
        assertEquals(0,cli("--list-photos",album.id))
        assertEquals("$id\tЯблоко\t$base/photos/$id", output.single())
        assertEquals(204,client.delete("$url/$id").status.value)
        assertTrue(mem.files.isEmpty())
        assertTrue(client.get(url).bodyAsText().contains("\"photos\":[]"))
        val tmp = kotlin.io.path.createTempFile(suffix=".jpg").toFile()
        try {
            tmp.writeBytes(byteArrayOf(1,2,3))
            assertEquals(0,cli("--add-photo",album.id,"Б",tmp.path))
            assertEquals(0,cli("--add-photo",album.id,"А",tmp.path))
            val list=Json.parseToJsonElement(client.get(url).bodyAsText()).jsonObject.getValue("photos").jsonArray
            assertEquals(listOf("А","Б"),list.map { it.jsonObject.getValue("name").jsonPrimitive.content })
            assertEquals(0,cli("--delete-photo",album.id,list[0].jsonObject.getValue("id").jsonPrimitive.content))
            assertEquals(204,client.delete("/albums/${album.id}").status.value)
            assertTrue(mem.meta.isEmpty() && mem.files.isEmpty())
        } finally { tmp.delete() }
        assertEquals(201,client.post("/albums") { setBody("""{"name":"Зима"}""") }.status.value)
        assertEquals(0,cli("--delete-album",library.albums().single().id))
        assertTrue(mem.meta.isEmpty())
    }
    @Test fun errorContract() = testApplication {
        val id=library.create("a").id
        application { routes(library) { if(it=="html") throw UnsupportedImage() else throw DownloadFailure() } }
        suspend fun check(response: HttpResponse, expected: Int) {
            assertEquals(expected,response.status.value)
            val error = Json.parseToJsonElement(response.bodyAsText()).jsonObject.getValue("error").jsonObject
            assertTrue(error.keys.containsAll(listOf("code","message")))
        }
        for (input in listOf("{}", "{", """{"name":1}""", """{"name":""}""")) check(client.post("/albums") { setBody(input) },400)
        check(client.get("/albums/bad/photos"),404)
        check(client.delete("/albums/$id/photos/bad"),404)
        check(client.delete("/albums/bad"),404)
        for ((key,expected) in listOf("html" to 415,"absent" to 502)) {
            check(client.post("/albums/$id/photos") { setBody("""{"photo":"test","url":"$key"}""") },expected)
        }
        mem.failWrite = true
        check(client.post("/albums") { setBody("""{"name":"x"}""") },500)
    }
}
