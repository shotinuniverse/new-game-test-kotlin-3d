package game.server

import game.server.entities.Inventory
import game.server.entities.Player
import game.server.entities.withProgress
import game.shared.GameProtocol
import game.shared.Skill
import game.shared.Terrain
import game.shared.Weapon
import game.shared.WorldCollision
import game.shared.StaminaRules
import game.shared.WoundKind
import game.shared.WoundRules
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get

class GameMovementExchangeTest : GameExchangeFixture() {
    @Test
    fun `movement budget is independent of packet rate`() {
        val distances = listOf(10, 30, 120).map { rate ->
            val runner = snapshot(exchange("JOIN")).selfId
            val walker = snapshot(exchange("JOIN")).selfId
            val start = clock.get()
            for (i in 1..rate) {
                clock.set(start + i * 1_000_000_000L / rate)
                world.setPose(runner, 30f, 0f, 0f, 0f, 0)
                world.move(walker, 1, -1, 0)
            }
            val run = exchange(GameProtocol.snapshotRequest(runner)).self()
            val walk = exchange(GameProtocol.snapshotRequest(walker)).self()
            run.x to kotlin.math.hypot(walk.x, walk.z)
        }
        for ((run, walk) in distances) {
            assertEquals(WorldCollision.MAX_HORIZONTAL_SPEED + WorldCollision.POSE_SLACK, run, 0.001f, distances.toString())
            assertEquals(WorldCollision.WALK_SPEED, walk, 0.001f, distances.toString())
        }
    }

    @Test
    fun `move and pose cannot spend the same elapsed time twice`() {
        val id = snapshot(exchange("JOIN")).selfId
        clock.addAndGet(1_000_000_000L)
        world.move(id, 0, 1, 0)
        repeat(10) { world.setPose(id, 20f, 0f, 0f, 0f, 0) }
        val x = exchange(GameProtocol.snapshotRequest(id)).self().x
        assertEquals(WorldCollision.WALK_SPEED * WorldCollision.POSE_BUDGET_SECONDS + WorldCollision.POSE_SLACK, x, 0.001f)
        clock.addAndGet(100_000_000L)
        world.setPose(id, 20f, 0f, 0f, 0f, 0)
        world.move(id, 0, 1, 0)
        val after = exchange(GameProtocol.snapshotRequest(id)).self()
        assertEquals(x + WorldCollision.MAX_HORIZONTAL_SPEED * 0.1f, after.x, 0.001f)
    }

    @Test
    fun `two clients share the server player list after a move`() {
        val first = snapshot(exchange("JOIN")).selfId
        val secondJoin = exchange("JOIN")
        val second = snapshot(secondJoin).selfId
        assertNotEquals(first, second)
        assertEquals(listOf(first, second), snapshot(secondJoin).players.map { it.id })

        clock.addAndGet(100_000_000L)
        val movedBody = exchange(GameProtocol.moveRequest(first, 1, 0, 0))
        val moved = snapshot(movedBody)
        val mover = moved.players.first { it.id == first }
        assertTrue(mover.z < -0.2f) { "Expected forward motion, z=${mover.z}" }
        // Чужой шаг не двигает второго игрока с места
        assertEquals(0f, moved.players.first { it.id == second }.x, 0.001f)

        val seenByOther = exchange(GameProtocol.moveRequest(second, 0, 0, 0))
        assertEquals(snapshot(movedBody).players, snapshot(seenByOther).players)
    }

    @Test
    fun `pose is stored and seen by other players`() {
        val joined = snapshot(exchange("JOIN")).selfId
        val other = snapshot(exchange("JOIN")).selfId

        // Сервер переносит только шаг, на который хватает времени с последней команды
        approach(joined, 1.5f, 0.75f, -2.25f, 1.25f)
        val posed = snapshot(exchange(GameProtocol.poseRequest(joined, 1.5f, 0.75f, -2.25f, 1.25f)))
        val me = posed.players.first { it.id == joined }
        assertEquals(1.5f, me.x, 0.001f)
        assertEquals(0.75f, me.y, 0.001f)
        assertEquals(-2.25f, me.z, 0.001f)
        assertEquals(1.25f, me.yaw, 0.001f)

        clock.addAndGet(100_000_000L)
        val seenByOther = snapshot(exchange(GameProtocol.moveRequest(other, 0, 0, 0)))
        assertEquals(me, seenByOther.players.first { it.id == joined })

        refuse("POSE 99 1 0 0 0")
        refuse("POSE 1 a 0 0 0")
        refuse("POSE 1 NaN 0 0 0")
    }

