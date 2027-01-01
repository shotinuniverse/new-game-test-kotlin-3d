package game.client

import game.shared.GameApi
import game.shared.SiteProfile
import java.net.URI
import java.io.File
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.cos
import game.shared.CityDecor
import game.shared.CityTerrain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable

/** Real HTTP sessions using the same link as the game. Requires an isolated city server. */
@EnabledIfEnvironmentVariable(named="CITY_ACCEPTANCE_URL", matches="http://127\\.0\\.0\\.1:[0-9]+/game")
class CityNetworkAcceptanceTest {
    @Test fun separateAndReturn() {
        val endpoint=URI.create(System.getenv("CITY_ACCEPTANCE_URL"))
        val tokens=GameApi(endpoint.resolve("/")).use { api -> listOf(api.guest().token,api.guest().token) }
        ServerLink(endpoint,tokens[0]).use { first ->
            ServerLink(endpoint,tokens[1]).use { second ->
                val a=first.join()
                val b=second.join()
                assertEquals(SiteProfile.CITY,a.siteProfile)
                assertEquals(SiteProfile.CITY,b.siteProfile)
                assertTrue(a.selfId!=b.selfId)
                fun own(frame: game.shared.WorldSnapshot) = frame.players.first { it.id==frame.selfId }
                val start=own(b)
                var peak=0f
                var shared=0
                val direction=(0 until 16).map { i ->
                    val angle=i*Math.PI/8
                    val dx=cos(angle).toFloat()
                    val dz=sin(angle).toFloat()
                    val clear=(1..60).takeWhile { CityDecor.canStand(start.x+dx*it*.2f,start.z+dz*it*.2f) }.size
                    Triple(dx,dz,clear)
                }.maxBy { it.third }
                assertTrue(direction.third>=30,"No clear test route from spawn")
                val trail=mutableListOf(start.x to start.z)
                repeat(40) { step ->
                    Thread.sleep(125)
                    val x=start.x+direction.first*(step+1)*.2f
                    val z=start.z+direction.second*(step+1)*.2f
                    val moved=second.reportPose(x,CityTerrain.walkingHeight(x,z),z,start.yaw)
                    val observer=first.move(0,0,0)
                    val p=own(moved)
                    trail.add(p.x to p.z)
                    peak=maxOf(peak,hypot(p.x-start.x,p.z-start.z))
                    shared=maxOf(shared,observer.entities.map { it.id }.toSet()
                        .intersect(moved.entities.map { it.id }.toSet()).size)
                    assertEquals(a.selfId,observer.selfId)
                    assertEquals(b.selfId,moved.selfId)
                }
                val returning=trail.asReversed().drop(1)
                for ((x,z) in returning) {
                    Thread.sleep(125)
                    second.reportPose(x,CityTerrain.walkingHeight(x,z),z,start.yaw)
                    first.move(0,0,0)
                }
                val end=own(second.snapshot)
                assertTrue(peak>4f,"Second client did not separate")
                assertTrue(hypot(end.x-start.x,end.z-start.z)<1.5f,"Second client did not return")
                assertTrue(shared>0,"No shared entities in snapshots")
                File("build/reports/city-acceptance").apply { mkdirs() }
                    .resolve("network-links.txt").writeText("HTTP ServerLink: 40 outward steps, ${returning.size} return steps; peak separation from start=$peak m; shared entities=$shared; return verified.\n")
            }
        }
    }
}
