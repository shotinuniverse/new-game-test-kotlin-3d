package game.client

import game.shared.WorldRules

/** One buffered press, one impact per swing. Times are in simulation seconds. */
internal class SwordCombo {
    private var age = Float.POSITIVE_INFINITY
    private var queued = false
    private var pending = false
    var swingSerial = 0L
        private set
    var linkedFromPrevious = false
        private set
    var linking = false
        private set
    var stage = 0
        private set
    val cooldown get() = (WorldRules.ATTACK_COOLDOWN - age).coerceAtLeast(0f)
    val progress get() = if (stage != 0 && cooldown > 0f) age / WorldRules.ATTACK_COOLDOWN else 0f

    fun press(canStart: () -> Boolean = { true }) {
        if (cooldown > 0f) queued = true else if (canStart()) start()
    }

    private fun start() {
        swingSerial++
        linkedFromPrevious = linking
        linking = false
        stage = if (age > 0.95f) 1 else stage % 3 + 1
        age = 0f
        queued = false
        pending = true
    }

    fun cancel() {
        stage = 0
        linkedFromPrevious = false
        linking = false
        queued = false
        pending = false
    }

    fun reset() {
        age = Float.POSITIVE_INFINITY
        cancel()
    }

    fun advance(dt: Float, held: Boolean = false, canStart: () -> Boolean = { true }): Boolean {
        val previous = progress
        age += dt
        if (cooldown == 0f) linkedFromPrevious = false
        // Commit at follow-through so a late press never changes an existing pose abruptly.
        if (stage == 2 && previous < 0.68f && progress >= 0.68f && (queued || held)) {
            linking = true
            queued = true
        }
        val impact = pending && age >= WorldRules.ATTACK_COOLDOWN * 0.5f
        if (impact) pending = false
        if (queued && cooldown == 0f) {
            if (canStart()) start() else {
                queued = false
                linking = false
            }
        }
        return impact
    }
}
