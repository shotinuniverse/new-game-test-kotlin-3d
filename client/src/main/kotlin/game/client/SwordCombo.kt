package game.client

import game.shared.WorldRules

/** One buffered press, one impact per swing. Times are in simulation seconds. */
internal class SwordCombo {
    private var age = Float.POSITIVE_INFINITY
    private var queued = false
    private var pending = false
    private var soundPlayed = true
    var swingSoundDue = false
        private set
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
        stage = if (age > WorldRules.SWORD_CHAIN_RESET_SECONDS) 1 else stage % 3 + 1
        age = 0f
        queued = false
        pending = true
        soundPlayed = false
    }

    fun cancel() {
        age = Float.POSITIVE_INFINITY
        stage = 0
        linkedFromPrevious = false
        linking = false
        queued = false
        pending = false
        soundPlayed = true
        swingSoundDue = false
    }

    fun reset() {
        age = Float.POSITIVE_INFINITY
        cancel()
    }

    fun advance(dt: Float, held: Boolean = false, canStart: () -> Boolean = { true }): Boolean {
        val previousAge = age
        val previous = progress
        age += dt
        if (stage != 0 && !soundPlayed) {
            val soundAt = WorldRules.ATTACK_COOLDOWN * WorldRules.SWORD_WINDUP_FRACTION
            if (age >= soundAt) {
                if (previousAge < soundAt) swingSoundDue = true
                soundPlayed = true
            }
        }
        if (cooldown == 0f) linkedFromPrevious = false
        // Commit at follow-through so a late press never changes an existing pose abruptly.
        if (stage == 2 && previous < WorldRules.SWORD_LINK_FRACTION &&
            progress >= WorldRules.SWORD_LINK_FRACTION && (queued || held)) {
            linking = true
            queued = true
        }
        val impact = pending && age >= WorldRules.SWORD_CONTACT_SECONDS
        if (impact) pending = false
        if (queued && cooldown == 0f) {
            if (canStart()) start() else {
                queued = false
                linking = false
            }
        }
        return impact
    }

    /** Забирает сигнал звука взмаха ровно один раз, когда клинок начинает движение. */
    fun consumeSwingSound(): Boolean {
        val due = swingSoundDue
        swingSoundDue = false
        return due
    }
}
