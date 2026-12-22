package game.client

import game.shared.PlayerSnapshot
import game.shared.StaminaRules
import game.shared.Terrain
import game.shared.Weapon
import game.shared.WorldCollision
import org.joml.Vector3f
import kotlin.math.hypot
import kotlin.test.*

class DodgeTest {
    private fun hero(x: Float = 0f, z: Float = 0f) = Player().apply {
        position.set(x,Terrain.walkingHeight(x,z),z)
        onGround = true
    }
    @Test fun dodgeConsumesStaminaMovesBackwardsAndHasCooldown() {
        val player = hero()
        assertTrue(player.dodge(PlayerInput()))
        assertEquals(75f,player.stamina)
        assertFalse(player.dodge(PlayerInput()))
        repeat(12) { player.update(0.02f,PlayerInput(),emptyList()) }
        assertTrue(player.position.z > 0.2f)
        assertTrue(player.position.z < 2f)
        assertTrue(kotlin.math.abs(player.position.x) < 0.01f)
        assertFalse(player.dodge(PlayerInput()))
    }
    @Test fun dodgeRequiresGroundAndCannotStartWhileBlocking() {
        val player = hero()
        player.onGround = false
        assertFalse(player.dodge(PlayerInput()))
        player.onGround = true
        player.blocking = true
        assertFalse(player.dodge(PlayerInput()))
        assertEquals(100f,player.stamina)
    }

    @Test fun dodgeCostIsFixedAndExhaustionStopsTheNextOne() {
        val player = hero()
        player.initializeLocal(PlayerSnapshot(1, 0f, 0f, 0f, 0f, stamina = 25f))
        assertEquals(25f, player.stamina)
        assertFalse(player.exhausted)
        assertTrue(player.dodge(PlayerInput()))
        assertEquals(0f, player.stamina)
        assertTrue(player.exhausted)
        repeat(60) { player.update(0.02f, PlayerInput(), emptyList()) }
        assertFalse(player.dodging)
        assertFalse(player.dodge(PlayerInput()))
        assertEquals(0f, player.stamina)
    }

    @Test fun transitionsBlockAttackJumpAndReloadAsDocumented() {
        val crouched = hero()
        crouched.isCrouching = true
        assertFalse(crouched.dodge(PlayerInput()))

        val drawing = hero()
        drawing.equip(Weapon.PISTOL)
        assertFalse(drawing.dodge(PlayerInput()))
        drawing.updateAnimations(1f)
        assertTrue(drawing.weaponReady)
        assertTrue(drawing.dodge(PlayerInput()))

        val reloading = hero()
        reloading.pistolReloading = true
        assertFalse(reloading.dodge(PlayerInput()))
        reloading.pistolReloading = false
        assertTrue(reloading.dodge(PlayerInput()))

        val swinging = hero()
        swinging.combo.press { true }
        assertTrue(swinging.attackCooldown > 0f)
        assertFalse(swinging.dodge(PlayerInput()))
        repeat(30) { swinging.combo.advance(0.02f) }
        assertEquals(0f, swinging.attackCooldown)
        assertTrue(swinging.dodge(PlayerInput()))
        assertFalse(swinging.dodging && swinging.blocking)
    }

    @Test fun jumpingDoesNotStartOrCancelDuringDodge() {
        val player = hero()
        assertTrue(player.dodge(PlayerInput()))
        repeat(5) { player.update(0.02f, PlayerInput(jump = true), emptyList()) }
        assertTrue(player.dodging)
        assertTrue(player.onGround)
        assertEquals(Terrain.walkingHeight(0f, player.position.z), player.position.y, 0.001f)
    }

    @Test fun diagonalDodgeHasTheSameDistanceAsStraight() {
        fun dodgeDistance(input: PlayerInput): Float {
            val player = hero()
            assertTrue(player.dodge(input))
            // 13 * 0.02 = 0.26 s — всё ещё внутри окна манёвра 0.28 s.
            repeat(13) { player.update(0.02f, input, emptyList()) }
            return hypot(player.position.x, player.position.z)
        }
        val straight = dodgeDistance(PlayerInput())
        val diagonal = dodgeDistance(PlayerInput(forward = true, right = true))
        assertTrue(straight > 0.6f, "straight=$straight")
        assertEquals(straight, diagonal, 0.02f)
    }

