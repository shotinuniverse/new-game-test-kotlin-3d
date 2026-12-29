package game.shared

/** Строка справочника weapons: свойства вида оружия, общие для всех его экземпляров. */
data class WeaponDefinition(
    val itemId: Long,
    val kind: String,
    val weightG: Int,
    val lengthMm: Int,
    val damage: Int,
    val canBlock: Boolean,
    val modelKey: String,
    val partBxMm: Int,
    val partByMm: Int,
    val partCxMm: Int,
    val partCyMm: Int,
    val zoneRadiusMm: Int,
) {
    init {
        require(weightG > 0 && lengthMm > 0 && damage >= 0 && zoneRadiusMm > 0)
    }

    fun staminaCost(oneHandedSkill: Int): Float =
        CombatRules.meleeStaminaCost(oneHandedSkill) * (weightG / 1200.0f)
}

/** Одна строка player_equipment: ссылки слотов на конкретные экземпляры inventory.id (NULL — пустой слот). */
data class PlayerEquipment(
    val meleeId: Long? = null,
    val pistolId: Long? = null,
    val headId: Long? = null,
    val shouldersId: Long? = null,
    val paddingId: Long? = null,
    val chestId: Long? = null,
    val wristsId: Long? = null,
    val handsId: Long? = null,
    val legsId: Long? = null,
    val shinsId: Long? = null,
    val feetId: Long? = null,
) {
    fun hasInstance(invId: Long): Boolean = listOfNotNull(
        meleeId, pistolId, headId, shouldersId, paddingId, chestId,
        wristsId, handsId, legsId, shinsId, feetId,
    ).contains(invId)

    fun withSlot(slot: WearSlot, invId: Long?): PlayerEquipment = when (slot) {
        WearSlot.HEAD -> copy(headId = invId)
        WearSlot.SHOULDERS -> copy(shouldersId = invId)
        WearSlot.PADDING -> copy(paddingId = invId)
        WearSlot.CHEST -> copy(chestId = invId)
        WearSlot.WRISTS -> copy(wristsId = invId)
        WearSlot.HANDS -> copy(handsId = invId)
        WearSlot.LEGS -> copy(legsId = invId)
        WearSlot.SHINS -> copy(shinsId = invId)
        WearSlot.FEET -> copy(feetId = invId)
    }

    fun withoutInstance(invId: Long): PlayerEquipment = PlayerEquipment(
        meleeId = meleeId?.takeUnless { it == invId },
        pistolId = pistolId?.takeUnless { it == invId },
        headId = headId?.takeUnless { it == invId },
        shouldersId = shouldersId?.takeUnless { it == invId },
        paddingId = paddingId?.takeUnless { it == invId },
        chestId = chestId?.takeUnless { it == invId },
        wristsId = wristsId?.takeUnless { it == invId },
        handsId = handsId?.takeUnless { it == invId },
        legsId = legsId?.takeUnless { it == invId },
        shinsId = shinsId?.takeUnless { it == invId },
        feetId = feetId?.takeUnless { it == invId },
    )
}

object WeaponRules {
    const val BASE_WEIGHT_G = 1200
    const val DEFAULT_MODEL_KEY = "builtin:sword"

    fun staminaCost(weightG: Int, oneHandedSkill: Int): Float =
        CombatRules.meleeStaminaCost(oneHandedSkill) * (weightG.toDouble() / BASE_WEIGHT_G.toDouble()).toFloat()

    fun canBlockWith(definition: WeaponDefinition?, progress: CharacterProgress): Boolean =
        definition?.canBlock == true && CombatRules.canBlock(progress)

    // Контрольная геометрия контакта в горизонтальной плоскости: Grip выступает вперёд от кисти/корпуса,
    // рабочий отрезок B-C лежит вдоль оси клинка (+Y модели), локальный +X — в сторону лезвия/гарды.
    const val GRIP_FORWARD_M = 0.65f
    const val DEFAULT_TARGET_RADIUS_M = 0.36f
    const val BROAD_CANDIDATE_RANGE_M = 2.3f
    const val SWING_ARC_HALF_RAD = 1.05f

    /** Возвращает [bWorldX, bWorldZ, cWorldX, cWorldZ] — мировые координаты концов поражающей части. */
    fun partEndpoints(feetX: Float, feetZ: Float, yaw: Float, def: WeaponDefinition): FloatArray {
        val fx = kotlin.math.sin(yaw)
        val fz = -kotlin.math.cos(yaw)
        val rx = kotlin.math.cos(yaw)
        val rz = kotlin.math.sin(yaw)
        fun wx(xMm: Int, yMm: Int) = feetX + fx * (GRIP_FORWARD_M + yMm / 1000f) + rx * (xMm / 1000f)
        fun wz(xMm: Int, yMm: Int) = feetZ + fz * (GRIP_FORWARD_M + yMm / 1000f) + rz * (xMm / 1000f)
        return floatArrayOf(wx(def.partBxMm, def.partByMm), wz(def.partBxMm, def.partByMm),
            wx(def.partCxMm, def.partCyMm), wz(def.partCxMm, def.partCyMm))
    }

    fun hitsAt(feetX: Float, feetZ: Float, yaw: Float, def: WeaponDefinition,
               targetX: Float, targetZ: Float, targetRadiusM: Float = DEFAULT_TARGET_RADIUS_M): Boolean {
        val e = partEndpoints(feetX, feetZ, yaw, def)
        val r = targetRadiusM + def.zoneRadiusMm / 1000f
        return distanceSquaredToSegment(targetX, targetZ, e[0], e[1], e[2], e[3]) <= r * r
    }

    /** Проверка движения рабочего отрезка между позой начала и позой контакта (несколько подшагов по дуге и переносу). */
    fun sweptHits(fromX: Float, fromZ: Float, yawFrom: Float, toX: Float, toZ: Float, yawTo: Float,
                  def: WeaponDefinition, targetX: Float, targetZ: Float,
                  targetRadiusM: Float = DEFAULT_TARGET_RADIUS_M): Boolean {
        val broad = BROAD_CANDIDATE_RANGE_M + targetRadiusM
        val dx = targetX - toX
        val dz = targetZ - toZ
        val dx0 = targetX - fromX
        val dz0 = targetZ - fromZ
        if (dx * dx + dz * dz > broad * broad && dx0 * dx0 + dz0 * dz0 > broad * broad) return false
        for (step in 0..6) {
            val t = step / 6f
            val x = fromX + (toX - fromX) * t
            val z = fromZ + (toZ - fromZ) * t
            val baseYaw = yawFrom + (yawTo - yawFrom) * t
            // Азимут клинка идёт по дуге фронтального маха от -SWING_ARC_HALF до +SWING_ARC_HALF относительно взгляда.
            val arcYaw = baseYaw - SWING_ARC_HALF_RAD + 2f * SWING_ARC_HALF_RAD * t
            if (hitsAt(x, z, arcYaw, def, targetX, targetZ, targetRadiusM)) return true
        }
        return false
    }

    private fun distanceSquaredToSegment(px: Float, pz: Float, ax: Float, az: Float, bx: Float, bz: Float): Float {
        val vx = bx - ax
        val vz = bz - az
        val lenSq = vx * vx + vz * vz
        val t = if (lenSq < 1e-8f) 0f else (((px - ax) * vx + (pz - az) * vz) / lenSq).coerceIn(0f, 1f)
        val dx = px - (ax + vx * t)
        val dz = pz - (az + vz * t)
        return dx * dx + dz * dz
    }
}