    @Test
    fun `snapshot refresh sees other players without updating pose`() {
        val me = snapshot(exchange("JOIN")).selfId
        val other = snapshot(exchange("JOIN")).selfId
        approach(other, 5f, 0f, -2f)

        val refreshed = snapshot(exchange(GameProtocol.snapshotRequest(me)))
        assertEquals(0f, refreshed.players.first { it.id == me }.x)
        assertEquals(5f, refreshed.players.first { it.id == other }.x, 0.05f)
        exchange(GameProtocol.leaveRequest(other))
        assertEquals(listOf(me), snapshot(exchange(GameProtocol.snapshotRequest(me))).players.map { it.id })
    }

    @Test
    fun `pose far from the centre is kept and restored on rejoin`() {
        val me = snapshot(exchange("JOIN")).selfId

        approach(me, 12.5f, 0.75f, -22.25f, 1.25f)
        exchange(GameProtocol.leaveRequest(me))
        val rejoined = joinAs(me).self()
        assertEquals(12.5f, rejoined.x, 0.001f)
        assertEquals(0.75f, rejoined.y, 0.001f)
        assertEquals(-22.25f, rejoined.z, 0.001f)
        assertEquals(1.25f, rejoined.yaw, 0.001f)

        clock.addAndGet(50_000_000L)
        val nudged = exchange(GameProtocol.poseRequest(me, 99f, -99f, 40f, 0f)).self()
        val step = kotlin.math.sqrt(
            (nudged.x - rejoined.x) * (nudged.x - rejoined.x) + (nudged.z - rejoined.z) * (nudged.z - rejoined.z),
        )
        val budget = WorldCollision.MAX_HORIZONTAL_SPEED * 0.05f + WorldCollision.POSE_SLACK + 0.05f
        assertTrue(step <= budget) { "Teleport step $step, budget $budget" }

        approach(me, 90f, -40f, 90f)
        val edge = exchange(GameProtocol.snapshotRequest(me)).self()
        assertEquals(WorldCollision.MAP_LIMIT, edge.x, 0.05f)
        assertEquals(Terrain.height(edge.x, edge.z), edge.y, 0.05f)
        assertEquals(WorldCollision.MAP_LIMIT, edge.z, 0.05f)
    }

    @Test
    fun `a pose into a cube stops outside it`() {
        val me = snapshot(exchange("JOIN")).selfId
        approach(me, 3f, 0f, -1.2f)
        clock.addAndGet(250_000_000L)
        val stopped = exchange(GameProtocol.poseRequest(me, 3f, 0f, -3f, 0f)).self()
        assertTrue(stopped.z > -2.15f && stopped.z < -1.2f) { "z=${stopped.z}" }
        assertTrue(!WorldCollision.blocked(stopped.x, stopped.y, stopped.z))
    }