    @Test fun lowFpsDoesNotAddDodgeRange() {
        fun simulate(fps: Int): Float {
            val player = hero()
            assertTrue(player.dodge(PlayerInput()))
            val dt = kotlin.math.min(1f / fps, 0.1f)
            val steps = kotlin.math.floor(0.6f / dt + 0.0001f).toInt()
            repeat(steps) { player.update(dt, PlayerInput(), emptyList()) }
            return player.position.z
        }
        val distances = listOf(5, 10, 30, 60, 144).associateWith(::simulate)
        val honest = distances.getValue(144)
        for ((fps, distance) in distances) {
            assertTrue(distance <= honest + 0.03f, "fps=$fps carried $distance vs $honest")
            assertTrue(distance <= WorldCollision.MAX_HORIZONTAL_SPEED * 0.6f + 0.01f, "fps=$fps distance=$distance")
        }
    }

    @Test fun lowFpsDodgeCannotTunnelThroughThinWall() {
        val wall = InteractableObject(Vector3f(0f, 0f, 35f), width = 3f, height = 2f, depth = 0.2f, name = "Тонкая стена")
        val solids = listOf(wall)
        for (fps in listOf(10, 60)) {
            val player = hero(0f, 35.25f) // корпус уже касается стены z=35.1
            player.update(0.02f, PlayerInput(), solids)
            assertTrue(player.onGround)
            val run = PlayerInput(forward = true)
            assertTrue(player.dodge(run), "fps=$fps")
            repeat(kotlin.math.round(0.6f * fps).toInt()) { player.update(1f / fps, run, solids) }
            assertTrue(player.position.z >= 35.25f - 0.001f, "fps=$fps tunneled to z=${player.position.z}")
            assertTrue(player.position.z - 0.15f >= wall.position.z + 0.1f - 0.001f, "body inside the wall at fps=$fps")
        }
    }

    @Test fun dodgeStartsOnPlatformAndFallsOffItsEdge() {
        val cubes = WorldCollision.CUBES.map {
            InteractableObject(Vector3f(it.x, it.y, it.z), it.width, it.height, it.depth, it.name)
        }
        val player = Player()
        player.position.set(3f, 1.6f, 3f)
        repeat(30) { player.update(1f / 60f, PlayerInput(), cubes) }
        assertTrue(player.onGround)
        assertEquals(1.6f, player.position.y, 0.001f)
        assertTrue(player.dodge(PlayerInput()))
        repeat(60) { player.update(1f / 60f, PlayerInput(), cubes) }
        assertTrue(player.position.z > 3.4f, "Should leave the platform, z=${player.position.z}")
        assertTrue(player.onGround)
        assertTrue(player.position.y < 1f, "Should fall to the ground, y=${player.position.y}")
        assertEquals(Terrain.walkingHeight(player.position.x, player.position.z), player.position.y, 0.05f)
        assertFalse(WorldCollision.blocked(player.position.x, player.position.y, player.position.z))
    }

    @Test fun serverReconciliationAdoptsPenaltiesAndRollsBackRefusedPrediction() {
        val player = hero()
        player.initializeLocal(PlayerSnapshot(1, 0f, 0f, 0f, 0f, stamina = 40f))
        assertEquals(40f, player.stamina)
        assertTrue(player.dodge(PlayerInput()))
        player.awaitDodgeAck()
        assertEquals(15f, player.stamina)
        // Снимок сервера, снятый до обработки команды, не откатывает предсказание.
        player.applyServerState(PlayerSnapshot(1, 0f, 0f, 0f, 0f, stamina = 40f))
        assertEquals(15f, player.stamina)
        // Сервер не подтвердил серию — после окна предсказания его запас становится главным.
        repeat(30) { player.update(0.02f, PlayerInput(), emptyList()) }
        player.applyServerState(PlayerSnapshot(1, 0f, 0f, 0f, 0f, stamina = 40f))
        assertEquals(40f, player.stamina)
        assertFalse(player.dodging)
        // Сервер списал больше — применяем сразу, включая одышку.
        player.applyServerState(PlayerSnapshot(1, 0f, 0f, 0f, 0f, stamina = 22f, exhausted = true))
        assertEquals(22f, player.stamina)
        assertTrue(player.exhausted)
    }

