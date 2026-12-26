package game.server.cache

/** Данные сессии, которые достаточно хранить в Redis для проверки токена. */
data class CachedSession(
    val playerId: Long,
    val displayName: String,
)

/** Строка каталога предметов — справочник, который меняется редко. */
data class CachedShopItem(
    val id: Long,
    val type: String,
    val name: String,
    val price: Int,
)

/** Статическая картинка из таблицы `static_images`. */
class CachedImage(
    val contentType: String,
    val bytes: ByteArray,
)

/**
 * Слой кэша для сессий, справочника предметов, статических картинок и манифеста обновлений.
 * Реализация может быть недоступна: тогда все методы возвращают null / ничего не делают,
 * а вызывающий код читает данные из БД или файла, как раньше.
 */
interface GameCache {
    fun sessionByToken(token: String): CachedSession?
    fun putSession(token: String, session: CachedSession)
    fun removeSession(token: String)

    fun shopCatalog(): List<CachedShopItem>?
    fun putShopCatalog(items: List<CachedShopItem>)

    fun staticImage(key: String): CachedImage?
    fun putStaticImage(key: String, image: CachedImage)
    fun removeStaticImage(key: String)

    fun updateManifest(): String?
    fun putUpdateManifest(manifest: String)
}