    @Test
    fun `dodge cost cooldown and direction are decided by the server`() {
        val join = exchange("JOIN")
        val me = snapshot(join).selfId
        val observer = snapshot(exchange("JOIN")).selfId
        val start = snapshot(join).players.single { it.id == me }
        assertEquals(StaminaRules.MAX, start.stamina, 0.001f)
        assertEquals(-1f, start.dodgeAge, 0.001f)

        val first = snapshot(exchange(GameProtocol.dodgeRequest(me, 0)))
        val dodger = first.players.single { it.id == me }
        assertEquals(1, dodger.dodgeSerial)
        assertEquals(StaminaRules.MAX - StaminaRules.DODGE_COST, dodger.stamina, 0.001f)
        assertTrue(dodger.dodgeAge in 0f..StaminaRules.DODGE_SECONDS)
        assertEquals(0f, dodger.dodgeDirX, 0.001f)
        assertEquals(1f, dodger.dodgeDirZ, 0.001f)
        // Другой игрок видит ту же серию, запас и направление.
        val seen = snapshot(exchange(GameProtocol.snapshotRequest(observer))).players.single { it.id == me }
        assertEquals(dodger, seen)

        // Сколько ни повторяй команду в том же окне, серия и запас не меняются.
        repeat(8) {
            val again = snapshot(exchange(GameProtocol.dodgeRequest(me, 0))).self()
            assertEquals(1, again.dodgeSerial)
            assertEquals(dodger.stamina, again.stamina, 0.001f)
        }

        clock.addAndGet(300_000_000L)
        assertEquals(-1f, snapshot(exchange(GameProtocol.snapshotRequest(me))).self().dodgeAge, 0.001f)
        clock.addAndGet(620_000_000L)
        val second = snapshot(exchange(GameProtocol.dodgeRequest(me, 0, 1, 0))).self()
        assertEquals(2, second.dodgeSerial)
        assertEquals(StaminaRules.MAX - 2 * StaminaRules.DODGE_COST, second.stamina, 0.001f)
        assertEquals(0f, second.dodgeDirX, 0.001f)
        assertEquals(-1f, second.dodgeDirZ, 0.001f)
    }

    @Test
    fun `repeated dodges exhaust stamina and exhaustion blocks the next one`() {
        val me = snapshot(exchange("JOIN")).selfId
        fun dodge() = snapshot(exchange(GameProtocol.dodgeRequest(me, 0))).self()
        var last = dodge()
        assertEquals(1, last.dodgeSerial)
        repeat(3) {
            clock.addAndGet(900_000_000L)
            last = dodge()
        }
        assertEquals(4, last.dodgeSerial)
        assertEquals(0f, last.stamina, 0.001f)
        assertTrue(last.exhausted)

        clock.addAndGet(900_000_000L)
        val refused = dodge()
        assertEquals(4, refused.dodgeSerial)
        assertEquals(0f, refused.stamina, 0.001f)
        assertTrue(refused.exhausted)

        // After the recovery delay and idle rest, 30 stamina clears exhaustion.
        clock.addAndGet(2_100_000_000L)
        val rested = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertTrue(!rested.exhausted) { "stamina=${rested.stamina}" }
        assertTrue(rested.stamina in StaminaRules.EXHAUSTION_CLEAR..StaminaRules.EXHAUSTION_CLEAR + 6f) {
            "stamina=${rested.stamina}"
        }
        val paid = dodge()
        assertEquals(5, paid.dodgeSerial)
        assertEquals(rested.stamina - StaminaRules.DODGE_COST, paid.stamina, 0.001f)
    }

    @Test
    fun `blocked stance refuses dodge on the server and releasing it reopens the maneuver`() {
        val account = createAccount()
        val progress = game.shared.CharacterProgress.START.practice(Skill.ONE_HANDED, 25 * 4)
        dbPlayers[account.id] = account.withProgress(progress)
        val me = account.id
        val joined = snapshot(joinAs(me)).players.single { it.id == me }
        val blocking = snapshot(
            exchange(GameProtocol.poseRequest(me, joined.x, joined.y, joined.z, 0f, 0, true)),
        ).self()
        assertTrue(blocking.blocking)
        val refused = snapshot(exchange(GameProtocol.dodgeRequest(me, 0, 1, 0))).self()
        assertEquals(0, refused.dodgeSerial)
        assertEquals(StaminaRules.MAX, refused.stamina, 0.001f)

        val lowered = snapshot(
            exchange(GameProtocol.poseRequest(me, joined.x, joined.y, joined.z, 0f, 0, false)),
        ).self()
        assertTrue(!lowered.blocking)
        val allowed = snapshot(exchange(GameProtocol.dodgeRequest(me, 0, 1, 0))).self()
        assertEquals(1, allowed.dodgeSerial)
        assertEquals(StaminaRules.MAX - StaminaRules.DODGE_COST, allowed.stamina, 0.001f)

        // A stale respawn counter cannot trigger the maneuver either.
        val stale = snapshot(exchange(GameProtocol.dodgeRequest(me, 7, 0, 0))).self()
        assertEquals(1, stale.dodgeSerial)
    }

