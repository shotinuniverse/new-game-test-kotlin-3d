package game.shared

object Laboratory {
    const val GUARDIAN = 1004L
    const val UNSTARTED = 0
    const val BRIEFED = 1
    const val SAMPLED = 2
    const val CONNECTED = 3
    const val SOLD = 4
    const val CABINET_UNLOCKED = 5

    enum class Station(val id: Long, val x: Float, val z: Float) {
        KEEPER(2100,11.2f,42.2f),
        SAMPLE(2101,11.2f,46.5f),
        RETORT(2102,6.8f,46.5f),
        BUYER(2103,6.8f,42.2f);

        fun near(x: Float, y: Float, z: Float) =
            WorldCollision.Building.LAB.inside(x,z) &&
            WorldRules.distanceSquared(this.x-x,Terrain.height(this.x,this.z)-y,this.z-z) <= 2.1f*2.1f
    }

    fun next(stage: Int, station: Station, guardianDefeated: Boolean) = when {
        stage == UNSTARTED && station == Station.KEEPER -> BRIEFED
        stage == UNSTARTED && station == Station.SAMPLE && guardianDefeated -> SAMPLED
        station == Station.SAMPLE && (stage == CABINET_UNLOCKED || (stage == BRIEFED && guardianDefeated)) -> SAMPLED
        stage == SAMPLED && station == Station.RETORT -> CONNECTED
        stage == SAMPLED && station == Station.BUYER -> SOLD
        else -> stage
    }

    fun journal(stage: Int) = when (stage) {
        BRIEFED -> "Одолей сторожа с оранжевым кольцом в лагере у реки, западнее озера."
        CABINET_UNLOCKED -> "Сторож повержен. Подойди к шкафу у дальней стены слева и нажми E."
        SAMPLED -> "Нагрей образец в реторте или продай оба скупщику."
        CONNECTED -> "Лаборант: второй образец нагрелся сам. Связь доказана."
        SOLD -> "Лаборант: образцы разошлись по рукам. Опыт закрыт."
        else -> "Лаборатория на восточной стороне городской площади. Поговори с лаборантом."
    }
}
