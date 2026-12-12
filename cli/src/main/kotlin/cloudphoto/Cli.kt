package cloudphoto

import java.io.File
import java.nio.file.Files
import kotlin.system.exitProcess

private val commands = linkedMapOf(
    "--add-album" to "NAME",
    "--list-albums" to "",
    "--add-photo" to "ALBUM_ID NAME PATH",
    "--list-photos" to "ALBUM_ID",
    "--delete-photo" to "ALBUM_ID PHOTO_ID",
    "--delete-album" to "ALBUM_ID"
)

fun runCli(args: List<String>, out: (String) -> Unit, err: (String) -> Unit, open: () -> Store, base: () -> String): Int {
    if (args == listOf("--help")) {
        commands.forEach { (flag, usage) -> out("cloudphoto $flag $usage".trimEnd()) }
        return 0
    }
    try {
        val cmd = args.firstOrNull()
        val usage = commands[cmd] ?: throw Invalid("Неизвестная команда. См. cloudphoto --help")
        if (args.size != 1 + usage.split(' ').count { it.isNotEmpty() })
            throw Invalid("Использование: cloudphoto $cmd $usage")
        open().use { store ->
            val api = Library(store, base())
            when (cmd) {
                "--add-album" -> api.create(args[1])
                "--list-albums" -> api.albums().forEach { out("${it.id}\t${it.name}") }
                "--add-photo" -> {
                    val file = File(args[3])
                    if (!file.isFile || !file.canRead()) throw Invalid("Файл недоступен")
                    val type = Files.probeContentType(file.toPath()) ?: "application/octet-stream"
                    api.add(args[1], args[2], type) { file.readBytes() }
                }
                "--list-photos" -> api.photos(args[1]).second.forEach {
                    out("${it.id}\t${it.name}\t${it.link}")
                }
                "--delete-photo" -> api.deletePhoto(args[1], args[2])
                "--delete-album" -> api.deleteAlbum(args[1])
                else -> throw Invalid("См. cloudphoto --help")
            }
        }
        return 0
    } catch (e: Exception) {
        err(when (e) {
            is Missing, is Invalid -> e.message.orEmpty()
            else -> "Не удалось выполнить операцию. Проверьте доступ к файлу и Object Storage."
        })
        return 1
    }
}

fun main(args: Array<String>) {
    exitProcess(runCli(args.toList(), ::println, System.err::println, ::ObjectStorage) {
        "https://${env("PHOTOS_BUCKET")}"
    })
}
