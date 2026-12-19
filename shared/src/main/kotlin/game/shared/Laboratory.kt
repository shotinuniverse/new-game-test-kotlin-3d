package game.shared

object Laboratory {
    const val GUARDIAN = 1004L
    const val UNSTARTED = 0
    const val BRIEFED = 1
    const val SAMPLED = 2
    const val CONNECTED = 3
    const val SOLD = 4

    enum class Station(val id: Long, val x: Float, val z: Float) {
        KEEPER(2100,13f,6f),
        SAMPLE(2101,13f,10f),
        RETORT(2102,16f,10f),
        BUYER(2103,16f,6f);

        fun near(x: Float, y: Float, z: Float) =
            WorldRules.distanceSquared(this.x-x,Terrain.height(this.x,this.z)-y,this.z-z) <= 2.1f*2.1f
    }

    fun next(stage: Int, station: Station, guardianDefeated: Boolean) = when {
        stage == UNSTARTED && station == Station.KEEPER -> BRIEFED
        stage == BRIEFED && station == Station.SAMPLE && guardianDefeated -> SAMPLED
        stage == SAMPLED && station == Station.RETORT -> CONNECTED
        stage == SAMPLED && station == Station.BUYER -> SOLD
        else -> stage
    }

    fun journal(stage: Int) = when (stage) {
        BRIEFED -> "Лаборант: одолей сторожа и забери образцы из шкафа."
        SAMPLED -> "Нагрей образец в реторте или продай оба скупщику."
        CONNECTED -> "Лаборант: второй образец нагрелся сам. Связь доказана."
        SOLD -> "Лаборант: образцы разошлись по рукам. Опыт закрыт."
        else -> "Поговори с лаборантом у лагеря."
    }
}
