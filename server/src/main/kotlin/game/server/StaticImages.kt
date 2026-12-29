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

/** Seed bundled images and refresh bundled item icons and their Redis entries. */
@Component
class StaticImages(private val jdbc: JdbcTemplate, private val cache: GameCache? = null) : ApplicationRunner {
    override fun run(args: ApplicationArguments) {
        for (key in listOf(
            "gold", "hud-leather-belt",
            "inventory-belt", "inventory-heroes", "inventory-daily", "inventory-stealth",
            "heart-hp", "lung-stamina", "wound-arm", "wound-leg", "bleeding-arm", "bleeding-leg",
            "hotbar-saber", "hotbar-pistol", "hotbar-saber-broken", "hotbar-pistol-broken",
            "hotbar-knife", "hotbar-axe", "hotbar-dagger",
            "hotbar-knife-broken", "hotbar-axe-broken", "hotbar-dagger-broken", "skills-atlas", "skills-revised-atlas",
            "item-vest", "item-sword", "item-knife", "item-axe", "item-dagger", "item-potion", "item-ring", "item-book-locks",
            "item-book-horses", "item-book-infusions", "item-pistol-ammo", "item-bandage",
        )) {
            val image = checkNotNull(javaClass.getResourceAsStream("/static-images/$key.png")).use { it.readBytes() }
            val exists = jdbc.queryForObject("SELECT COUNT(*) FROM static_images WHERE image_key = ?", Int::class.java, key) ?: 0
            if (exists == 0) {
                jdbc.update("INSERT INTO static_images (image_key, content_type, image_data) VALUES (?, ?, ?)", key, "image/png", image)
            } else if (key.startsWith("item-") || key.startsWith("hotbar-")) {
                // Item art is bundled with the client/server release; refresh it so visual revisions reach existing H2 databases.
                jdbc.update("UPDATE static_images SET content_type = ?, image_data = ? WHERE image_key = ?", "image/png", image, key)
            }
            if (key.startsWith("item-") || key.startsWith("hotbar-")) cache?.removeStaticImage(key)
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
