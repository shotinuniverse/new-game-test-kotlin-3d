package game.server

import game.server.cache.CachedImage
import game.server.cache.GameCache
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController
import java.security.MessageDigest
import java.util.HexFormat

/** Seed bundled icons without overwriting images already stored in the database. */
@Component
class StaticImages(private val jdbc: JdbcTemplate) : ApplicationRunner {
    override fun run(args: ApplicationArguments) {
        for (key in listOf("heart-hp", "lung-stamina", "wound-arm", "wound-leg", "bleeding-arm", "bleeding-leg", "hotbar-saber", "hotbar-pistol", "skills-atlas", "skills-revised-atlas")) {
            val exists = jdbc.queryForObject("SELECT COUNT(*) FROM static_images WHERE image_key = ?", Int::class.java, key) ?: 0
            if (exists == 0) {
                val image = checkNotNull(javaClass.getResourceAsStream("/static-images/$key.png")).use { it.readBytes() }
                jdbc.update("INSERT INTO static_images (image_key, content_type, image_data) VALUES (?, ?, ?)", key, "image/png", image)
            }
        }
    }
}

@RestController
class StaticImagesController(
    private val jdbc: JdbcTemplate,
    private val cache: GameCache? = null,
) {
    @GetMapping("/static-images/{key}")
    fun image(@PathVariable key: String, @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) previous: String?): ResponseEntity<ByteArray> {
        val image = cache?.staticImage(key) ?: jdbc.query(
            "SELECT content_type, image_data FROM static_images WHERE image_key = ?",
            { rows, _ -> CachedImage(rows.getString(1), rows.getBytes(2)) },
            key,
        ).firstOrNull()?.also { cache?.putStaticImage(key, it) } ?: return ResponseEntity.notFound().build()
        val digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(image.bytes))
        val tag = "\"$digest\""
        if (previous?.split(',')?.any { it.trim() == tag || it.trim() == "*" } == true) {
            return ResponseEntity.status(304).eTag(tag).build()
        }
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType)).eTag(tag).body(image.bytes)
    }
}
