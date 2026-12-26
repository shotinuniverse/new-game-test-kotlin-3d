package game.client

import game.shared.GameItems
import game.shared.SkillBook
import game.shared.WorldSnapshot
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** Bind a type, never an inventory row: the server replaces temporary IDs and consumes one row at a time. */
internal class QuickBelt(private val file: Path? = null, private val warn: (String) -> Unit = {}) {
    companion object {
        const val SIZE = 10
        val pockets = 2 until SIZE

        fun assignable(type: String) = GameItems.isConsumable(type) ||
            type == GameItems.PISTOL_AMMO || SkillBook.forItem(type) != null

        fun profile(endpoint: URI, playerId: Long): Path {
            val server = "${endpoint.scheme}_${endpoint.host}_${endpoint.port}".replace(Regex("[^A-Za-z0-9._-]"), "_")
            return Path.of(System.getProperty("user.home"), ".game-client", "belts", "$server-$playerId.txt")
        }
    }

    private val types = arrayOfNulls<String>(SIZE)
    private var supplies = emptyMap<String, BagStack>()

    init {
        types[0] = GameItems.SWORD
        types[1] = GameItems.PISTOL
        if (file != null && Files.isRegularFile(file)) {
            runCatching {
                Files.readAllLines(file).take(pockets.count()).forEachIndexed { i, type ->
                    if (assignable(type) && type !in types) types[i + 2] = type
                }
            }.onFailure { warn("Не удалось прочитать раскладку пояса") }
        }
    }

    operator fun get(slot: Int) = types[slot]
    fun slotOf(type: String) = types.indexOf(type).takeIf { it in pockets }
    fun supply(type: String) = supplies[type]

    fun refresh(frame: WorldSnapshot) {
        supplies = BagView.stacks(frame.inventory, frame.shop, BagCategory.ALL, BagSort.NAME)
            .filter { assignable(it.item?.type.orEmpty()) }.associateBy { it.item!!.type }
    }

    fun assign(slot: Int, type: String) {
        if (slot !in pockets || !assignable(type) || types[slot] == type) return
        slotOf(type)?.let { types[it] = null }
        types[slot] = type
        save()
    }

    fun swap(from: Int, to: Int) {
        if (from !in pockets || to !in pockets || from == to) return
        val old = types[from]
        types[from] = types[to]
        types[to] = old
        save()
    }

    fun clear(slot: Int) {
        if (slot !in pockets || types[slot] == null) return
        types[slot] = null
        save()
    }

    private fun save() {
        val target = file ?: return
        runCatching {
            Files.createDirectories(target.parent)
            val temp = Files.createTempFile(target.parent, "belt-", ".tmp")
            try {
                Files.write(temp, pockets.map { types[it].orEmpty() })
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(temp)
            }
        }.onFailure { warn("Не удалось сохранить раскладку пояса") }
    }
}
