package game.shared

object WorldRules {
    const val CITY_GUARD_TYPE = "city_guard"
    const val TOWN_RESIDENT_TYPE = "town_resident"
    const val CAT_TYPE = "cat"
    const val DOG_TYPE = "city_dog"
    const val CHICKEN_TYPE = "city_chicken"
    const val CREEP_TYPE = "creep"
    const val ATTACK_COOLDOWN = 0.5f
    /** Доли длительности взмаха: замах, момент попадания, начало связки и восстановление. */
    const val SWORD_WINDUP_FRACTION = 0.29f
    const val SWORD_CONTACT_FRACTION = 0.5f
    const val SWORD_LINK_FRACTION = 0.68f
    /** Пауза между взмахами, после которой серия начинается заново с первого удара. */
    const val SWORD_CHAIN_RESET_SECONDS = 0.95f
    const val SWORD_CONTACT_SECONDS = ATTACK_COOLDOWN * SWORD_CONTACT_FRACTION
    /** 120 degree forward arc. Round remaining damage up so a hit always costs at least one HP. */
    fun facingAttack(yaw: Float, dx: Float, dz: Float): Boolean {
        val forward = dx * kotlin.math.sin(yaw) - dz * kotlin.math.cos(yaw)
        return forward >= 0.5f * kotlin.math.sqrt(dx*dx + dz*dz)
    }

    fun blockedDamage(damage: Int, yaw: Float, dx: Float, dz: Float, stance: CombatStance = CombatStance.NEUTRAL): Int =
        if (facingAttack(yaw, dx, dz)) blockedDamage(damage, stance) else 0

    internal fun blockedDamage(damage: Int, stance: CombatStance = CombatStance.NEUTRAL) =
        StanceRules.blockedDamage(damage, stance)

    const val INTERACTION_RANGE = 3f

    fun distanceSquared(dx: Float, dy: Float, dz: Float) = dx * dx + dy * dy + dz * dz
}
