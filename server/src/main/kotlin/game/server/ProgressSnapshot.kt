package game.server

import game.server.entities.Player
import game.server.entities.PlayerAttributes
import game.server.entities.PlayerSkills
import game.server.world.entities.SimPlayer

/** Неизменяемый снимок компонентов состояния игрока для точечного сравнения и записи. */
internal data class ProgressSnapshot(
    val gold: Int,
    val hp: Int,
    val legWound: Float,
    val armWound: Float,
    val legBleed: Float,
    val armBleed: Float,
    val legBleedRate: Float,
    val armBleedRate: Float,
    val xp: Int,
    val level: Int,
    val questStep: Int,
    val questCount: Int,
    val bellQuest: Int,
    val laboratory: Int,
    val wardrobe: Int,
    val pistolLoaded: Boolean,
    val swordDurability: Int,
    val pistolDurability: Int,
    val attributes: PlayerAttributes,
    val skills: PlayerSkills,
) {
    fun changedMask(previous: ProgressSnapshot?): Int {
        if (previous == null) return MASK_ALL
        var mask = 0
        if (gold != previous.gold) mask = mask or MASK_WALLET
        if (hp != previous.hp) mask = mask or MASK_VITALS
        if (legWound != previous.legWound || armWound != previous.armWound ||
            legBleed != previous.legBleed || armBleed != previous.armBleed ||
            legBleedRate != previous.legBleedRate || armBleedRate != previous.armBleedRate
        ) mask = mask or MASK_WOUNDS
        if (xp != previous.xp || level != previous.level) mask = mask or MASK_PROGRESS
        if (questStep != previous.questStep || questCount != previous.questCount ||
            bellQuest != previous.bellQuest || laboratory != previous.laboratory
        ) mask = mask or MASK_QUEST
        if (wardrobe != previous.wardrobe || pistolLoaded != previous.pistolLoaded ||
            swordDurability != previous.swordDurability || pistolDurability != previous.pistolDurability
        ) mask = mask or MASK_GEAR
        if (attributes != previous.attributes) mask = mask or MASK_ATTRIBUTES
        if (skills != previous.skills) mask = mask or MASK_SKILLS
        return mask
    }

    companion object {
        const val MASK_WALLET = 1
        const val MASK_VITALS = 1 shl 1
        const val MASK_WOUNDS = 1 shl 2
        const val MASK_PROGRESS = 1 shl 3
        const val MASK_QUEST = 1 shl 4
        const val MASK_GEAR = 1 shl 5
        const val MASK_ATTRIBUTES = 1 shl 6
        const val MASK_SKILLS = 1 shl 7
        const val MASK_ALL = 255

        fun fromSim(p: SimPlayer) = ProgressSnapshot(
            gold = p.gold,
            hp = p.hp,
            legWound = p.wounds.legSeconds,
            armWound = p.wounds.armSeconds,
            legBleed = p.wounds.legBleedSeconds,
            armBleed = p.wounds.armBleedSeconds,
            legBleedRate = p.wounds.legBleedRate,
            armBleedRate = p.wounds.armBleedRate,
            xp = p.xp,
            level = p.level,
            questStep = p.adventure.questStep,
            questCount = p.adventure.questCount,
            bellQuest = p.bellQuest,
            laboratory = p.laboratory,
            wardrobe = p.wardrobe.code,
            pistolLoaded = p.pistolLoaded,
            swordDurability = game.shared.Durability.clamp(p.swordDurability),
            pistolDurability = game.shared.Durability.clamp(p.pistolDurability),
            attributes = PlayerAttributes.from(p.progress),
            skills = PlayerSkills.from(p.progress),
        )

        fun fromDb(p: Player) = ProgressSnapshot(
            gold = p.gold,
            hp = p.hp,
            legWound = p.legWound,
            armWound = p.armWound,
            legBleed = p.legBleed,
            armBleed = p.armBleed,
            legBleedRate = p.legBleedRate,
            armBleedRate = p.armBleedRate,
            xp = p.xp,
            level = p.level,
            questStep = p.questStep,
            questCount = p.questCount,
            bellQuest = p.bellQuest,
            laboratory = p.laboratory,
            wardrobe = p.wardrobe,
            pistolLoaded = p.pistolLoaded,
            swordDurability = p.swordDurability,
            pistolDurability = p.pistolDurability,
            attributes = p.attributes,
            skills = p.skills,
        )
    }
}
