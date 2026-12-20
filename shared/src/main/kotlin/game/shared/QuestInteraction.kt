package game.shared

/** Rewards apply once, only when moving to a new stage. */
data class QuestChange(val stage: Int, val gold: Int = 0, val xp: Int = 0)

sealed interface QuestInteraction {
    val id: Long
    val x: Float
    val z: Float

    fun near(px: Float, py: Float, pz: Float): Boolean
    fun advance(stage: Int, guardianDefeated: Boolean = false): QuestChange?

    companion object {
        private val byId by lazy {
            buildList<QuestInteraction> {
                addAll(BellQuest.Target.entries)
                addAll(Laboratory.Station.entries)
            }.associateBy { it.id }
        }
        fun find(id: Long): QuestInteraction? = byId[id]
    }
}
