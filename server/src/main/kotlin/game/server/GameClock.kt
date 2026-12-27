package game.server

import java.time.Instant

interface GameClock {
    fun nanoTime(): Long
    fun epochMillis(): Long
    fun instant(): Instant = Instant.ofEpochMilli(epochMillis())
}

internal object SystemGameClock : GameClock {
    override fun nanoTime(): Long = System.nanoTime()
    override fun epochMillis(): Long = System.currentTimeMillis()
}
