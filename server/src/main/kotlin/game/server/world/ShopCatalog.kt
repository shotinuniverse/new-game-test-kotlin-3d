package game.server.world

import game.server.cache.CachedShopItem
import game.server.cache.GameCache
import game.server.repositories.ItemRepository
import game.server.world.entities.SimShopItem

internal class ShopCatalog(
    private val itemRepo: ItemRepository,
    private val cache: GameCache?,
) {
    // Каталог лавки читается из базы один раз: товары не меняются, а снимок строится часто
    @Volatile private var shopCache: List<SimShopItem>? = null

    private fun loadShopCatalog(): List<SimShopItem> =
        cache?.shopCatalog()?.map { SimShopItem(it.id, it.type, it.name, it.price) }
            ?: itemRepo.findAll()
                .map { SimShopItem(it.id, it.type, it.name, it.price) }
                .also { loaded ->
                    cache?.putShopCatalog(loaded.map { CachedShopItem(it.id, it.type, it.name, it.price) })
                }

    fun shopItems(): List<SimShopItem> =
        shopCache ?: synchronized(this) {
            shopCache ?: loadShopCatalog().also { shopCache = it }
        }

    @Synchronized
    fun clear() {
        shopCache = null
    }
}