    @Test fun remotePlayerGetsReadableDodgePoseFromSnapshot() {
        val remote = Player()
        val first = PlayerSnapshot(7, 0f, 0f, 0f, 0f)
        remote.adopt(first)
        assertNull(remote.dodgePose())
        remote.adopt(first.copy(dodgeSerial = 1, dodgeAge = 0.05f, dodgeDirX = 0f, dodgeDirZ = 1f, stamina = 75f))
        val pose = remote.dodgePose()
        assertNotNull(pose)
        assertEquals(0.05f / StaminaRules.DODGE_SECONDS, pose.progress, 0.01f)
        assertEquals(-1f, pose.forward, 0.001f)
        assertEquals(0f, pose.strafe, 0.001f)
        remote.updateAnimations(0.1f)
        assertNotNull(remote.dodgePose())
        remote.updateAnimations(0.2f)
        assertNull(remote.dodgePose())
        // Серия сменилась уже после окна манёвра — анимацию всё равно показываем один раз.
        remote.adopt(first.copy(dodgeSerial = 2, dodgeAge = -1f, stamina = 50f))
        assertNotNull(remote.dodgePose())
    }

    @Test fun skeletalDodgePoseIsVisibleAndReturnsToNeutral() {
        val model = SkeletalModel()
        SkeletalAnimator.animate(model, SkeletalAnimator.State.IDLE, 0f, 0f)
        val neutralRoot = model.root.animPos.y
        val neutralSpine = model.spine.animRot.x
        SkeletalAnimator.dodge(model, 0.5f, 1f, 0f)
        assertTrue(model.root.animPos.y < neutralRoot - 0.08f)
        assertTrue(model.spine.animRot.x > neutralSpine + 0.15f)
        assertTrue(model.leftArm.animRot.z > 0.2f)
        assertTrue(model.leftKnee.animRot.x > 0.5f)

        SkeletalAnimator.animate(model, SkeletalAnimator.State.IDLE, 0f, 0f)
        SkeletalAnimator.dodge(model, 1f, -1f, 0f)
        assertEquals(neutralRoot, model.root.animPos.y, 0.0001f)
        assertEquals(neutralSpine, model.spine.animRot.x, 0.0001f)

        SkeletalAnimator.animate(model, SkeletalAnimator.State.IDLE, 0f, 0f)
        SkeletalAnimator.dodge(model, 0.5f, 0f, 1f)
        assertTrue(model.spine.animRot.z < 0f)
        assertTrue(model.leftLeg.animRot.z > 0f)
    }

    @Test fun sprintFlagIsReportedOnlyWhileActuallySprinting() {
        val player = hero()
        val run = PlayerInput(forward = true, sprint = true)
        repeat(6) { player.update(0.05f, run, emptyList()) }
        assertTrue(player.sprintingNow)
        repeat(6) { player.update(0.05f, PlayerInput(), emptyList()) }
        assertFalse(player.sprintingNow)
        assertTrue(player.stamina < 100f)
    }

    @Test fun staleServerSnapshotsDoNotRestoreStaminaDuringContinuousSprint() {
        val player = hero()
        val stale = PlayerSnapshot(1, 0f, 0f, 0f, 0f, stamina = 100f)
        player.initializeLocal(stale)
        player.onGround = true
        repeat(20) {
            player.update(0.05f, PlayerInput(forward = true, sprint = true), emptyList())
            player.applyServerState(stale)
        }
        assertTrue(player.sprintingNow)
        assertTrue(player.stamina < 90f, "stamina=${player.stamina}")
        player.applyServerState(stale.copy(stamina = 50f))
        assertEquals(50f, player.stamina, 0.001f, "A lower authoritative value must still apply immediately")
    }
}
