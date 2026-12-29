package game.client

import game.shared.*
import java.io.File
import kotlin.math.*
import kotlin.test.Test
import kotlin.test.assertTrue

class CitySurveyTest {
    @Test fun bridgeApproachesAndStreetSamples() {
        val report=StringBuilder()
        for ((i,b) in CityTerrain.bridges.withIndex()) {
            val alongX=b.width>b.depth
            val half=(if (alongX) b.width else b.depth)/2f
            fun at(d: Float) = if (alongX) (b.x+d) to b.z else b.x to (b.z+d)
            val center=CityTerrain.walkingHeight(b.x,b.z)
            assertTrue(center>=CityTerrain.DECK_HEIGHT-.001f)
            val ends=listOf(-1f,1f).map { sign ->
                val (x,z)=at(sign*(half+3f))
                val h=CityTerrain.walkingHeight(x,z)
                assertTrue(h.isFinite())
                "bank=${CityTerrain.bankDistance(x,z)} height=$h"
            }
            report.appendLine("bridge $i center=$center ${ends.joinToString(" / ")}")
        }
        for ((i,route) in CityStreets.routes.withIndex()) {
            assertTrue(route.size>=2)
            assertTrue(route.zipWithNext().all { (a,b) -> hypot(a.x-b.x,a.z-b.z)>0f })
            report.appendLine("road $i length=${route.zipWithNext { a,b -> hypot(a.x-b.x,a.z-b.z) }.sum()}")
        }
        File("build/reports/city-bridge-survey.txt").apply { parentFile.mkdirs(); writeText(report.toString()) }
    }

    @Test fun survey() {
        val out = StringBuilder()
        fun probe(name: String, center: CityPoint, dx: Float, dz: Float) {
            val clear = CitySites.clearPoint(center)
            val key = CityKey.at(clear.x,clear.z)
            fun side(sign: Float): Float {
                var d=0f
                while(d < 20f && CityBuildings.canStand(clear.x+sign*dz*d,clear.z-sign*dx*d,.5f)) d+=.25f
                return (d-.25f).coerceAtLeast(0f)
            }
            var length=0f
            while(length<20f && CityRoutes.clearLine(clear,CityPoint(clear.x+dx*length,clear.z+dz*length))) length+=1f
            out.appendLine("$name center=${clear.x},${clear.z} chunk=${key.x},${key.z} lateral=${side(-1f)}+${side(1f)} forward=${length-1}")
            out.appendLine("camera x=${clear.x} z=${clear.z} y=${CityTerrain.height(clear.x,clear.z)+1.65f} direction=$dx,$dz")
        }
        probe("central",CityPoint(0f,0f),0f,-1f)
        probe("shop",CityPoint(CitySites.shop.worldX-8f,CitySites.shop.worldZ+8f),1f,0f)
        probe("lab",CityPoint(CitySites.lab.worldX,CitySites.lab.worldZ+14f),1f,0f)
        for ((i,r) in CityRoutes.civilians.withIndex()) out.appendLine("civilian $i distance=${r.distance} points=${r.points}")
        for ((i,r) in CityRoutes.guards.withIndex()) out.appendLine("guard $i distance=${r.distance} points=${r.points}")
        File("build/reports/city-survey.txt").apply { parentFile.mkdirs(); writeText(out.toString()) }
    }
}
