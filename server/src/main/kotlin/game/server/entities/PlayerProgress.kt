package game.server.entities

import game.shared.Attribute
import game.shared.CharacterProgress
import game.shared.Skill
import game.shared.SkillProgress
import jakarta.persistence.Column
import jakarta.persistence.Embeddable

@Embeddable
data class PlayerAttributes(
    @Column(table = "player_attributes", name = "strength", nullable = false) val strength: Int = 1,
    @Column(table = "player_attributes", name = "dexterity", nullable = false) val dexterity: Int = 1,
    @Column(table = "player_attributes", name = "intellect", nullable = false) val intellect: Int = 1,
    @Column(table = "player_attributes", name = "arcane_knowledge", nullable = false) val arcaneKnowledge: Int = 1,
    @Column(table = "player_attributes", name = "enlightenment", nullable = false) val enlightenment: Int = 1,
    @Column(table = "player_attributes", name = "charisma", nullable = false) val charisma: Int = 1,
    @Column(table = "player_attributes", name = "read_books", nullable = false) val readBooks: Int = 0,
    @Column(table = "player_attributes", name = "conscience", nullable = false) val conscience: Int = 0,
    @Column(table = "player_attributes", name = "righteousness", nullable = false) val righteousness: Int = 0,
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

@Embeddable
data class PlayerSkills(
    @Column(table = "player_skills", name = "one_handed", nullable = false) val oneHanded: Int = 0,
    @Column(table = "player_skills", name = "one_handed_xp", nullable = false) val oneHandedXp: Int = 0,
    @Column(table = "player_skills", name = "one_handed_reserve", nullable = false) val oneHandedReserve: Int = 0,
    @Column(table = "player_skills", name = "two_handed", nullable = false) val twoHanded: Int = 0,
    @Column(table = "player_skills", name = "two_handed_xp", nullable = false) val twoHandedXp: Int = 0,
    @Column(table = "player_skills", name = "two_handed_reserve", nullable = false) val twoHandedReserve: Int = 0,
    @Column(table = "player_skills", name = "pistols", nullable = false) val pistols: Int = 0,
    @Column(table = "player_skills", name = "pistols_xp", nullable = false) val pistolsXp: Int = 0,
    @Column(table = "player_skills", name = "pistols_reserve", nullable = false) val pistolsReserve: Int = 0,
    @Column(table = "player_skills", name = "long_guns", nullable = false) val longGuns: Int = 0,
    @Column(table = "player_skills", name = "long_guns_xp", nullable = false) val longGunsXp: Int = 0,
    @Column(table = "player_skills", name = "long_guns_reserve", nullable = false) val longGunsReserve: Int = 0,
    @Column(table = "player_skills", name = "stealth", nullable = false) val stealth: Int = 0,
    @Column(table = "player_skills", name = "stealth_xp", nullable = false) val stealthXp: Int = 0,
    @Column(table = "player_skills", name = "stealth_reserve", nullable = false) val stealthReserve: Int = 0,
    @Column(table = "player_skills", name = "lockpicking", nullable = false) val lockpicking: Int = 0,
    @Column(table = "player_skills", name = "lockpicking_xp", nullable = false) val lockpickingXp: Int = 0,
    @Column(table = "player_skills", name = "lockpicking_reserve", nullable = false) val lockpickingReserve: Int = 0,
    @Column(table = "player_skills", name = "hardiness", nullable = false) val hardiness: Int = 0,
    @Column(table = "player_skills", name = "hardiness_xp", nullable = false) val hardinessXp: Int = 0,
    @Column(table = "player_skills", name = "hardiness_reserve", nullable = false) val hardinessReserve: Int = 0,
    @Column(table = "player_skills", name = "eloquence", nullable = false) val eloquence: Int = 0,
    @Column(table = "player_skills", name = "eloquence_xp", nullable = false) val eloquenceXp: Int = 0,
    @Column(table = "player_skills", name = "eloquence_reserve", nullable = false) val eloquenceReserve: Int = 0,
    @Column(table = "player_skills", name = "trade", nullable = false) val trade: Int = 0,
    @Column(table = "player_skills", name = "trade_xp", nullable = false) val tradeXp: Int = 0,
    @Column(table = "player_skills", name = "trade_reserve", nullable = false) val tradeReserve: Int = 0,
    @Column(table = "player_skills", name = "brewing", nullable = false) val brewing: Int = 0,
    @Column(table = "player_skills", name = "brewing_xp", nullable = false) val brewingXp: Int = 0,
    @Column(table = "player_skills", name = "brewing_reserve", nullable = false) val brewingReserve: Int = 0,
    @Column(table = "player_skills", name = "light_armor", nullable = false) val lightArmor: Int = 0,
    @Column(table = "player_skills", name = "light_armor_xp", nullable = false) val lightArmorXp: Int = 0,
    @Column(table = "player_skills", name = "light_armor_reserve", nullable = false) val lightArmorReserve: Int = 0,
    @Column(table = "player_skills", name = "medium_armor", nullable = false) val mediumArmor: Int = 0,
    @Column(table = "player_skills", name = "medium_armor_xp", nullable = false) val mediumArmorXp: Int = 0,
    @Column(table = "player_skills", name = "medium_armor_reserve", nullable = false) val mediumArmorReserve: Int = 0,
    @Column(table = "player_skills", name = "alchemical_protection", nullable = false) val alchemicalProtection: Int = 0,
    @Column(table = "player_skills", name = "alchemical_protection_xp", nullable = false) val alchemicalProtectionXp: Int = 0,
    @Column(table = "player_skills", name = "alchemical_protection_reserve", nullable = false) val alchemicalProtectionReserve: Int = 0,
    @Column(table = "player_skills", name = "riding", nullable = false) val riding: Int = 0,
    @Column(table = "player_skills", name = "riding_xp", nullable = false) val ridingXp: Int = 0,
    @Column(table = "player_skills", name = "riding_reserve", nullable = false) val ridingReserve: Int = 0,
    @Column(table = "player_skills", name = "bombs", nullable = false) val bombs: Int = 0,
    @Column(table = "player_skills", name = "bombs_xp", nullable = false) val bombsXp: Int = 0,
    @Column(table = "player_skills", name = "bombs_reserve", nullable = false) val bombsReserve: Int = 0,
    @Column(table = "player_skills", name = "gathering", nullable = false) val gathering: Int = 0,
    @Column(table = "player_skills", name = "gathering_xp", nullable = false) val gatheringXp: Int = 0,
    @Column(table = "player_skills", name = "gathering_reserve", nullable = false) val gatheringReserve: Int = 0,
    @Column(table = "player_skills", name = "engineering", nullable = false) val engineering: Int = 0,
    @Column(table = "player_skills", name = "engineering_xp", nullable = false) val engineeringXp: Int = 0,
    @Column(table = "player_skills", name = "engineering_reserve", nullable = false) val engineeringReserve: Int = 0,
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