    @Test
    fun `weapon draw and reload keep dodge closed on the server`() {
        fun pistolOwner(): Long {
            val account = createAccount(gold = 40)
            joinAs(account.id)
            enterShop(account.id)
            assertEquals(1, snapshot(exchange("BUY ${account.id} 6")).inventory.size)
            return account.id
        }

        val drawing = pistolOwner()
        exchange(GameProtocol.equipRequest(drawing, Weapon.PISTOL))
        val duringDraw = snapshot(exchange(GameProtocol.dodgeRequest(drawing, 0))).self()
        assertEquals(0, duringDraw.dodgeSerial)
        assertEquals(StaminaRules.MAX, duringDraw.stamina, 0.001f)
        clock.addAndGet(600_000_000L)
        val afterDraw = snapshot(exchange(GameProtocol.dodgeRequest(drawing, 0))).self()
        assertEquals(1, afterDraw.dodgeSerial)
        assertEquals(StaminaRules.MAX - StaminaRules.DODGE_COST, afterDraw.stamina, 0.001f)

        val reloading = pistolOwner()
        exchange(GameProtocol.equipRequest(reloading, Weapon.PISTOL))
        clock.addAndGet(600_000_000L)
        val shot = snapshot(exchange(GameProtocol.fireRequest(reloading, 0f))).self()
        assertTrue(!shot.pistolLoaded)
        val reload = snapshot(exchange(GameProtocol.reloadRequest(reloading))).self()
        assertTrue(reload.reloadSeconds > 0f)
        val duringReload = snapshot(exchange(GameProtocol.dodgeRequest(reloading, 0))).self()
        assertEquals(0, duringReload.dodgeSerial)
        assertEquals(StaminaRules.MAX, duringReload.stamina, 0.001f)
        clock.addAndGet(4_000_000_000L)
        val loaded = snapshot(exchange(GameProtocol.snapshotRequest(reloading))).self()
        assertTrue(loaded.pistolLoaded)
        val afterReload = snapshot(exchange(GameProtocol.dodgeRequest(reloading, 0))).self()
        assertEquals(1, afterReload.dodgeSerial)
    }

    @Test
    fun `airborne and sword recovery close dodge until the state changes`() {
        val jumping = snapshot(exchange("JOIN")).selfId
        clock.addAndGet(250_000_000L)
        val air = snapshot(exchange(GameProtocol.poseRequest(jumping, 0f, 1.5f, 0f, 0f))).self()
        assertTrue(air.y > 1f)
        assertEquals(0, snapshot(exchange(GameProtocol.dodgeRequest(jumping, 0))).self().dodgeSerial)
        clock.addAndGet(250_000_000L)
        val grounded = snapshot(exchange(GameProtocol.poseRequest(jumping, 0f, 0f, 0f, 0f))).self()
        assertEquals(0f, grounded.y, 0.001f)
        val landedDodge = snapshot(exchange(GameProtocol.dodgeRequest(jumping, 0))).self()
        assertEquals(1, landedDodge.dodgeSerial)
        assertEquals(StaminaRules.MAX - StaminaRules.DODGE_COST, landedDodge.stamina, 0.001f)

        val fighter = snapshot(exchange("JOIN")).selfId
        exchange(GameProtocol.swordWindupRequest(fighter, 0, 1, false))
        val afterWindup = snapshot(exchange(GameProtocol.snapshotRequest(fighter))).self()
        assertEquals(StaminaRules.MAX - 20f, afterWindup.stamina, 0.001f)
        val duringSwing = snapshot(exchange(GameProtocol.dodgeRequest(fighter, 0))).self()
        assertEquals(0, duringSwing.dodgeSerial)
        assertEquals(afterWindup.stamina, duringSwing.stamina, 0.001f)
        clock.addAndGet(500_000_000L)
        val afterSwing = snapshot(exchange(GameProtocol.dodgeRequest(fighter, 0))).self()
        assertEquals(1, afterSwing.dodgeSerial)
        assertEquals(afterWindup.stamina - StaminaRules.DODGE_COST, afterSwing.stamina, 0.001f)
        // Neither a raised guard nor a new windup starts during the dodge.
        val blockedDuringDodge = snapshot(
            exchange(GameProtocol.poseRequest(fighter, 0f, 0f, 0f, 0f, 0, true)),
        ).self()
        assertTrue(!blockedDuringDodge.blocking)
        refuse(GameProtocol.swordWindupRequest(fighter, 0, 1, false))
        assertEquals(afterSwing.stamina, snapshot(exchange(GameProtocol.snapshotRequest(fighter))).self().stamina, 0.001f)
    }

