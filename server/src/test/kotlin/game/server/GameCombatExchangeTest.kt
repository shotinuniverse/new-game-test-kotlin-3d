package game.server

import game.server.entities.Inventory
import game.server.entities.Item
import game.server.entities.Player
import game.server.entities.withProgress
import game.server.repositories.CreepState
import game.shared.GameProtocol
import game.shared.Attribute
import game.shared.Skill
import game.shared.Leveling
import game.shared.Terrain
import game.shared.Weapon
import game.shared.StaminaRules
import game.shared.CombatStance
import game.shared.StanceRules
import game.shared.CombatKind
import game.shared.CombatRules
import game.shared.Flintlock
import game.shared.StealthRules
import game.shared.WoundKind
import game.shared.WoundRules
import game.shared.WorldCollision
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class GameCombatExchangeTest : GameExchangeFixture() {
    @Test
    fun `bandit spawns clear of obstacles and is hit by a normal sword attack`() {
        val spawn = Flintlock.bandit
        val spawnY = Terrain.walkingHeight(spawn.x, spawn.z)
        assertFalse(WorldCollision.blocked(spawn.x, spawnY, spawn.z))

        val z = spawn.z + 1.2f
        val account = createAccount()
        dbPlayers[account.id] = account.copy(
            x = spawn.x,
            y = Terrain.walkingHeight(spawn.x, z),
            z = z,
        )
        joinAs(account.id)
        clock.addAndGet(550_000_000L)
        val hit = snapshot(exchange(GameProtocol.attackRequest(account.id)))
        val bandit = hit.entities.single { it.id == spawn.id }
        assertTrue(bandit.hp < Flintlock.BANDIT_HP)
        assertTrue(hit.combat.any { it.kind == CombatKind.HIT || it.kind == CombatKind.BACKSTAB })
    }

    @Test
    fun `saved bandit inside an old obstacle is returned to the free spawn`() {
        storedCreeps[Flintlock.bandit.id] = CreepState(
            Flintlock.bandit.id, 1, Flintlock.BANDIT_HP, -23f, -6f, 0f, 0L, 0, false,
        )
        val me = joinWithProgress()
        val bandit = snapshot(exchange(GameProtocol.snapshotRequest(me)))
            .entities.single { it.id == Flintlock.bandit.id }
        assertEquals(Flintlock.bandit.x, bandit.x, 0.001f)
        assertEquals(Flintlock.bandit.z, bandit.z, 0.001f)
        assertFalse(WorldCollision.blocked(bandit.x, bandit.y, bandit.z))
    }

    @Test
    fun `holstered weapon is visible to others and cannot attack or fire`() {
        val first = joinWithProgress()
        val second = joinWithProgress()
        exchange("EQUIP $first HOLSTERED")
        val observed = snapshot(exchange(GameProtocol.snapshotRequest(second)))
        assertEquals(Weapon.HOLSTERED, observed.players.single { it.id == first }.weapon)
        refuse("ATTACK $first")
        refuse("FIRE $first 0")
        refuse("RELOAD $first")
        exchange("EQUIP $first PISTOL")
        refuse("FIRE $first 0")
        clock.addAndGet(600_000_000L)
        assertEquals(Weapon.PISTOL,snapshot(exchange(GameProtocol.snapshotRequest(first))).players.single { it.id == first }.weapon)
    }

    @Test
    fun `two players see one shot event at the same muzzle position and a refused shot emits none`() {
        val shooter = joinWithProgress()
        val witness = joinWithProgress()
        exchange("EQUIP $shooter PISTOL")
        fun latestEvent(id: Long) = snapshot(exchange(GameProtocol.snapshotRequest(id))).combat.maxOfOrNull { it.id } ?: 0L
        val witnessBefore = latestEvent(witness)
        val shooterBefore = latestEvent(shooter)

        refuse("FIRE $shooter 0")
        assertTrue(snapshot(exchange(GameProtocol.snapshotRequest(witness))).combat.none {
            it.id > witnessBefore && it.kind == game.shared.CombatKind.SHOT
        }, "A refused shot must not create smoke")

        clock.addAndGet(600_000_000L)
        val fired = snapshot(exchange("FIRE $shooter 0"))
        val observer = snapshot(exchange(GameProtocol.snapshotRequest(witness)))
        val shotForShooter = fired.combat.single { it.id > shooterBefore && it.kind == game.shared.CombatKind.SHOT }
        val shotForWitness = observer.combat.single { it.id > witnessBefore && it.kind == game.shared.CombatKind.SHOT }
        assertEquals(shotForShooter.x, shotForWitness.x)
        assertEquals(shotForShooter.y, shotForWitness.y)
        assertEquals(shotForShooter.z, shotForWitness.z)

        val player = fired.players.single { it.id == shooter }
        val muzzle = game.shared.Flintlock.muzzle(game.shared.ShotPoint(player.x, player.y, player.z))
        assertEquals(muzzle.x, shotForShooter.x, 0.001f)
        assertEquals(muzzle.y, shotForShooter.y, 0.001f)
        assertEquals(muzzle.z, shotForShooter.z, 0.001f)
        assertEquals(1, observer.combat.count { it.id == shotForWitness.id }, "The event must be delivered once")
        val acknowledged = mvc.perform(
            gamePost(GameProtocol.snapshotRequest(witness))
                .header(GameProtocol.SESSION_HEADER, tokens.getValue(witness))
                .header(GameProtocol.COMBAT_ACK_HEADER, shotForWitness.id.toString())
                .header(GameProtocol.COMBAT_STREAM_HEADER, observer.combatStream!!),
        ).andExpect(status().isOk).andReturn().response
        val later = snapshot(acknowledged.contentAsString)
        assertTrue(later.combat.all { it.id > shotForWitness.id })
        assertTrue(later.shop.isEmpty())
    }

    @Test
    fun `misfire spends the chamber without a projectile and reload restores readiness`() {
        val shooter = joinWithProgress(gold = 40)
        val witness = joinWithProgress()
        enterShop(shooter)
        exchange("BUY $shooter 6")
        var rolls = 0
        world.setFireRollForTest {
            rolls++
            0f
        }
        exchange("EQUIP $shooter PISTOL")
        // Доставание оружия ещё не закончено: отказ не должен тратить случайный бросок.
        refuse("FIRE $shooter 0")
        assertEquals(0, rolls)
        clock.addAndGet(600_000_000L)

        // Наблюдатель должен стоять в 28 метрах от дула, иначе событие ему не шлётся.
        enterShop(witness)
        val before = snapshot(exchange(GameProtocol.snapshotRequest(shooter)))
        val beforeWitness = snapshot(exchange(GameProtocol.snapshotRequest(witness)))
        val beforeId = before.combat.maxOfOrNull { it.id } ?: 0L
        val beforeWitnessId = beforeWitness.combat.maxOfOrNull { it.id } ?: 0L

        val misfire = snapshot(exchange(GameProtocol.fireRequest(shooter, 0f)))
        val observed = snapshot(exchange(GameProtocol.snapshotRequest(witness)))
        val hero = misfire.self()
        val event = misfire.combat.single { it.id > beforeId }
        assertTrue(!hero.pistolLoaded)
        assertTrue(misfire.projectiles.isEmpty(), "A misfire must not create a bullet")
        assertEquals(CombatKind.MISFIRE, event.kind)
        assertEquals(0, event.amount)
        assertEquals(shooter, event.attackerId)
        assertEquals(event, observed.combat.single { it.id > beforeWitnessId })
        assertTrue(misfire.combat.none { it.kind == CombatKind.SHOT })
        assertTrue(observed.combat.none { it.id > beforeWitnessId && it.kind == CombatKind.SHOT })
        assertEquals(1, rolls)

        // Повтор того же FIRE по пустому стволу отклоняется без второго броска и без траты пули.
        refuse(GameProtocol.fireRequest(shooter, 0f))
        assertEquals(1, rolls)
        val afterRetry = snapshot(exchange(GameProtocol.snapshotRequest(shooter)))
        assertTrue(afterRetry.projectiles.isEmpty())
        assertTrue(afterRetry.combat.none { it.id > event.id })
        assertEquals(1, afterRetry.inventory.count { it.itemId == 6L })

        // Разряженный после осечки пистолет переживает переподключение.
        world.flushPersistence()
        world.clearPlayersForTest()
        assertTrue(!snapshot(joinAs(shooter)).self().pistolLoaded)
        assertEquals(1, snapshot(exchange(GameProtocol.snapshotRequest(shooter))).inventory.size)

        exchange(GameProtocol.equipRequest(shooter, Weapon.PISTOL))
        clock.addAndGet(600_000_000L)
        val reloading = snapshot(exchange(GameProtocol.reloadRequest(shooter))).self()
        assertEquals(game.shared.Flintlock.reloadSeconds(0), reloading.reloadSeconds, 0.01f)
        clock.addAndGet(1_500_000_000L)
        val midway = snapshot(exchange(GameProtocol.snapshotRequest(shooter))).self()
        assertTrue(midway.reloadSeconds > 0f && midway.reloadSeconds < reloading.reloadSeconds)
        clock.addAndGet(3_000_000_000L)
        val ready = snapshot(exchange(GameProtocol.snapshotRequest(shooter)))
        assertTrue(ready.self().pistolLoaded)
        assertTrue(ready.inventory.isEmpty(), "Reload after a misfire must consume exactly one spare round")

        world.setFireRollForTest { 0.99f }
        val recovered = snapshot(exchange(GameProtocol.fireRequest(shooter, 0f)))
        assertTrue(recovered.projectiles.isNotEmpty(), "The reloaded pistol must fire normally")
        assertTrue(recovered.combat.any { it.kind == CombatKind.SHOT })
        assertTrue(!recovered.self().pistolLoaded)
        refuse(GameProtocol.reloadRequest(shooter))
    }

    @Test
    fun `the bandit fires at range and changes to steel when approached`() {
        val spawn = game.shared.Flintlock.bandit
        val muzzle = game.shared.Flintlock.muzzle(game.shared.ShotPoint(
            spawn.x, Terrain.walkingHeight(spawn.x, spawn.z), spawn.z))
        fun playerAt(distance: Float): Long {
            val candidate = listOf(spawn.x + distance to spawn.z, spawn.x - distance to spawn.z,
                spawn.x to spawn.z + distance, spawn.x to spawn.z - distance).first { (x, z) ->
                val y = Terrain.walkingHeight(x, z)
                game.shared.Flintlock.clearLine(muzzle, game.shared.ShotPoint(x, y + 1.05f, z))
            }
            val (x, z) = candidate
            val account = createAccount()
            dbPlayers[account.id] = account.copy(x = x, y = Terrain.walkingHeight(x, z), z = z)
            snapshot(joinAs(account.id))
            return account.id
        }
        fun frame(id: Long): game.shared.WorldSnapshot {
            clock.addAndGet(100_000_000L)
            return snapshot(exchange("SNAPSHOT $id"))
        }
        val ranged = playerAt(5f)
        val afterDraw = frame(ranged)
        assertEquals(game.shared.Weapon.PISTOL, afterDraw.entities.single { it.id == spawn.id }.weapon)
        val frames = List(9) { frame(ranged) }
        assertTrue(frames.any { it.projectiles.isNotEmpty() })
        assertTrue(frames.any { it.combat.any { event -> event.kind == game.shared.CombatKind.SHOT } })
        val close = playerAt(1.25f)
        assertEquals(game.shared.Weapon.SWORD, frame(close).entities.single { it.id == spawn.id }.weapon)
        val melee = List(15) { frame(close) }
        val windup = melee.indexOfFirst { it.entities.single { e -> e.id == spawn.id }.windup }
        val hit = melee.indexOfFirst { it.players.single { p -> p.id == close }.hp < 100 }
        assertTrue(windup >= 0)
        assertEquals(windup + 6, hit, "The blade must be visible for six 100 ms ticks before contact")
    }

    @Test
    fun `level 60 can parry the bandit sword after the visible windup`() {
        val spawn = game.shared.Flintlock.bandit
        val origin = game.shared.Flintlock.muzzle(game.shared.ShotPoint(spawn.x, Terrain.walkingHeight(spawn.x, spawn.z), spawn.z))
        val (x, z) = listOf(spawn.x + 1.25f to spawn.z, spawn.x - 1.25f to spawn.z,
            spawn.x to spawn.z + 1.25f, spawn.x to spawn.z - 1.25f).first { (x, z) ->
            game.shared.Flintlock.clearLine(origin, game.shared.ShotPoint(x, Terrain.walkingHeight(x, z) + 1.05f, z))
        }
        var progress = game.shared.CharacterProgress.START
        for (strength in 2..9) progress = progress.raise(Attribute.STRENGTH, 10, strength)!!
        val account = createAccount(hp = 100)
        dbPlayers[account.id] = account.copy(x = x, y = Terrain.walkingHeight(x, z), z = z)
            .withProgress(progress.practice(Skill.ONE_HANDED, 60 * 4))
        val id = account.id
        snapshot(joinAs(id))
        var frame = snapshot(exchange(GameProtocol.snapshotRequest(id)))
        repeat(30) {
            if (!frame.entities.single { it.id == spawn.id }.windup) {
                clock.addAndGet(100_000_000L)
                frame = snapshot(exchange(GameProtocol.snapshotRequest(id)))
            }
        }
        val bandit = frame.entities.single { it.id == spawn.id }
        assertTrue(bandit.windup)
        val hero = frame.players.single { it.id == id }
        clock.addAndGet(200_000_000L)
        val visible = snapshot(exchange(GameProtocol.snapshotRequest(id))).entities.single { it.id == spawn.id }
        assertTrue(visible.attackProgress in 0.3f..0.4f)
        val yaw = kotlin.math.atan2(bandit.x - hero.x, hero.z - bandit.z)
        assertTrue(snapshot(exchange(GameProtocol.poseRequest(id, hero.x, hero.y, hero.z, yaw, 0, true))).players.single { it.id == id }.blocking)
        clock.addAndGet(400_000_000L)
        frame = snapshot(exchange(GameProtocol.snapshotRequest(id)))
        assertEquals(hero.hp, frame.players.single { it.id == id }.hp)
        assertTrue(frame.combat.any { it.kind == game.shared.CombatKind.PARRY && it.attackerId == spawn.id })
    }

    @Test
    fun `camp keeps three stable slots and respawns only the fallen creep`() {
        val player = joinWithProgress()
        fun camp() = snapshot(exchange(GameProtocol.snapshotRequest(player))).entities
            .filter { it.type == game.shared.WorldRules.CREEP_TYPE }
        val initial = camp()
        assertEquals(setOf(1000L, 1003L, 1004L), initial.map { it.id }.toSet())
        val target = initial.single { it.id == 1003L }
        approach(player, target.x, target.y, target.z + 1.2f)
        repeat(4) {
            clock.addAndGet(500_000_000L)
            exchange(GameProtocol.attackRequest(player))
        }
        val after = camp()
        assertEquals(target.id, after.single { it.isDead }.id)
        assertEquals(2, after.count { !it.isDead && it.hp == it.maxHp })
        clock.addAndGet(19_999_000_000L)
        assertEquals(2, camp().count { !it.isDead })
        clock.addAndGet(1_000_000L)
        val revived = camp()
        assertEquals(target, revived.single { it.id == target.id })
        assertEquals(3, revived.size)
        assertEquals(3, revived.count { !it.isDead })
    }

    @Test
    fun `two players share damage death and respawn with one reward for the final hit`() {
        val first = joinWithProgress(xp = 75)
        val second = joinWithProgress()
        val creep = snapshot(exchange(GameProtocol.snapshotRequest(first))).entities.single { it.id == 1000L }
        refuse(GameProtocol.attackRequest(first, creep.id))
        refuse(GameProtocol.interactRequest(first, creep.id))
        // Подходим вместе, чтобы первый игрок не ждал второго под ударами.
        approach(first, creep.x, creep.y, creep.z + 1.2f, companionId = second)

        fun attack(id: Long) = snapshot(exchange(GameProtocol.attackRequest(id, creep.id))).entities.single { it.id == 1000L }
        assertEquals(55, attack(first).hp)
        assertEquals(55, attack(first).hp)
        assertEquals(55, snapshot(exchange(GameProtocol.snapshotRequest(second))).entities.single { it.id == 1000L }.hp)
        assertEquals(30, attack(second).hp)
        clock.addAndGet(500_000_000L)
        assertEquals(5, attack(second).hp)
        val dead = attack(first)
        assertTrue(dead.isDead)
        assertEquals(0, dead.hp)
        refuse(GameProtocol.attackRequest(second, creep.id))
        assertEquals(0, snapshot(exchange(GameProtocol.snapshotRequest(first))).players.first { it.id == first }.gold)
        val beforeLoot = snapshot(exchange(GameProtocol.snapshotRequest(first))).inventory.size
        val looted = snapshot(exchange("INTERACT $first ${creep.id}"))
        assertEquals(beforeLoot + 1, looted.inventory.size)
        refuse("INTERACT $second ${creep.id}")
        assertEquals(beforeLoot + 1, snapshot(exchange(GameProtocol.snapshotRequest(first))).inventory.size)
        world.awaitPersistence()
        val reopened = GameWorld(playerRepo(), movementLogRepo(), itemRepo(), inventoryRepo(), purchaseRepo(), objects)
        reopened.preloadPersistent()
        assertTrue(reopened.snapshot(first).entities.single { it.id == creep.id }.isDead)
        assertTrue(storedCreeps.getValue(creep.id).looted)

        val seen = snapshot(exchange(GameProtocol.snapshotRequest(second)))
        assertEquals(dead, seen.entities.single { it.id == 1000L })
        val winner = seen.players.first { it.id == first }
        assertEquals(15, winner.gold)
        assertEquals(100, winner.xp)
        assertEquals(2, winner.level)
        assertEquals(120, winner.hp)
        assertEquals(0, seen.players.first { it.id == second }.gold)
        assertEquals(15, dbPlayers.getValue(first).gold)
        assertEquals(100, dbPlayers.getValue(first).xp)

        clock.addAndGet(19_000_000_000L)
        assertTrue(snapshot(exchange(GameProtocol.snapshotRequest(second))).entities.single { it.id == 1000L }.isDead)
        clock.addAndGet(1_000_000_000L)
        assertEquals(creep, snapshot(exchange(GameProtocol.snapshotRequest(second))).entities.single { it.id == 1000L })
    }

    @Test
    fun `a failed persist during join does not keep the account in the world`() {
        val id = snapshot(exchange("JOIN")).selfId
        approach(id, 2f, 0f, 3f)
        clock.addAndGet(31_000_000_000L)

        failPlayerSave = true
        assertThrows(Exception::class.java) {
            mvc.perform(
                gamePost(GameProtocol.joinRequest(id))
                    .header(GameProtocol.SESSION_HEADER, tokens.getValue(id)),
            ).andReturn()
        }
        assertTrue(!world.isJoined(id))

        failPlayerSave = false
        val rejoined = mvc.perform(
            gamePost(GameProtocol.joinRequest(id))
                .header(GameProtocol.SESSION_HEADER, tokens.getValue(id)),
        ).andExpect(status().isOk).andReturn().response
        assertEquals(id, snapshot(rejoined.contentAsString).selfId)
        assertEquals(2f, rejoined.contentAsString.self().x, 0.05f)
    }

    @Test
    fun `buy takes gold and the item stays in the inventory across rejoin`() {
        val me = joinWithProgress(gold = 200)

        enterShop(me)

        // Первая покупка: списано 100, в инвентаре броня
        val bought = snapshot(exchange(GameProtocol.buyRequest(me, 1)))
        assertEquals(100, bought.players.first { it.id == me }.gold)
        assertEquals(listOf(1L), bought.inventory.map { it.itemId })
        assertEquals(1, bought.inventory.size)

        // Вторая: ещё 100 — инвентарь хранит отдельную строку на каждый предмет
        val second = snapshot(exchange(GameProtocol.buyRequest(me, 1)))
        assertEquals(0, second.players.first { it.id == me }.gold)
        assertEquals(2, second.inventory.size)

        // Денег больше нет — торговец отказывает
        refuse(GameProtocol.buyRequest(me, 1))

        // Инвентарь — в базе: после перезахода предметы на месте
        exchange(GameProtocol.leaveRequest(me))
        val rejoined = snapshot(joinAs(me))
        assertEquals(2, rejoined.inventory.size)
        assertTrue(rejoined.inventory.all { it.itemId == 1L })
    }

    @Test
    fun `a leg wound slows the step without stopping it and a bandage clears the wound`() {
        val healthy = snapshot(exchange("JOIN")).selfId
        clock.addAndGet(250_000_000L)
        world.move(healthy, 1, 0, 0)
        val healthyStep = kotlin.math.hypot(
            exchange(GameProtocol.snapshotRequest(healthy)).self().x,
            exchange(GameProtocol.snapshotRequest(healthy)).self().z,
        )

        val me = joinWithProgress(hp = 40, gold = 90)
        world.locked { world.inflictWoundForTest(me, WoundKind.LEG) }
        val wounded = snapshot(exchange(GameProtocol.snapshotRequest(me))).players.single { it.id == me }
        assertTrue(wounded.legWound > 0f)
        clock.addAndGet(250_000_000L)
        world.move(me, 1, 0, 0)
        val woundedPose = exchange(GameProtocol.snapshotRequest(me)).self()
        val woundedStep = kotlin.math.hypot(woundedPose.x, woundedPose.z)
        assertTrue(woundedStep > 0.05f)
        assertEquals(healthyStep * WoundRules.LEG_SPEED, woundedStep, 0.02f)

        world.locked { world.inflictWoundForTest(me, WoundKind.LEG) }
        clock.addAndGet(250_000_000L)
        val beforeRepeat = exchange(GameProtocol.snapshotRequest(me)).self()
        world.move(me, 1, 0, 0)
        val afterRepeat = exchange(GameProtocol.snapshotRequest(me)).self()
        val repeatStep = kotlin.math.hypot(afterRepeat.x - beforeRepeat.x, afterRepeat.z - beforeRepeat.z)
        assertEquals(woundedStep, repeatStep, 0.02f)

        enterShop(me)
        val potion = snapshot(exchange(GameProtocol.buyRequest(me, 3))).inventory.single().invId
        val afterPotion = snapshot(exchange(GameProtocol.useRequest(me, potion)))
        assertEquals(90, afterPotion.players.single { it.id == me }.hp)
        assertTrue(afterPotion.players.single { it.id == me }.legWound > 0f)
        val bought = snapshot(exchange(GameProtocol.buyRequest(me, 7)))
        val invId = bought.inventory.single().invId
        val treated = snapshot(exchange(GameProtocol.useRequest(me, invId)))
        assertTrue(treated.inventory.isEmpty())
        assertEquals(0f, treated.players.single { it.id == me }.legWound)
        val spare = snapshot(exchange(GameProtocol.buyRequest(me, 7))).inventory.single().invId
        refuse(GameProtocol.useRequest(me, spare))
        assertEquals(1, snapshot(exchange(GameProtocol.snapshotRequest(me))).inventory.size)
    }

    @Test
    fun `a wound survives leave and crash rejoin, and death clears it`() {
        val me = joinWithProgress(hp = 10)
        world.locked {
            world.inflictWoundForTest(me, WoundKind.LEG)
            world.inflictWoundForTest(me, WoundKind.ARM)
        }
        val beforeLeave = snapshot(exchange(GameProtocol.snapshotRequest(me))).players.single { it.id == me }
        exchange(GameProtocol.leaveRequest(me))
        world.awaitPersistence()
        assertTrue(dbPlayers.getValue(me).legWound > 0f)
        assertTrue(dbPlayers.getValue(me).armWound > 0f)
        val rejoined = snapshot(joinAs(me)).players.single { it.id == me }
        assertEquals(beforeLeave.legWound, rejoined.legWound, 0.05f)
        assertEquals(beforeLeave.armWound, rejoined.armWound, 0.05f)

        world.clearPlayersForTest()
        val afterCrash = snapshot(joinAs(me)).players.single { it.id == me }
        assertTrue(afterCrash.legWound > 0f)
        assertTrue(afterCrash.armWound > 0f)

        beginWindup(me)
        world.locked { world.inflictBleedForTest(me, WoundKind.ARM) }
        clock.addAndGet(300_000_000L)
        val dead = snapshot(exchange(GameProtocol.snapshotRequest(me))).players.single { it.id == me }
        assertTrue(dead.isDead)
        assertEquals(0f, dead.legWound)
        assertEquals(0f, dead.armWound)
        assertEquals(0f, dead.legBleed)
        assertEquals(0f, dead.armBleed)
        clock.addAndGet(10_000_000_000L)
        val revived = exchange(GameProtocol.snapshotRequest(me)).self()
        assertFalse(revived.isDead)
        assertEquals(0f, revived.legWound)
        assertEquals(0f, revived.armWound)
        assertEquals(0f, revived.legBleed)
        assertEquals(0f, revived.armBleed)
        assertEquals(0f, revived.x)
    }

    @Test
    fun `a heavy hit can wound and an arm wound can spoil a sword strike`() {
        world.setWoundRollsForTest(0f, 0.1f)
        try {
            val me = joinWithProgress(hp = 40)
            beginWindup(me)
            clock.addAndGet(300_000_000L)
            val hurt = snapshot(exchange(GameProtocol.snapshotRequest(me))).players.single { it.id == me }
            assertTrue(hurt.hp < 40)
            assertTrue(hurt.legWound > 0f)
        } finally {
            world.setWoundRollsForTest(1f, 1f)
        }

        val swordsman = snapshot(exchange("JOIN")).selfId
        walkIntoAttackRange(swordsman)
        world.locked { world.inflictWoundForTest(swordsman, WoundKind.ARM) }
        world.setSwordHitRollForTest(0.1f)
        try {
            val creep = snapshot(exchange(GameProtocol.snapshotRequest(swordsman))).entities.single { it.id == 1000L }
            clock.addAndGet(500_000_000L)
            val missed = snapshot(exchange(GameProtocol.attackRequest(swordsman, creep.id)))
            assertEquals(creep.hp, missed.entities.single { it.id == 1000L }.hp)
            val miss = missed.combat.single { it.kind == game.shared.CombatKind.MISS }
            assertEquals(0, miss.amount)
            assertEquals(swordsman, miss.defenderId)
            assertEquals(1000L, miss.attackerId)
            world.setSwordHitRollForTest(0.5f)
            clock.addAndGet(500_000_000L)
            val hit = snapshot(exchange(GameProtocol.attackRequest(swordsman, creep.id)))
            assertTrue(hit.entities.single { it.id == 1000L }.hp < creep.hp)
        } finally {
            world.setSwordHitRollForTest(kotlin.random.Random.nextFloat())
        }
    }

    @Test
    fun `a failed wound can bleed, drain health, and a bandage stops the blood`() {
        world.setWoundRollsForTest(1f, 0.1f, 0f, 0.1f)
        try {
            val me = joinWithProgress(hp = 40, gold = 90)
            beginWindup(me)
            clock.addAndGet(300_000_000L)
            val hurt = snapshot(exchange(GameProtocol.snapshotRequest(me))).players.single { it.id == me }
            assertTrue(hurt.hp < 40)
            assertEquals(0f, hurt.legWound)
            assertTrue(hurt.legBleed > 0f)
            assertEquals(0f, hurt.armBleed)
            val hpAfterHit = hurt.hp
            clock.addAndGet(2_000_000_000L)
            val later = exchange(GameProtocol.snapshotRequest(me)).self()
            assertTrue(later.hp < hpAfterHit)
            assertTrue(later.legBleed > 0f)
            enterShop(me)
            val potion = snapshot(exchange(GameProtocol.buyRequest(me, 3))).inventory.single().invId
            val afterPotion = snapshot(exchange(GameProtocol.useRequest(me, potion))).players.single { it.id == me }
            assertTrue(afterPotion.legBleed > 0f)
            val invId = snapshot(exchange(GameProtocol.buyRequest(me, 7))).inventory.single().invId
            val treated = snapshot(exchange(GameProtocol.useRequest(me, invId))).players.single { it.id == me }
            assertEquals(0f, treated.legBleed)
            assertEquals(0f, treated.legBleedRate)
            assertTrue(treated.legWound > 0f)
        } finally {
            world.setWoundRollsForTest(1f, 1f)
        }
    }

    @Test
    fun `a successful wound does not also open a bleed`() {
        world.setWoundRollsForTest(0f, 0.1f, 0f, 0.1f)
        try {
            val me = joinWithProgress(hp = 40)
            beginWindup(me)
            clock.addAndGet(300_000_000L)
            val hurt = snapshot(exchange(GameProtocol.snapshotRequest(me))).players.single { it.id == me }
            assertTrue(hurt.legWound > 0f)
            assertEquals(0f, hurt.legBleed)
            assertFalse(hurt.wounds.bleeding)
        } finally {
            world.setWoundRollsForTest(1f, 1f)
        }
    }

    @Test
    fun `bleeding survives leave and crash rejoin`() {
        val me = joinWithProgress(hp = 40)
        world.locked { world.inflictBleedForTest(me, WoundKind.LEG) }
        val beforeLeave = snapshot(exchange(GameProtocol.snapshotRequest(me))).players.single { it.id == me }
        assertTrue(beforeLeave.legBleed > 0f)
        exchange(GameProtocol.leaveRequest(me))
        world.awaitPersistence()
        assertTrue(dbPlayers.getValue(me).legBleed > 0f)
        val rejoined = snapshot(joinAs(me)).players.single { it.id == me }
        assertEquals(beforeLeave.legBleed, rejoined.legBleed, 0.05f)
        world.clearPlayersForTest()
        val afterCrash = snapshot(joinAs(me)).players.single { it.id == me }
        assertTrue(afterCrash.legBleed > 0f)
        assertEquals(beforeLeave.legBleedRate, afterCrash.legBleedRate, 0.0001f)
    }

    @Test
    fun `server refuses guard below level 25`() {
        val me = swordsman(24)
        val hero = exchange(GameProtocol.snapshotRequest(me)).self()
        assertTrue(!exchange(GameProtocol.poseRequest(me, hero.x, hero.y, hero.z, hero.yaw, 0, true)).self().blocking)
    }

    @Test
    fun `observer receives sword skill and one swing for duplicate attacks`() {
        val me = swordsman(75)
        beginWindup(me)
        val observer = joinCampObserver()
        val command = GameProtocol.attackRequest(me)
        exchange(command)
        val first = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
        assertEquals(75, first.swordSkill)
        assertEquals(1L, first.swordSwing)
        exchange(command)
        clock.addAndGet(100_000_000L)
        val repeated = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
        assertEquals(first.swordSwing, repeated.swordSwing)
        assertEquals(0.1f, repeated.swordSwingAge, 0.001f)
    }

    @Test
    fun `observer sees windup before impact and stale life cannot trigger it`() {
        val me = swordsman(50)
        world.setWoundRollsForTest(chance = 1f, kind = 0f)
        beginWindup(me)
        val observer = joinCampObserver()
        refuse(GameProtocol.swordWindupRequest(me, 1))
        val windup = GameProtocol.swordWindupRequest(me, 0)
        exchange(windup)
        exchange(windup)
        val first = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
        assertTrue(first.swordSwingStartsAtWindup)
        assertEquals(1L, first.swordSwing)
        clock.addAndGet(250_000_000L)
        exchange(GameProtocol.attackRequest(me))
        val impact = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
        assertEquals(1L, impact.swordSwing)
        assertEquals(0.25f, impact.swordSwingAge, 0.001f)
    }

    @Test
    fun `observer receives combo stages and linked third cut`() {
        val me = swordsman(75)
        beginWindup(me)
        val observer = joinCampObserver()
        for (stage in 1..3) {
            exchange(GameProtocol.swordWindupRequest(me, 0, stage, stage == 3))
            val actor = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
            assertEquals(stage, actor.swordSwingStage)
            assertEquals(stage == 3, actor.swordSwingLinked)
            if (stage == 2) {
                clock.addAndGet(340_000_000L)
                exchange(GameProtocol.swordLinkRequest(me, 0))
                val linked = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
                assertTrue(linked.swordSwingLinking)
                clock.addAndGet(160_000_000L)
            } else clock.addAndGet(500_000_000L)
        }
    }

    @Test
    fun `front parry is shared once and guard expires without input`() {
        val me = swordsman(50)
        beginWindup(me)
        val observer = joinCampObserver()
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        val hero = frame.players.first { it.id == me }
        val creep = frame.entities.single { it.id == 1000L }
        val yaw = kotlin.math.atan2(creep.x - hero.x, hero.z - creep.z)
        fun guard(held: Boolean) = exchange(GameProtocol.poseRequest(me,hero.x,hero.y,hero.z,yaw,0,held)).self()
        assertTrue(guard(true).blocking)
        refuse(GameProtocol.attackRequest(me))
        clock.addAndGet(300_000_000L)
        val hit = exchange(GameProtocol.snapshotRequest(me)).self()
        assertEquals(hero.hp, hit.hp)
        val parry = snapshot(exchange(GameProtocol.snapshotRequest(me))).combat.single { it.kind == game.shared.CombatKind.PARRY }
        assertEquals(me, parry.defenderId)
        assertEquals(creep.id, parry.attackerId)
        val seen = snapshot(exchange(GameProtocol.snapshotRequest(observer)))
        assertEquals(parry, seen.combat.single { it.id == parry.id })
        assertEquals(hit.hp, seen.players.single { it.id == me }.hp)
        assertTrue(!guard(false).blocking)
        assertTrue(guard(true).blocking)
        clock.addAndGet(700_000_000L)
        assertTrue(!exchange(GameProtocol.snapshotRequest(me)).self().blocking)
    }

    @Test
    fun `trained counter applies once even on duplicate attack and reaches observer`() {
        val me = swordsman(75)
        beginWindup(me)
        val observer = joinCampObserver()
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        val hero = frame.players.single { it.id == me }
        val creep = frame.entities.single { it.id == 1000L }
        val yaw = kotlin.math.atan2(creep.x - hero.x, hero.z - creep.z)
        fun guard(held: Boolean) = exchange(GameProtocol.poseRequest(me, hero.x, hero.y, hero.z, yaw, 0, held))
        guard(true)
        clock.addAndGet(300_000_000L)
        guard(false)
        val attack = GameProtocol.attackRequest(me)
        exchange(attack)
        val result = snapshot(exchange(attack))
        val counter = result.combat.single { it.kind == game.shared.CombatKind.COUNTER }
        assertEquals(creep.hp - counter.amount, result.entities.single { it.id == creep.id }.hp)
        assertTrue(counter in snapshot(exchange(GameProtocol.snapshotRequest(observer))).combat)
        clock.addAndGet(800_000_000L)
        assertEquals(game.shared.CombatKind.HIT, snapshot(exchange(attack)).combat.last().kind)
    }

    @Test
    fun `late guard cannot change an already resolved hit`() {
        val me = swordsman(50)
        beginWindup(me)
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        val hero = frame.players.single { it.id == me }
        val creep = frame.entities.single { it.id == 1000L }
        val yaw = kotlin.math.atan2(creep.x - hero.x, hero.z - creep.z)
        clock.addAndGet(310_000_000L)
        val result = snapshot(exchange(GameProtocol.poseRequest(me, hero.x, hero.y, hero.z, yaw, 0, true)))
        assertEquals(hero.hp - 10, result.players.single { it.id == me }.hp)
        assertTrue(result.combat.none { it.kind == game.shared.CombatKind.PARRY })
    }

    @Test
    fun `holding through repeated poses only blocks the next strike`() {
        val me = swordsman(50)
        beginWindup(me)
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        val hero = frame.players.single { it.id == me }
        val creep = frame.entities.single { it.id == 1000L }
        val yaw = kotlin.math.atan2(creep.x - hero.x, hero.z - creep.z)
        val guard = GameProtocol.poseRequest(me, hero.x, hero.y, hero.z, yaw, 0, true)
        exchange(guard)
        repeat(10) {
            clock.addAndGet(200_000_000L)
            exchange(guard)
        }
        val result = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        assertEquals(hero.hp - 3, result.players.single { it.id == me }.hp)
        assertEquals(1, result.combat.count { it.kind == game.shared.CombatKind.PARRY })
        assertEquals(1, result.combat.count { it.kind == game.shared.CombatKind.ABSORBED })
    }

    @Test
    fun `creep kills a player and respawn discards movement from the previous life`() {
        val me = joinWithProgress(hp = 10)
        val observer = snapshot(exchange("JOIN")).selfId
        val creep = snapshot(exchange(GameProtocol.snapshotRequest(me))).entities.single { it.id == 1000L }
        beginWindup(me)
        clock.addAndGet(300_000_000L)
        val dead = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.first { it.id == me }
        assertTrue(dead.isDead)
        assertEquals(0, dead.hp)
        assertEquals(Leveling.RESPAWN_SECONDS, dead.respawnTimer, 0.001f)
        refuse(GameProtocol.attackRequest(me))
        val posed = exchange(GameProtocol.poseRequest(me, 0f, 0f, 0f, 0f, respawnCount = 0)).self()
        assertEquals(dead.x, posed.x, 0.001f)
        assertEquals(dead.z, posed.z, 0.001f)

        clock.addAndGet(9_000_000_000L)
        val waiting = exchange(GameProtocol.snapshotRequest(me)).self()
        assertTrue(waiting.isDead)
        assertEquals(1f, waiting.respawnTimer, 0.001f)

        clock.addAndGet(1_000_000_000L)
        val revived = exchange(GameProtocol.poseRequest(me, creep.x, creep.y, creep.z, 0f, respawnCount = 0)).self()
        assertTrue(!revived.isDead)
        assertEquals(100, revived.hp)
        assertEquals(0f, revived.respawnTimer, 0.001f)
        assertEquals(1, revived.respawnCount)
        assertEquals(0f, revived.x)
        assertEquals(0f, revived.z)
        clock.addAndGet(250_000_000L)
        assertEquals(1f, exchange(GameProtocol.poseRequest(me, 1f, 0f, 0f, 0f, respawnCount = 1)).self().x)
    }

    @Test
    fun `sword windups pay once while a direct attack without windup still pays`() {
        val me = snapshot(exchange("JOIN")).selfId
        exchange(GameProtocol.swordWindupRequest(me, 0, 1, false))
        val afterWindup = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertEquals(StaminaRules.MAX - 20f, afterWindup.stamina, 0.001f)
        exchange(GameProtocol.swordWindupRequest(me, 0, 1, false))
        assertEquals(afterWindup.stamina, snapshot(exchange(GameProtocol.snapshotRequest(me))).self().stamina, 0.001f)
        exchange(GameProtocol.attackRequest(me))
        assertEquals(afterWindup.stamina, snapshot(exchange(GameProtocol.snapshotRequest(me))).self().stamina, 0.001f)

        clock.addAndGet(500_000_000L)
        exchange(GameProtocol.swordWindupRequest(me, 0, 2, false))
        assertEquals(afterWindup.stamina - 20f, snapshot(exchange(GameProtocol.snapshotRequest(me))).self().stamina, 0.001f)
        clock.addAndGet(500_000_000L)
        exchange(GameProtocol.attackRequest(me))
        assertEquals(afterWindup.stamina - 40f, snapshot(exchange(GameProtocol.snapshotRequest(me))).self().stamina, 0.001f)
    }

    @Test
    fun `consecutive sword stages charge each swing despite packet timing`() {
        val me = snapshot(exchange("JOIN")).selfId
        exchange(GameProtocol.swordWindupRequest(me, 0, 1, false))
        clock.addAndGet(450_000_000L)
        exchange(GameProtocol.swordWindupRequest(me, 0, 2, false))
        val player = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertEquals(60f, player.stamina, 0.01f)
        assertEquals(2, player.swordSwingStage)
        for (stage in listOf(3, 1, 2)) {
            clock.addAndGet(450_000_000L)
            exchange(GameProtocol.swordWindupRequest(me, 0, stage, false))
        }
        val exhausted = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertEquals(0f, exhausted.stamina, 0.01f)
        assertTrue(exhausted.exhausted)
        clock.addAndGet(450_000_000L)
        refuse(GameProtocol.swordWindupRequest(me, 0, 3, false))
    }

    @Test
    fun `early next combo stage hits once without losing the followup`() {
        val me = joinWithProgress()
        walkIntoAttackRange(me)
        fun hp() = snapshot(exchange(GameProtocol.snapshotRequest(me))).entities.single { it.id == 1000L }.hp
        val initial = hp()
        exchange(GameProtocol.swordWindupRequest(me, 0, 1, false))
        clock.addAndGet(250_000_000L)
        exchange(GameProtocol.attackRequest(me))
        val first = hp()
        assertTrue(first < initial)
        exchange(GameProtocol.attackRequest(me))
        assertEquals(first, hp())
        clock.addAndGet(200_000_000L)
        exchange(GameProtocol.swordWindupRequest(me, 0, 2, false))
        clock.addAndGet(250_000_000L)
        exchange(GameProtocol.attackRequest(me))
        val second = hp()
        assertTrue(second < first)
        exchange(GameProtocol.attackRequest(me))
        assertEquals(second, hp())
    }

    @Test
    fun `early attack command waits for contact and hits once for all observers`() {
        val me = joinWithProgress()
        walkIntoAttackRange(me)
        val observer = joinCampObserver()
        fun creepHp(id: Long) = snapshot(exchange(GameProtocol.snapshotRequest(id)))
            .entities.single { it.id == 1000L }.hp
        val initial = creepHp(me)
        exchange(GameProtocol.swordWindupRequest(me, 0, 1, false))
        clock.addAndGet(50_000_000L)
        exchange(GameProtocol.attackRequest(me))
        assertEquals(initial, creepHp(me))
        assertEquals(initial, creepHp(observer))
        clock.addAndGet(200_000_000L)
        val afterContact = creepHp(me)
        assertTrue(afterContact < initial)
        assertEquals(afterContact, creepHp(observer))
        exchange(GameProtocol.attackRequest(me))
        assertEquals(afterContact, creepHp(me))
        val seen = snapshot(exchange(GameProtocol.snapshotRequest(observer)))
        assertTrue(seen.combat.any { it.kind == game.shared.CombatKind.HIT && it.amount == initial - afterContact })
    }

    @Test
    fun `block and weapon change cancel a pending sword hit`() {
        val blocked = joinWithProgress()
        walkIntoAttackRange(blocked)
        fun creepHp(id: Long) = snapshot(exchange(GameProtocol.snapshotRequest(id)))
            .entities.single { it.id == 1000L }.hp
        val blockedStart = creepHp(blocked)
        exchange(GameProtocol.swordWindupRequest(blocked, 0, 1, false))
        clock.addAndGet(50_000_000L)
        exchange(GameProtocol.attackRequest(blocked))
        val pose = snapshot(exchange(GameProtocol.snapshotRequest(blocked))).self()
        exchange(GameProtocol.poseRequest(blocked, pose.x, pose.y, pose.z, pose.yaw, 0, true))
        clock.addAndGet(250_000_000L)
        assertEquals(blockedStart, creepHp(blocked))

        val switched = joinWithProgress()
        walkIntoAttackRange(switched)
        val switchedStart = creepHp(switched)
        exchange(GameProtocol.swordWindupRequest(switched, 0, 1, false))
        clock.addAndGet(50_000_000L)
        exchange(GameProtocol.attackRequest(switched))
        exchange(GameProtocol.equipRequest(switched, Weapon.HOLSTERED))
        clock.addAndGet(250_000_000L)
        assertEquals(switchedStart, creepHp(switched))
        refuse(GameProtocol.attackRequest(switched))
    }

    @Test
    fun `combat stance is shared and charged without resetting sword recovery`() {
        val me = snapshot(exchange("JOIN")).selfId
        val observer = joinCampObserver()
        exchange(GameProtocol.swordWindupRequest(me, 0, 1, false))
        val windup = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertEquals(StaminaRules.MAX - 20f, windup.stamina, 0.001f)
        assertEquals(CombatStance.NEUTRAL, windup.stance)

        clock.addAndGet(100_000_000L)
        val aggressive = snapshot(exchange(GameProtocol.stanceRequest(me, 0, CombatStance.AGGRESSIVE))).self()
        assertEquals(CombatStance.AGGRESSIVE, aggressive.stance)
        assertEquals(StaminaRules.MAX - 20f - StanceRules.SWITCH_COST, aggressive.stamina, 0.001f)
        // Стойка не сбрасывает начатый взмах и его восстановление.
        assertEquals(windup.swordSwing, aggressive.swordSwing)
        assertTrue(aggressive.swordSwingAge >= 0.1f, "swing age=${aggressive.swordSwingAge}")
        val seen = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
        assertEquals(CombatStance.AGGRESSIVE, seen.stance)

        // До отката смена отклоняется, стойка и запас сил не меняются.
        refuse(GameProtocol.stanceRequest(me, 0, CombatStance.DEFENSIVE))
        val refused = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertEquals(CombatStance.AGGRESSIVE, refused.stance)
        assertEquals(aggressive.stamina, refused.stamina, 0.001f)

        clock.addAndGet(StanceRules.nanos(StanceRules.SWITCH_COOLDOWN_SECONDS))
        val defensive = snapshot(exchange(GameProtocol.stanceRequest(me, 0, CombatStance.DEFENSIVE))).self()
        assertEquals(CombatStance.DEFENSIVE, defensive.stance)
        assertEquals(aggressive.stamina - StanceRules.SWITCH_COST, defensive.stamina, 0.001f)
        assertEquals(windup.swordSwing, defensive.swordSwing)
        assertTrue(defensive.swordSwingAge > aggressive.swordSwingAge)
        // Повтор той же стойки бесплатен и ничего не сбрасывает.
        assertEquals(defensive.stamina, snapshot(exchange(GameProtocol.stanceRequest(me, 0, CombatStance.DEFENSIVE))).self().stamina, 0.001f)
        // Чужой счётчик возрождений и нехватка сил не пропускают смену.
        refuse(GameProtocol.stanceRequest(me, 1, CombatStance.NEUTRAL))
        val exhausted = createAccount()
        dbPlayers[exhausted.id] = exhausted.copy(x = 0f, z = 0f)
        val tired = exhausted.id
        snapshot(joinAs(tired))
        repeat(5) {
            exchange(GameProtocol.swordWindupRequest(tired, 0, 1, false))
            clock.addAndGet(500_000_000L)
        }
        val empty = snapshot(exchange(GameProtocol.snapshotRequest(tired))).self()
        assertTrue(empty.exhausted)
        refuse(GameProtocol.stanceRequest(tired, 0, CombatStance.AGGRESSIVE))
        assertEquals(CombatStance.NEUTRAL, snapshot(exchange(GameProtocol.snapshotRequest(tired))).self().stance)
    }

    @Test
    fun `stance change does not reset pistol reload`() {
        val account = createAccount(gold = 40)
        joinAs(account.id)
        enterShop(account.id)
        assertEquals(1, snapshot(exchange("BUY ${account.id} 6")).inventory.size)
        exchange(GameProtocol.equipRequest(account.id, Weapon.PISTOL))
        clock.addAndGet(600_000_000L)
        exchange(GameProtocol.fireRequest(account.id, 0f))
        val reloading = snapshot(exchange(GameProtocol.reloadRequest(account.id))).self()
        assertTrue(reloading.reloadSeconds > 0f)

        clock.addAndGet(1_000_000_000L)
        val midway = snapshot(exchange(GameProtocol.snapshotRequest(account.id))).self()
        assertTrue(midway.reloadSeconds < reloading.reloadSeconds)
        val switched = snapshot(exchange(GameProtocol.stanceRequest(account.id, 0, CombatStance.DEFENSIVE))).self()
        assertEquals(CombatStance.DEFENSIVE, switched.stance)
        assertEquals(Weapon.PISTOL, switched.weapon)
        assertEquals(midway.reloadSeconds, switched.reloadSeconds, 0.001f)
        assertTrue(switched.reloadSeconds > 0f)
    }

    @Test
    fun `crouched hero behind the bandit stays unnoticed and lands one backstab`() {
        val me = swordsman(25)
        val bandit = Flintlock.bandit
        val z = bandit.z + 1.2f
        approachCrouching(me, bandit.x, z, yaw = 0f)
        clock.addAndGet(100_000_000L)
        val waiting = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        val unaware = waiting.entities.single { it.id == bandit.id }
        assertEquals(0f, unaware.yaw, 0.001f, "bandit must keep looking away from a crouched hero behind")
        assertEquals(bandit.x, unaware.x, 0.01f)
        assertEquals(bandit.z, unaware.z, 0.01f)

        val attack = GameProtocol.attackRequest(me)
        val hit = snapshot(exchange(attack))
        val event = hit.combat.last { it.attackerId == bandit.id && it.defenderId == me }
        assertEquals(CombatKind.BACKSTAB, event.kind)
        val base = CombatRules.meleeDamage(1, 0, hit.progress!!.meleeDamageBonus(), CombatKind.HIT)
        val expected = StealthRules.backstabDamage(base, 1, 0)
        assertTrue(expected > base)
        assertEquals(expected, event.amount)
        assertEquals(unaware.hp - expected, hit.entities.single { it.id == bandit.id }.hp)
        // Жертва сразу развернулась к обидчику.
        assertTrue(kotlin.math.abs(hit.entities.single { it.id == bandit.id }.yaw) > 2f)

        // Повтор той же команды не даёт второго скрытого удара.
        val repeated = snapshot(exchange(attack))
        assertEquals(1, repeated.combat.count { it.kind == CombatKind.BACKSTAB })
        assertEquals(unaware.hp - expected, repeated.entities.single { it.id == bandit.id }.hp)

        // После разворота враг уже видит героя и следующий удар — обычный.
        clock.addAndGet(600_000_000L)
        val exposed = snapshot(exchange(attack))
        val next = exposed.combat.last {
            it.attackerId == bandit.id && it.defenderId == me && it.kind != CombatKind.BACKSTAB
        }
        assertEquals(CombatKind.HIT, next.kind)
        assertEquals(1, exposed.combat.count { it.kind == CombatKind.BACKSTAB })
    }

    @Test
    fun `standing up behind the bandit gets him noticed before the swing lands`() {
        val me = swordsman(25)
        val bandit = Flintlock.bandit
        val z = bandit.z + 1.2f
        approachCrouching(me, bandit.x, z, yaw = 0f)
        clock.addAndGet(100_000_000L)
        assertEquals(0f, snapshot(exchange(GameProtocol.snapshotRequest(me)))
            .entities.single { it.id == bandit.id }.yaw, 0.001f)

        val py = Terrain.walkingHeight(bandit.x, z)
        exchange(GameProtocol.swordWindupRequest(me, 0)) // замах из приседа
        clock.addAndGet(100_000_000L)
        exchange(GameProtocol.poseRequest(me, bandit.x, py, z, 0f, 0, crouching = false)) // встать до контакта
        clock.addAndGet(100_000_000L)
        val noticed = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        assertTrue(kotlin.math.abs(noticed.entities.single { it.id == bandit.id }.yaw) > 2f,
            "bandit must notice a standing hero behind him")
        exchange(GameProtocol.attackRequest(me)) // контакт ещё впереди: удар ждёт своего момента
        clock.addAndGet(100_000_000L)
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        val event = frame.combat.last { it.attackerId == bandit.id && it.defenderId == me }
        assertEquals(CombatKind.HIT, event.kind)
        val base = CombatRules.meleeDamage(1, 0, frame.progress!!.meleeDamageBonus(), CombatKind.HIT)
        assertEquals(base, event.amount)
    }

    @Test
    fun `crouching right behind the bandit still gets noticed at arm's length`() {
        val me = swordsman(25)
        val bandit = Flintlock.bandit
        val z = bandit.z + 0.6f
        approachCrouching(me, bandit.x, z, yaw = 0f)
        clock.addAndGet(100_000_000L)
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        assertTrue(kotlin.math.abs(frame.entities.single { it.id == bandit.id }.yaw) > 2f)
        val hit = snapshot(exchange(GameProtocol.attackRequest(me)))
        val event = hit.combat.last { it.attackerId == bandit.id && it.defenderId == me }
        assertEquals(CombatKind.HIT, event.kind)
        assertTrue(hit.combat.none { it.kind == CombatKind.BACKSTAB })
    }

    @Test
    fun `wall between the crouched attacker and the bandit blocks the backstab bonus`() {
        val creepX = -29f
        val creepZ = 2.5f
        val px = -30.1f
        val pz = 2.5f
        val py = Terrain.walkingHeight(px, pz)
        val account = createAccount()
        dbPlayers[account.id] = account.copy(x = px, y = py, z = pz)
        val me = account.id
        joinAs(me)
        clock.addAndGet(100_000_000L)
        // Сначала присед (стоя у стены, но далеко от разбойника), потом крип за стеной.
        exchange(GameProtocol.poseRequest(me, px, py, pz, (kotlin.math.PI / 2).toFloat(), 0, crouching = true))
        clock.addAndGet(10_000_000L)
        // Крип стоит по другую сторону стены и смотрит в сторону своего дома,
        // то есть герой у него за спиной; до цели меньше дальности клинка.
        world.placeCreepForTest(
            Flintlock.bandit.id, creepX, creepZ,
            kotlin.math.atan2(Flintlock.bandit.x - creepX, -(Flintlock.bandit.z - creepZ)),
        )
        clock.addAndGet(10_000_000L)
        val before = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        val hero = before.self()
        val bandit = before.entities.single { it.id == Flintlock.bandit.id }
        assertFalse(Flintlock.bladeClear(
            game.shared.ShotPoint(hero.x, hero.y, hero.z),
            game.shared.ShotPoint(bandit.x, bandit.y, bandit.z),
        ), "test spot must have a wall between the fighters")
        assertTrue(kotlin.math.hypot(hero.x - bandit.x, hero.z - bandit.z) < CombatRules.PLAYER_ATTACK_RANGE)
        assertEquals(py, hero.y, 0.05f)
        assertTrue(kotlin.math.abs(bandit.yaw) < 1f, "bandit is still unaware and not turned")

        val frame = snapshot(exchange(GameProtocol.attackRequest(me)))
        val event = frame.combat.last { it.attackerId == Flintlock.bandit.id && it.defenderId == me }
        assertEquals(CombatKind.HIT, event.kind)
        assertTrue(frame.combat.none { it.kind == CombatKind.BACKSTAB })
    }
}
