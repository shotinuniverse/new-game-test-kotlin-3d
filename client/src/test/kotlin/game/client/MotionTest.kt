package game.client

import org.joml.Vector3f
import kotlin.math.*
import kotlin.test.*

class MotionTest {
    @Test fun guardSnapshotsSmoothMovementAndKeepFeetOnTerrain() {
        val residents = Residents()
        fun guard(x: Float) = game.shared.EntitySnapshot(2100, x,
            game.shared.Terrain.walkingHeight(x, -10f), -10f, 0f,
            game.shared.WorldRules.CITY_GUARD_TYPE, 0, 3)
        residents.applyGuards(listOf(guard(20f)), 1000.0)
        residents.update(1000.0)
        val npc = residents.people[6]
        residents.applyGuards(listOf(guard(21f)), 1000.05)
        residents.update(1000.05)
        assertTrue(npc.walking)
        assertTrue(npc.pos.x > 20f && npc.pos.x < 21f)
        assertEquals(game.shared.Terrain.walkingHeight(npc.pos.x, npc.pos.z), npc.pos.y, 0.0001f)
        residents.applyGuards(listOf(guard(21f)), 1000.10)
        residents.update(1000.10)
        assertTrue(npc.walking)
        residents.update(1000.25)
        assertFalse(npc.walking)
    }

    @Test fun snapshotsSmoothMovementAndSnapOnRespawn() {
        val player = Player()
        val first = game.shared.PlayerSnapshot(1,0f,0f,0f,6.2f)
        player.adopt(first)
        player.adopt(first.copy(x = 2f, yaw = 0.1f))
        assertEquals(0f,player.position.x)
        player.updateAnimations(0.05f)
        assertTrue(player.position.x in 0.5f..1.9f)
        assertTrue(player.yaw > 6.2f)
        player.updateAnimations(0.2f)
        assertEquals(2f,player.position.x,0.03f)
        player.adopt(first.copy(x = -4f, respawnCount = 1))
        assertEquals(-4f,player.position.x)
    }

    @Test fun guardFollowsFacingAndLeavesRearExposed() {
        assertEquals(7,game.shared.WorldRules.blockedDamage(10,0f,0f,-1f))
        assertEquals(0,game.shared.WorldRules.blockedDamage(10,0f,0f,1f))
        assertEquals(0,game.shared.WorldRules.blockedDamage(10,0f,1f,0f))
        assertEquals(7,game.shared.WorldRules.blockedDamage(10,PI.toFloat()/2,1f,0f))
    }

    @Test fun cameraStaysBehindThroughFullTurn() {
        val hero = Player()
        val camera = FollowCamera()
        val target = Vector3f(0f,1.2f,0f)
        repeat(32) {
            camera.rotate(hero, (PI/8/0.003).toFloat(), if (it < 16) 100f else -100f, 1f)
            val offset = camera.eye(target, hero.yaw).sub(target)
            assertTrue(offset.dot(sin(hero.yaw),0f,-cos(hero.yaw)) < 0f)
            assertEquals(0f,offset.dot(cos(hero.yaw),0f,sin(hero.yaw)),0.001f)
            assertTrue(offset.y > -target.y)
        }
        camera.zoom(100f)
        assertTrue(camera.eye(target,hero.yaw).distance(target) <= 1.651f)
    }

    @Test fun crouchKeepsSolesFlatAndRunAlternatesKnees() {
        val model = SkeletalModel()
        SkeletalAnimator.animate(model,SkeletalAnimator.State.CROUCH,0f,1f)
        assertTrue(model.root.animPos.y < -0.1f)
        assertEquals(0f,model.leftLeg.animRot.x + model.leftKnee.animRot.x + model.leftFoot.animRot.x,0.001f)
        SkeletalAnimator.animate(model,SkeletalAnimator.State.SPRINT,0f,0f)
        assertTrue(model.rightKnee.animRot.x > model.leftKnee.animRot.x)
        SkeletalAnimator.animate(model,SkeletalAnimator.State.SPRINT,PI.toFloat(),0f)
        assertTrue(model.leftKnee.animRot.x > model.rightKnee.animRot.x)
        SkeletalAnimator.animate(model,SkeletalAnimator.State.JUMP,0f,0f)
        assertTrue(model.leftKnee.animRot.x > 1f)
    }

    @Test fun pauseAndMenuButtonsFollowScaledLayout() {
        var action = ""
        val menu = OverlayMenu(false,{action="resume"},{},{action="menu"},{action="exit"},GraphicsOptions(),{},{})
        menu.click(960f,640f,115f,400f)
        assertEquals("menu",action)
        menu.escape()
        assertEquals("resume",action)
    }
}
