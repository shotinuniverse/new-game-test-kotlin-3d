package game.server.cache

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Redis-кэш с мягким отключением: если сервер Redis не запущен или пропал,
 * ошибка не ломает игру, а повторные попытки на время затихают.
 */
@Component
class RedisGameCache(
    private val redis: StringRedisTemplate? = null,
    @param:Value("\${game.redis.enabled:true}") private val enabled: Boolean = true,
    @param:Value("\${game.redis.session-ttl:1h}") private val sessionTtl: Duration = Duration.ofHours(1),
    @param:Value("\${game.redis.catalog-ttl:24h}") private val catalogTtl: Duration = Duration.ofHours(24),
    @param:Value("\${game.redis.static-image-ttl:24h}") private val imageTtl: Duration = Duration.ofHours(24),
    @param:Value("\${game.redis.manifest-ttl:30s}") private val manifestTtl: Duration = Duration.ofSeconds(30),
) : GameCache {
    private val unavailableUntil = AtomicLong(0)
    private val outageReported = AtomicBoolean(false)
    private val pendingImageRemovals = ConcurrentHashMap.newKeySet<String>()

    override fun sessionByToken(token: String): CachedSession? =
        read(SESSION_PREFIX + token)?.let(CacheCodec::decodeSession)

    override fun putSession(token: String, session: CachedSession) =
        write(SESSION_PREFIX + token, CacheCodec.encodeSession(session), sessionTtl)

    override fun removeSession(token: String) {
        useRedis { template ->
            template.delete(SESSION_PREFIX + token)
            true
        }
    }

    override fun shopCatalog(): List<CachedShopItem>? =
        read(CATALOG_KEY)?.let(CacheCodec::decodeShop)

    override fun putShopCatalog(items: List<CachedShopItem>) =
        write(CATALOG_KEY, CacheCodec.encodeShop(items), catalogTtl)

    override fun staticImage(key: String): CachedImage? {
        flushPendingImageRemovals()
        if (key in pendingImageRemovals) return null
        return read(IMAGE_PREFIX + key)?.let(CacheCodec::decodeImage)
    }

    override fun putStaticImage(key: String, image: CachedImage) {
        flushPendingImageRemovals()
        if (key in pendingImageRemovals) return
        write(IMAGE_PREFIX + key, CacheCodec.encodeImage(image), imageTtl)
    }

    override fun removeStaticImage(key: String) {
        if (!enabled || redis == null) return
        pendingImageRemovals += key
        flushPendingImageRemovals()
    }

    private fun flushPendingImageRemovals() {
        for (key in pendingImageRemovals.toList()) {
            val deleted = useRedis { template ->
                template.delete(IMAGE_PREFIX + key)
                true
            }
            if (deleted == true) pendingImageRemovals.remove(key)
        }
    }

    override fun updateManifest(): String? = read(MANIFEST_KEY)

    override fun putUpdateManifest(manifest: String) =
        write(MANIFEST_KEY, manifest, manifestTtl)

    private fun read(key: String): String? = useRedis { template ->
        template.opsForValue().get(key)
    }

    private fun write(key: String, value: String, ttl: Duration) {
        useRedis { template ->
            template.opsForValue().set(key, value, ttl)
            true
        }
    }

    private fun <T> useRedis(block: (StringRedisTemplate) -> T?): T? {
        val template = redis
        if (!enabled || template == null) return null
        val now = System.nanoTime()
        if (now < unavailableUntil.get()) return null
        return try {
            val result = block(template)
            outageReported.set(false)
            result
        } catch (error: Exception) {
            unavailableUntil.set(System.nanoTime() + OUTAGE_COOLDOWN_NANOS)
            if (outageReported.compareAndSet(false, true)) {
                log.warn("Redis недоступен, кэш временно отключён: {}", error.message)
            }
            null
        }
    }

    private companion object {
        const val SESSION_PREFIX = "game:session:"
        const val CATALOG_KEY = "game:shop:catalog:v24"
        const val IMAGE_PREFIX = "game:static-image:"
        const val MANIFEST_KEY = "game:updates:manifest"
        const val OUTAGE_COOLDOWN_NANOS = 10_000_000_000L
        val log = LoggerFactory.getLogger(RedisGameCache::class.java)
    }
}

/** Текстовый формат значений Redis: без лишних зависимостей и с двоичными байтами в Base64. */
internal object CacheCodec {
    private val encoder = Base64.getEncoder()
    private val decoder = Base64.getDecoder()

    fun encodeSession(session: CachedSession): String =
        "${session.playerId}\t${encode(session.displayName)}"

    fun decodeSession(value: String): CachedSession? {
        val parts = value.split('\t', limit = 2)
        if (parts.size != 2) return null
        val id = parts[0].toLongOrNull() ?: return null
        val name = decode(parts[1]) ?: return null
        return CachedSession(id, name)
    }

    fun encodeShop(items: List<CachedShopItem>): String = items.joinToString("\n") { item ->
        listOf(
            item.id.toString(),
            encode(item.type),
            encode(item.name),
            item.price.toString(),
        ).joinToString("\t")
    }

    fun decodeShop(value: String): List<CachedShopItem>? {
        if (value.isEmpty()) return emptyList()
        return value.split('\n').map { line ->
            val parts = line.split('\t')
            if (parts.size != 4) return null
            val id = parts[0].toLongOrNull() ?: return null
            val type = decode(parts[1]) ?: return null
            val name = decode(parts[2]) ?: return null
            val price = parts[3].toIntOrNull() ?: return null
            CachedShopItem(id, type, name, price)
        }
    }

    fun encodeImage(image: CachedImage): String =
        "${encode(image.contentType)}\n${encoder.encodeToString(image.bytes)}"

    fun decodeImage(value: String): CachedImage? {
        val separator = value.indexOf('\n')
        if (separator < 0) return null
        val contentType = decode(value.substring(0, separator)) ?: return null
        val bytes = runCatching {
            decoder.decode(value.substring(separator + 1))
        }.getOrNull() ?: return null
        return CachedImage(contentType, bytes)
    }

    private fun encode(value: String): String =
        encoder.encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun decode(value: String): String? = runCatching {
        String(decoder.decode(value), StandardCharsets.UTF_8)
    }.getOrNull()
}
