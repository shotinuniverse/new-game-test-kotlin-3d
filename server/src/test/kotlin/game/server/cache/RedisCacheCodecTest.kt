package game.server.cache

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration

class RedisCacheCodecTest {
    @Test
    fun `session and catalog values survive encoding`() {
        val session = CachedSession(42, "Герой\tс пробелом")
        assertEquals(session, CacheCodec.decodeSession(CacheCodec.encodeSession(session)))

        val catalog = listOf(
            CachedShopItem(1, "armor", "Броня", 100),
            CachedShopItem(2, "potion", "Зелье здоровья", 50),
        )
        assertEquals(catalog, CacheCodec.decodeShop(CacheCodec.encodeShop(catalog)))
        assertEquals(emptyList<CachedShopItem>(), CacheCodec.decodeShop(""))
    }

    @Test
    fun `binary static image survives encoding`() {
        val image = CachedImage("image/png", byteArrayOf(0, 1, 2, 127, -1, -128))
        val restored = CacheCodec.decodeImage(CacheCodec.encodeImage(image))
        assertEquals("image/png", restored?.contentType)
        assertArrayEquals(image.bytes, restored?.bytes)
    }

    @Test
    fun `cache without redis client silently falls back`() {
        val cache = RedisGameCache(
            redis = null,
            enabled = true,
            sessionTtl = Duration.ofHours(1),
            catalogTtl = Duration.ofHours(24),
            imageTtl = Duration.ofHours(24),
            manifestTtl = Duration.ofSeconds(30),
        )
        assertNull(cache.sessionByToken("token"))
        assertNull(cache.shopCatalog())
        assertNull(cache.staticImage("heart-hp"))
        assertNull(cache.updateManifest())
        cache.putSession("token", CachedSession(1, "Guest"))
        cache.removeSession("token")
    }

    @Test
    fun `invalid cached values are ignored`() {
        assertNull(CacheCodec.decodeSession("broken"))
        assertNull(CacheCodec.decodeShop("bad\tline"))
        assertNull(CacheCodec.decodeImage("no-separator"))
    }
}
