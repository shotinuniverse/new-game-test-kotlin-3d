package game.client

import game.shared.Attribute
import game.shared.CharacterProgress
import game.shared.Skill

internal data class ProgressSoundCues(
    val attributes: List<Attribute> = emptyList(),
    val skills: List<Skill> = emptyList(),
)

/**
 * Compares immutable progress snapshots and returns only upward changes worth voicing.
 * The first snapshot is a silent baseline: logging in or switching characters is not a reward.
 */
internal class ProgressSoundTracker {
    private var previous: CharacterProgress? = null

    fun reset() {
        previous = null
    }

    fun advance(current: CharacterProgress?): ProgressSoundCues {
        val old = previous
        previous = current
        if (old == null || current == null || old == current) return ProgressSoundCues()
        val attributes = Attribute.entries.filter { current.attribute(it) > old.attribute(it) }
        val skills = Skill.entries.filter { skill ->
            current.skillStage(skill).ordinal > old.skillStage(skill).ordinal ||
                current.skillCap(skill) > old.skillCap(skill)
        }
        return ProgressSoundCues(attributes, skills)
    }
}
