package game.server.entities

import game.shared.Attribute
import game.shared.CharacterProgress
import game.shared.Skill
import game.shared.SkillProgress

data class PlayerAttributes(
    val strength: Int = 1,
    val dexterity: Int = 1,
    val intellect: Int = 1,
    val arcaneKnowledge: Int = 1,
    val enlightenment: Int = 1,
    val charisma: Int = 1,
    val readBooks: Int = 0,
    val conscience: Int = 0,
    val righteousness: Int = 0,
) {
    companion object {
        fun from(progress: CharacterProgress) = PlayerAttributes(
            strength = progress.attribute(Attribute.STRENGTH),
            dexterity = progress.attribute(Attribute.DEXTERITY),
            intellect = progress.attribute(Attribute.INTELLECT),
            arcaneKnowledge = progress.attribute(Attribute.ARCANE_KNOWLEDGE),
            enlightenment = progress.attribute(Attribute.ENLIGHTENMENT),
            charisma = progress.attribute(Attribute.CHARISMA),
            readBooks = progress.readBooks,
            conscience = progress.conscience,
            righteousness = progress.righteousness,
        )
    }
}

data class PlayerSkills(
    val oneHanded: Int = 0,
    val oneHandedXp: Int = 0,
    val oneHandedReserve: Int = 0,
    val twoHanded: Int = 0,
    val twoHandedXp: Int = 0,
    val twoHandedReserve: Int = 0,
    val pistols: Int = 0,
    val pistolsXp: Int = 0,
    val pistolsReserve: Int = 0,
    val longGuns: Int = 0,
    val longGunsXp: Int = 0,
    val longGunsReserve: Int = 0,
    val stealth: Int = 0,
    val stealthXp: Int = 0,
    val stealthReserve: Int = 0,
    val lockpicking: Int = 0,
    val lockpickingXp: Int = 0,
    val lockpickingReserve: Int = 0,
    val hardiness: Int = 0,
    val hardinessXp: Int = 0,
    val hardinessReserve: Int = 0,
    val eloquence: Int = 0,
    val eloquenceXp: Int = 0,
    val eloquenceReserve: Int = 0,
    val trade: Int = 0,
    val tradeXp: Int = 0,
    val tradeReserve: Int = 0,
    val brewing: Int = 0,
    val brewingXp: Int = 0,
    val brewingReserve: Int = 0,
    val lightArmor: Int = 0,
    val lightArmorXp: Int = 0,
    val lightArmorReserve: Int = 0,
    val mediumArmor: Int = 0,
    val mediumArmorXp: Int = 0,
    val mediumArmorReserve: Int = 0,
    val alchemicalProtection: Int = 0,
    val alchemicalProtectionXp: Int = 0,
    val alchemicalProtectionReserve: Int = 0,
    val riding: Int = 0,
    val ridingXp: Int = 0,
    val ridingReserve: Int = 0,
    val bombs: Int = 0,
    val bombsXp: Int = 0,
    val bombsReserve: Int = 0,
    val gathering: Int = 0,
    val gatheringXp: Int = 0,
    val gatheringReserve: Int = 0,
    val engineering: Int = 0,
    val engineeringXp: Int = 0,
    val engineeringReserve: Int = 0,
) {
    companion object {
        fun from(progress: CharacterProgress) = PlayerSkills(
            oneHanded = progress.skillLevel(Skill.ONE_HANDED),
            oneHandedXp = progress.partialExperience(Skill.ONE_HANDED),
            oneHandedReserve = progress.bufferedExperience(Skill.ONE_HANDED),
            twoHanded = progress.skillLevel(Skill.TWO_HANDED),
            twoHandedXp = progress.partialExperience(Skill.TWO_HANDED),
            twoHandedReserve = progress.bufferedExperience(Skill.TWO_HANDED),
            pistols = progress.skillLevel(Skill.PISTOLS),
            pistolsXp = progress.partialExperience(Skill.PISTOLS),
            pistolsReserve = progress.bufferedExperience(Skill.PISTOLS),
            longGuns = progress.skillLevel(Skill.LONG_GUNS),
            longGunsXp = progress.partialExperience(Skill.LONG_GUNS),
            longGunsReserve = progress.bufferedExperience(Skill.LONG_GUNS),
            stealth = progress.skillLevel(Skill.STEALTH),
            stealthXp = progress.partialExperience(Skill.STEALTH),
            stealthReserve = progress.bufferedExperience(Skill.STEALTH),
            lockpicking = progress.skillLevel(Skill.LOCKPICKING),
            lockpickingXp = progress.partialExperience(Skill.LOCKPICKING),
            lockpickingReserve = progress.bufferedExperience(Skill.LOCKPICKING),
            hardiness = progress.skillLevel(Skill.HARDINESS),
            hardinessXp = progress.partialExperience(Skill.HARDINESS),
            hardinessReserve = progress.bufferedExperience(Skill.HARDINESS),
            eloquence = progress.skillLevel(Skill.ELOQUENCE),
            eloquenceXp = progress.partialExperience(Skill.ELOQUENCE),
            eloquenceReserve = progress.bufferedExperience(Skill.ELOQUENCE),
            trade = progress.skillLevel(Skill.TRADE),
            tradeXp = progress.partialExperience(Skill.TRADE),
            tradeReserve = progress.bufferedExperience(Skill.TRADE),
            brewing = progress.skillLevel(Skill.BREWING),
            brewingXp = progress.partialExperience(Skill.BREWING),
            brewingReserve = progress.bufferedExperience(Skill.BREWING),
            lightArmor = progress.skillLevel(Skill.LIGHT_ARMOR),
            lightArmorXp = progress.partialExperience(Skill.LIGHT_ARMOR),
            lightArmorReserve = progress.bufferedExperience(Skill.LIGHT_ARMOR),
            mediumArmor = progress.skillLevel(Skill.MEDIUM_ARMOR),
            mediumArmorXp = progress.partialExperience(Skill.MEDIUM_ARMOR),
            mediumArmorReserve = progress.bufferedExperience(Skill.MEDIUM_ARMOR),
            alchemicalProtection = progress.skillLevel(Skill.ALCHEMICAL_PROTECTION),
            alchemicalProtectionXp = progress.partialExperience(Skill.ALCHEMICAL_PROTECTION),
            alchemicalProtectionReserve = progress.bufferedExperience(Skill.ALCHEMICAL_PROTECTION),
            riding = progress.skillLevel(Skill.RIDING),
            ridingXp = progress.partialExperience(Skill.RIDING),
            ridingReserve = progress.bufferedExperience(Skill.RIDING),
            bombs = progress.skillLevel(Skill.BOMBS),
            bombsXp = progress.partialExperience(Skill.BOMBS),
            bombsReserve = progress.bufferedExperience(Skill.BOMBS),
            gathering = progress.skillLevel(Skill.GATHERING),
            gatheringXp = progress.partialExperience(Skill.GATHERING),
            gatheringReserve = progress.bufferedExperience(Skill.GATHERING),
            engineering = progress.skillLevel(Skill.ENGINEERING),
            engineeringXp = progress.partialExperience(Skill.ENGINEERING),
            engineeringReserve = progress.bufferedExperience(Skill.ENGINEERING),
        )
    }
}

