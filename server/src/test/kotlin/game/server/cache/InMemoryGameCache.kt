package game.server.cache

/** Тестовый двойник Redis-кэша: хранит значения в памяти процесса. */
class InMemoryGameCache : GameCache {
    val sessions = HashMap<String, CachedSession>()
    var catalog: List<CachedShopItem>? = null
    val images = HashMap<String, CachedImage>()
    var manifest: String? = null

    override fun sessionByToken(token: String): CachedSession? = sessions[token]
    override fun putSession(token: String, session: CachedSession) {
        sessions[token] = session
    }
    override fun removeSession(token: String) {
        sessions.remove(token)
    }

    override fun shopCatalog(): List<CachedShopItem>? = catalog
    override fun putShopCatalog(items: List<CachedShopItem>) {
        catalog = items
    }

    override fun staticImage(key: String): CachedImage? = images[key]
    override fun removeStaticImage(key: String) { images.remove(key) }
    override fun putStaticImage(key: String, image: CachedImage) {
        images[key] = image
    }

    override fun updateManifest(): String? = manifest
    override fun putUpdateManifest(manifest: String) {
        this.manifest = manifest
    }
}