    @Test
    fun `sprint intent charges stamina on the server and rest restores it`() {
        val me = snapshot(exchange("JOIN")).selfId
        clock.addAndGet(250_000_000L)
        val ran = snapshot(
            exchange(GameProtocol.poseRequest(me, 1.35f, 0f, 0f, 0f, 0, false, true)),
        ).self()
        assertEquals(1.35f, ran.x, 0.01f)
        assertEquals(
            StaminaRules.MAX - StaminaRules.SPRINT_DRAIN_PER_SECOND * 0.25f, ran.stamina, 0.01f,
        )
        clock.addAndGet(250_000_000L)
        val walked = snapshot(exchange(GameProtocol.poseRequest(me, 1.9f, 0f, 0f, 0f))).self()
        assertEquals(ran.stamina, walked.stamina, 0.01f)
        clock.addAndGet(2_000_000_000L)
        val rested = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertEquals(StaminaRules.MAX, rested.stamina, 0.01f)
        assertTrue(!rested.exhausted)
    }

    @Test
    fun `final fast pose without sprint flag still exhausts stamina at zero`() {
        val me = snapshot(exchange("JOIN")).selfId
        var hero = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        var x = 0f
        repeat(79) {
            clock.addAndGet(100_000_000L)
            x = if (x == 0f) 0.4f else 0f
            hero = snapshot(exchange(GameProtocol.poseRequest(me, x, hero.y, hero.z, 0f, 0, false, true))).self()
        }
        assertEquals(1.25f, hero.stamina, 0.01f)
        assertTrue(!hero.exhausted)

        // Клиент уже остановился из-за нуля и снял SPRINT, но этот шаг всё ещё быстрый.
        clock.addAndGet(100_000_000L)
        x = if (x == 0f) 0.4f else 0f
        val exhausted = snapshot(exchange(GameProtocol.poseRequest(me, x, hero.y, hero.z, 0f))).self()
        assertEquals(0f, exhausted.stamina, 0.001f)
        assertTrue(exhausted.exhausted)
    }

    @Test
    fun `leg wounded sprint still costs server stamina`() {
        val me = snapshot(exchange("JOIN")).selfId
        world.locked { world.inflictWoundForTest(me, WoundKind.LEG) }
        clock.addAndGet(250_000_000L)
        val step = 1.35f * WoundRules.LEG_SPEED
        val ran = snapshot(exchange(GameProtocol.poseRequest(me, step, 0f, 0f, 0f, 0, false, true))).self()
        assertEquals(step, ran.x, 0.01f)
        assertEquals(StaminaRules.MAX - StaminaRules.SPRINT_DRAIN_PER_SECOND * 0.25f, ran.stamina, 0.01f)
    }

