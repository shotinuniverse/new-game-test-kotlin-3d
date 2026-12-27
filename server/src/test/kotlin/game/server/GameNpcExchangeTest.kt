package game.server

import game.server.entities.Player
import game.server.entities.withProgress
import game.shared.GameProtocol
import game.shared.Attribute
import game.shared.Skill
import game.shared.Terrain
import game.shared.Weapon
import game.shared.WorldCollision
import game.shared.CombatKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GameNpcExchangeTest : GameExchangeFixture() {
    @Test
    fun `cat simulation is shared by observers and advances without players`() {
        world.locked { world.updateWorld() }
        val initial = world.locked { world.snapshot(1).entities.single { it.type == game.shared.WorldRules.CAT_TYPE } }
        repeat(100) {
            clock.addAndGet(100_000_000L)
            world.locked { world.updateWorld() }
        }
        val advanced = world.locked { world.snapshot(1).entities.single { it.type == game.shared.WorldRules.CAT_TYPE } }
        assertTrue(initial.x != advanced.x || initial.z != advanced.z)
        val first = joinWithProgress()
        val second = joinWithProgress()
        val (a, b) = world.locked { world.snapshot(first) to world.snapshot(second) }
        assertEquals(a.entities.single { it.type == game.shared.WorldRules.CAT_TYPE },
            b.entities.single { it.type == game.shared.WorldRules.CAT_TYPE })
        assertEquals(a.entities.single { it.type == game.shared.WorldRules.CAT_TYPE },
            snapshot(exchange(GameProtocol.snapshotRequest(first))).entities.single { it.type == game.shared.WorldRules.CAT_TYPE })
    }

    @Test
    fun `guard patrol and world timestamp use the same test clock`() {
        world.setClockForTest(clock::get, epochStart = 34_000L)
        world.locked { world.updateWorld() }
        val first = world.locked { world.snapshot(1) }
        clock.addAndGet(100_000_000L)
        val second = world.locked {
            world.updateWorld()
            world.snapshot(1)
        }
        assertEquals(34_100L, second.worldTimeMillis)
        assertTrue(second.entities.single { it.id == 2100L }.z > first.entities.single { it.id == 2100L }.z)
    }

    @Test
    fun `observers receive the same fleeing resident positions`() {
        val first = joinWithProgress()
        val initial = snapshot(exchange(GameProtocol.snapshotRequest(first))).entities.first { it.type == "town_resident" }
        val account = createAccount()
        val (x,z) = listOf(initial.x-2f to initial.z, initial.x+2f to initial.z,
            initial.x to initial.z-2f, initial.x to initial.z+2f).first { (x,z) ->
            !WorldCollision.blocked(x,Terrain.walkingHeight(x,z),z)
        }
        dbPlayers[account.id] = account.copy(x = x, y = Terrain.walkingHeight(x,z), z = z)
        val second = account.id
        snapshot(joinAs(second))
        clock.addAndGet(100_000_000L)
        world.locked { world.updateWorld() }
        fun civilians(id: Long) = snapshot(exchange(GameProtocol.snapshotRequest(id))).entities.filter { it.type == "town_resident" }
        val seenFirst = civilians(first)
        val seenSecond = civilians(second)
        assertTrue(seenFirst.any { it.windup })
        assertEquals(seenFirst, seenSecond)
    }

    @Test
    fun `watch retains warnings when player reconnects`() {
        val account = createAccount()
        dbPlayers[account.id] = account.copy(x=-4f,y=Terrain.walkingHeight(-4f,30f),z=30f)
        val id = account.id
        snapshot(joinAs(id))
        world.locked { world.updateWorld() }
        val guard = snapshot(exchange(GameProtocol.snapshotRequest(id))).entities.first {
            it.type == game.shared.WorldRules.CITY_GUARD_TYPE && it.windup
        }
        assertEquals(1,guard.hp)
        exchange(GameProtocol.leaveRequest(id))
        clock.addAndGet(2_000_000_000L)
        world.locked { world.updateWorld() }
        val rejoined = snapshot(joinAs(id))
        assertEquals(1,rejoined.entities.single { it.id == guard.id }.hp)
        assertTrue(rejoined.entities.single { it.id == guard.id }.windup)
    }

    @Test
    fun `resisting after warnings triggers server damage`() {
        val account = createAccount(hp = 100)
        dbPlayers[account.id] = account.copy(x=-4f,y=Terrain.walkingHeight(-4f,30f),z=30f)
        val id = account.id
        snapshot(joinAs(id))
        fun tick(seconds: Long) {
            clock.addAndGet(seconds*1_000_000_000L)
            world.locked { world.updateWorld() }
            exchange(GameProtocol.snapshotRequest(id))
        }
        tick(1)
        val guard = snapshot(exchange(GameProtocol.snapshotRequest(id))).entities.first { it.type == game.shared.WorldRules.CITY_GUARD_TYPE && it.windup }
        tick(4)
        tick(4)
        assertEquals(3,snapshot(exchange(GameProtocol.snapshotRequest(id))).entities.single { it.id == guard.id }.hp)
        exchange(GameProtocol.attackRequest(id))
        tick(1)
        assertTrue(snapshot(exchange(GameProtocol.snapshotRequest(id))).entities.single { it.id == guard.id }.attackProgress >= 0f)
        tick(1)
        val after = snapshot(exchange(GameProtocol.snapshotRequest(id)))
        assertTrue(after.players.single { it.id == id }.hp < 100)
        refuse("INTERACT $id ${guard.id}")
    }

    @Test
    fun `death from city watch charges the fine once`() {
        val account = createAccount(hp = 1, gold = 1500)
        dbPlayers[account.id] = account.copy(x = -4f, y = Terrain.walkingHeight(-4f, 30f), z = 30f)
        val id = account.id
        snapshot(joinAs(id))
        fun tick(seconds: Long) {
            clock.addAndGet(seconds * 1_000_000_000L)
            world.locked { world.updateWorld() }
            exchange(GameProtocol.snapshotRequest(id))
        }
        tick(1); tick(4); tick(4)
        exchange(GameProtocol.attackRequest(id))
        tick(1); tick(1)
        val dead = snapshot(exchange(GameProtocol.snapshotRequest(id))).players.single { it.id == id }
        assertTrue(dead.isDead)
        assertEquals(500, dead.gold)
        tick(1)
        assertEquals(500, snapshot(exchange(GameProtocol.snapshotRequest(id))).players.single { it.id == id }.gold)
    }

    @Test
    fun `city watch attack respects a raised front block`() {
        val account = createAccount(hp = 100)
        var progress = game.shared.CharacterProgress.START
        for (strength in 2..9) progress = progress.raise(Attribute.STRENGTH, 10, strength)!!
        dbPlayers[account.id] = account.copy(x = -4f, y = Terrain.walkingHeight(-4f, 29f), z = 29f)
            .withProgress(progress.practice(Skill.ONE_HANDED, 100))
        val id = account.id
        snapshot(joinAs(id))
        fun tick(nanos: Long) {
            clock.addAndGet(nanos)
            world.locked { world.updateWorld() }
            exchange(GameProtocol.snapshotRequest(id))
        }
        tick(1_000_000_000L); tick(4_000_000_000L); tick(4_000_000_000L)
        exchange(GameProtocol.attackRequest(id))
        tick(1_000_000_000L)
        val frame = snapshot(exchange(GameProtocol.snapshotRequest(id)))
        val hero = frame.players.single { it.id == id }
        val guard = frame.entities.single { it.id == 2100L }
        val yaw = kotlin.math.atan2(guard.x - hero.x, hero.z - guard.z)
        exchange(GameProtocol.poseRequest(id, hero.x, hero.y, hero.z, yaw, 0, true))
        tick(500_000_000L)
        val result = snapshot(exchange(GameProtocol.snapshotRequest(id)))
        assertTrue(result.combat.any { it.kind == game.shared.CombatKind.ABSORBED && it.amount > 0 })
    }

    @Test
    fun `watch warns follows and accepts surrender only once`() {
        val account = createAccount(gold = 400)
        dbPlayers[account.id] = account.copy(x=-4f,y=Terrain.walkingHeight(-4f,30f),z=30f,gold=400)
        val first = account.id
        snapshot(joinAs(first))
        val second = joinWithProgress()
        fun tick(seconds: Long) {
            clock.addAndGet(seconds*1_000_000_000L)
            world.locked { world.updateWorld() }
        }
        tick(1)
        var frame = snapshot(exchange(GameProtocol.snapshotRequest(first)))
        val guard = frame.entities.first { it.type == game.shared.WorldRules.CITY_GUARD_TYPE && it.windup }
        assertEquals(1,guard.hp)
        refuse("INTERACT $first ${guard.id}")
        tick(4)
        exchange(GameProtocol.snapshotRequest(first))
        tick(4)
        frame = snapshot(exchange(GameProtocol.snapshotRequest(first)))
        assertEquals(3,frame.entities.single { it.id == guard.id }.hp)
        assertTrue(frame.entities.count { it.type == game.shared.WorldRules.CITY_GUARD_TYPE && it.windup } == 2)
        assertEquals(3,snapshot(exchange(GameProtocol.snapshotRequest(second))).entities.single { it.id == guard.id }.hp)
        refuse("INTERACT $second ${guard.id}")
        val surrendered = snapshot(exchange("INTERACT $first ${guard.id}"))
        assertEquals(Weapon.HOLSTERED,surrendered.players.single { it.id == first }.weapon)
        assertEquals(100,surrendered.players.single { it.id == first }.gold)
        refuse("INTERACT $first ${guard.id}")
    }
}
