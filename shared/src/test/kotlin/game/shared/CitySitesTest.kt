package game.shared

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CitySitesTest {
    @Test fun cityIsDefaultAndLegacyRemainsSelectable() {
        assertTrue(SiteProfile.resolve(null) == SiteProfile.CITY)
        assertTrue(SiteProfile.resolve("city") == SiteProfile.CITY)
        assertTrue(SiteProfile.resolve("LEGACY") == SiteProfile.LEGACY)
        kotlin.test.assertFailsWith<IllegalStateException> { SiteProfile.resolve("unknown") }
    }

    @Test fun transformsPreserveStationCoordinates() {
        for (station in Laboratory.Station.entries) {
            val world = CitySites.lab.world(station.x,station.z)
            val local = CitySites.lab.local(world.x,world.z)
            assertTrue(abs(local.x-station.x) < .001f && abs(local.z-station.z) < .001f)
            assertTrue(CitySites.nearStation(station,world.x,CitySites.lab.baseY,world.z))
            assertFalse(CitySites.nearStation(station,world.x+30f,CitySites.lab.baseY,world.z))
        }
    }

    @Test fun merchantAndWallsMoveTogether() {
        val merchant = CitySites.merchantPosition()
        assertTrue(CitySites.nearMerchant(merchant.x,merchant.z))
        assertFalse(CitySites.nearMerchant(merchant.x+30f,merchant.z))
        val wall = CitySites.lab.world(9f,48f)
        assertTrue(CityBuildings.blocked(wall.x,wall.z))
        val door = CitySites.lab.world(9f,40f)
        assertFalse(CitySites.lab.blocked(door.x,door.z,.3f))
    }
}