fun Player.toProgress() = CharacterProgress.restore(
    attributes = Attribute.entries.map {
        when (it) {
            Attribute.STRENGTH -> attributes.strength
            Attribute.DEXTERITY -> attributes.dexterity
            Attribute.INTELLECT -> attributes.intellect
            Attribute.ARCANE_KNOWLEDGE -> attributes.arcaneKnowledge
            Attribute.ENLIGHTENMENT -> attributes.enlightenment
            Attribute.CHARISMA -> attributes.charisma
        }
    },
    skills = Skill.entries.map {
        with(skills) {
            when (it) {
                Skill.ONE_HANDED -> SkillProgress(oneHanded, oneHandedXp, oneHandedReserve)
                Skill.TWO_HANDED -> SkillProgress(twoHanded, twoHandedXp, twoHandedReserve)
                Skill.PISTOLS -> SkillProgress(pistols, pistolsXp, pistolsReserve)
                Skill.LONG_GUNS -> SkillProgress(longGuns, longGunsXp, longGunsReserve)
                Skill.STEALTH -> SkillProgress(stealth, stealthXp, stealthReserve)
                Skill.LOCKPICKING -> SkillProgress(lockpicking, lockpickingXp, lockpickingReserve)
                Skill.HARDINESS -> SkillProgress(hardiness, hardinessXp, hardinessReserve)
                Skill.ELOQUENCE -> SkillProgress(eloquence, eloquenceXp, eloquenceReserve)
                Skill.TRADE -> SkillProgress(trade, tradeXp, tradeReserve)
                Skill.BREWING -> SkillProgress(brewing, brewingXp, brewingReserve)
                Skill.LIGHT_ARMOR -> SkillProgress(lightArmor, lightArmorXp, lightArmorReserve)
                Skill.MEDIUM_ARMOR -> SkillProgress(mediumArmor, mediumArmorXp, mediumArmorReserve)
                Skill.ALCHEMICAL_PROTECTION -> SkillProgress(alchemicalProtection, alchemicalProtectionXp, alchemicalProtectionReserve)
                Skill.RIDING -> SkillProgress(riding, ridingXp, ridingReserve)
                Skill.BOMBS -> SkillProgress(bombs, bombsXp, bombsReserve)
                Skill.GATHERING -> SkillProgress(gathering, gatheringXp, gatheringReserve)
                Skill.ENGINEERING -> SkillProgress(engineering, engineeringXp, engineeringReserve)
            }
        }
    },
    readBooks = attributes.readBooks,
    conscience = attributes.conscience,
    righteousness = attributes.righteousness,
)

fun Player.withProgress(progress: CharacterProgress) = copy(
    attributes = PlayerAttributes.from(progress),
    skills = PlayerSkills.from(progress),
)
