package game.server.world

import java.security.SecureRandom

internal class CombatRolls {
    private val random = SecureRandom()
    // Отдельный бросок для исхода выстрела: тесты могут сделать его воспроизводимым.
    var fireRoll: () -> Float = { random.nextFloat() }
    var woundChanceRoll: () -> Float = { random.nextFloat() }
    var woundKindRoll: () -> Float = { random.nextFloat() }
    var bleedChanceRoll: () -> Float = { random.nextFloat() }
    var bleedKindRoll: () -> Float = { random.nextFloat() }
    var worsenRoll: () -> Float = { random.nextFloat() }
    var swordHitRoll: () -> Float = { random.nextFloat() }
}
