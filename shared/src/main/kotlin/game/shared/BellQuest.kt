package game.shared

object BellQuest {
    const val TITLE = "Звон пустой колокольни"
    const val SEARCH = 1
    const val FOUND = 2
    const val DONE = 3
    const val XP = 50

    enum class Target(override val id: Long, override val x: Float, override val z: Float) : QuestInteraction {
        PRIEST(2200,0f,52f), CLAPPER(2201,-3f,-17f);

        override fun advance(stage: Int, guardianDefeated: Boolean): QuestChange? {
            val next = next(stage, this)
            if (next == stage) return null
            return QuestChange(next, xp = if (next == DONE) XP else 0)
        }

        override fun near(px: Float, py: Float, pz: Float) =
            WorldRules.distanceSquared(px-x,py-Terrain.walkingHeight(x,z),pz-z) <= 2f*2f &&
                (if (this == PRIEST) pz in 49.2f..52.8f else Terrain.onPier(px,pz))
    }

    fun next(stage: Int, target: Target) = when {
        stage == 0 && target == Target.PRIEST -> SEARCH
        stage == SEARCH && target == Target.CLAPPER -> FOUND
        stage == FOUND && target == Target.PRIEST -> DONE
        else -> stage
    }

    fun objective(stage: Int) = when (stage) {
        SEARCH -> "Найти язык колокола на дальнем конце причала"
        FOUND -> "Отнести язык колокола отцу Матвею в церковь"
        DONE -> "Выполнено · получено $XP опыта"
        else -> "Поговорить с отцом Матвеем в церкви"
    }

    fun message(stage: Int) = when (stage) {
        SEARCH -> "Матвей — Колокол звонит без языка. Найди язык на причале."
        FOUND -> "На бронзе выбито твоё имя. Вернись к отцу Матвею."
        DONE -> "Матвей — Слышишь? Теперь звон идёт из тебя.  +$XP опыта"
        else -> objective(stage)
    }
}