    @Test
    fun `continuous sprint drains stamina across regular network snapshots`() {
        val me = snapshot(exchange("JOIN")).selfId
        var hero = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        var destination = 2f
        repeat(100) {
            clock.addAndGet(50_000_000L)
            hero = snapshot(exchange(GameProtocol.poseRequest(me, destination, hero.y, hero.z,
                hero.yaw, hero.respawnCount, false, true))).self()
            if (kotlin.math.abs(hero.x - destination) < 0.3f) destination = -destination
            // Other clients may request snapshots between movement packets.
            hero = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        }
        assertTrue(hero.stamina < 45f, "server stamina=${hero.stamina}, x=${hero.x}, z=${hero.z}")
    }

    @Test
    fun `dodge adds no range at any pose packet rate and no distance without time`() {
        val distances = listOf(10, 30, 120).map { rate ->
            val me = snapshot(exchange("JOIN")).selfId
            val start = clock.get()
            assertTrue(world.dodge(me, 0, 0, 0) != null)
            for (i in 1..rate) {
                clock.set(start + i * 500_000_000L / rate)
                world.setPose(me, 30f, 0f, 0f, 0f, 0)
            }
            val x = world.snapshot(me).players.single { it.id == me }.x
            clock.set(start)
            x
        }
        val limit = WorldCollision.MAX_HORIZONTAL_SPEED * 0.5f + WorldCollision.POSE_SLACK + 0.001f
        for (distance in distances) {
            assertTrue(distance <= limit) { "Dodge carried $distance, budget $limit" }
            assertEquals(distances.first(), distance, 0.02f, distances.toString())
        }

        val me = snapshot(exchange("JOIN")).selfId
        val start = clock.get()
        world.dodge(me, 0, 0, 0)
        clock.set(start + 500_000_000L)
        world.setPose(me, 30f, 0f, 0f, 0f, 0)
        val moved = world.snapshot(me).players.single { it.id == me }.x
        world.setPose(me, 30f, 0f, 0f, 0f, 0)
        assertEquals(moved, world.snapshot(me).players.single { it.id == me }.x, 0.0001f)
    }

    @Test
    fun `dodge stops at a wall and works from a raised platform edge`() {
        val walled = createAccount()
        dbPlayers[walled.id] = walled.copy(x = 3f, y = 0f, z = -1.2f)
        val me = walled.id
        val joined = snapshot(joinAs(me)).self()
        assertEquals(0f, joined.y, 0.01f)
        assertEquals(1, snapshot(exchange(GameProtocol.dodgeRequest(me, 0, 1, 0))).self().dodgeSerial)
        repeat(20) {
            clock.addAndGet(17_000_000L)
            val here = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
            exchange(GameProtocol.poseRequest(me, here.x, here.y, here.z - 0.09f, 0f))
        }
        val stopped = snapshot(exchange(GameProtocol.snapshotRequest(me))).self()
        assertTrue(stopped.z >= -2.1f - 0.001f, "Tunnelled into the cube: z=${stopped.z}")
        assertTrue(stopped.z < -1.5f, "Should advance to the cube face, z=${stopped.z}")
        assertTrue(!WorldCollision.blocked(stopped.x, stopped.y, stopped.z))

        val raised = createAccount()
        dbPlayers[raised.id] = raised.copy(x = 3f, y = 1.6f, z = 3f)
        val top = raised.id
        val platform = snapshot(joinAs(top)).self()
        assertEquals(1.6f, platform.y, 0.001f)
        val onPlatform = snapshot(exchange(GameProtocol.dodgeRequest(top, 0))).self()
        assertEquals(1, onPlatform.dodgeSerial)
        assertEquals(StaminaRules.MAX - StaminaRules.DODGE_COST, onPlatform.stamina, 0.001f)
        clock.addAndGet(300_000_000L)
        val edge = snapshot(exchange(GameProtocol.poseRequest(top, 3f, 1.6f, 4.4f, 0f))).self()
        assertEquals(4.4f, edge.z, 0.05f)
        clock.addAndGet(200_000_000L)
        val landed = snapshot(exchange(GameProtocol.poseRequest(top, 3f, 0f, 4.4f, 0f))).self()
        assertTrue(landed.y < 0.1f, "Should land below the platform, y=${landed.y}")
        assertTrue(!WorldCollision.blocked(landed.x, landed.y, landed.z))
    }
}
