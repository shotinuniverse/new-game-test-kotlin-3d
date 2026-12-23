package game.client

import game.shared.WorldTime

/**
 * Uniform block shared by the sky, terrain and water shaders for the current world time.
 * Defaults reproduce the old fixed studio light so render tests stay deterministic; the live
 * window calls update() every frame and the sun actually travels from east to west.
 */
internal object SkyCycle {
    var sunX = -0.3636f
    var sunY = 0.225f
    var sunZ = -0.8929f
    var moonX = 0.35f
    var moonY = -0.5f
    var moonZ = 0.79f
    var moonPhase = 0.5f

    fun reset() {
        sunX = -0.3636f; sunY = 0.225f; sunZ = -0.8929f
        moonX = 0.35f; moonY = -0.5f; moonZ = 0.79f
        moonPhase = 0.5f
    }

    fun update(millis: Long) {
        val s = WorldTime.sunDirection(millis)
        val m = WorldTime.moonDirection(millis)
        sunX = s.x; sunY = s.y; sunZ = s.z
        moonX = m.x; moonY = m.y; moonZ = m.z
        moonPhase = WorldTime.moonPhase(millis)
    }
}
