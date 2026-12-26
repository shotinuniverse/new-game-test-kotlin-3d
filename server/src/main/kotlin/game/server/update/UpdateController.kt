package game.server.update

import game.server.cache.GameCache
import game.shared.GameApi
import game.shared.UpdateManifest
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.FileSystemResource
import org.springframework.core.io.Resource
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
/**
 * Раздача сборок лаунчеру. В каталоге обновлений лежат архив и `manifest.txt` — их кладёт туда
 * `gradlew :launcher:publishUpdate`; сервер только отдаёт то, что названо в манифесте.
 */
@RestController
class UpdateController(
    @Value("\${game.updates.dir}") updatesDir: String,
    private val cache: GameCache? = null,
) {
    private val dir = Path.of(updatesDir)
    private val manifestFile = dir.resolve("manifest.txt")

    @GetMapping(path = [GameApi.MANIFEST], produces = [MediaType.TEXT_PLAIN_VALUE])
    fun manifest(): ResponseEntity<String> {
        val manifest = readManifest() ?: return ResponseEntity.notFound().build()
        return ResponseEntity.ok().contentType(TEXT).body(manifest)
    }

    /** Имя архива берётся из манифеста (только безопасные символы), путь из запроса не используется. */
    @GetMapping(path = [GameApi.DOWNLOAD])
    fun download(): ResponseEntity<Resource> {
        val manifest = UpdateManifest.parse(readManifest() ?: return ResponseEntity.notFound().build())
        val archive = dir.resolve(manifest.file)
        if (!Files.isRegularFile(archive)) return ResponseEntity.notFound().build()
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .contentLength(Files.size(archive))
            .body(FileSystemResource(archive))
    }

    /** Текст манифеста; null, когда сборки ещё не публиковались. */
    private fun readManifest(): String? {
        cache?.updateManifest()?.let { return it }
        val manifest = try {
            if (Files.isRegularFile(manifestFile)) Files.readString(manifestFile) else null
        } catch (unreadable: IOException) {
            // Манифест как раз заменяется публикацией — лаунчер спросит ещё раз
            null
        }
        if (manifest != null) cache?.putUpdateManifest(manifest)
        return manifest
    }

    private companion object {
        val TEXT = MediaType("text", "plain", StandardCharsets.UTF_8)
    }
}
