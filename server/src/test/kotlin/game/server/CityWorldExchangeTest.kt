package game.server

import game.shared.CitySites
import game.shared.CityTerrain
import game.shared.GameItems
import game.shared.Laboratory
import game.shared.SiteProfile
import game.shared.CityRoutes
import game.shared.CityPoint
import game.shared.WorldRules
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CityWorldExchangeTest : GameExchangeFixture() {
    private fun cityWorld(): GameWorld {
        val previous = System.getProperty("game.world")
        return try {
            System.setProperty("game.world","city")
            GameWorld(playerRepo(),movementLogRepo(),itemRepo(),inventoryRepo(),purchaseRepo(),objects)
                .also { it.setClockForTest(clock::get) }
        } finally {
            if (previous == null) System.clearProperty("game.world") else System.setProperty("game.world",previous)
        }
    }

    @Test fun `city respawn returns to the market and preserves legacy coordinates`() {
        val account = createAccount(hp = 0)
        val city = cityWorld()
        val joined = city.join(account.id,account.sessionToken) as GameWorld.JoinResult.Ok
        assertTrue(joined.snapshot.players.single().isDead)
        clock.addAndGet(11_000_000_000L)
        city.updateWorld()
        val revived = city.refresh(account.id)!!.players.single()
        assertFalse(revived.isDead)
        assertTrue(CitySites.nearMerchant(revived.x,revived.z))
        city.leave(account.id)
        city.flushPersistence()
        assertEquals(account.x,dbPlayers.getValue(account.id).x)
        assertNotNull(dbPlayers.getValue(account.id).cityX)
    }

    @Test fun `city guards warn nearby players and snapshots respect interest distance`() {
        val first = createAccount()
        val second = createAccount()
        val point = CityRoutes.guards.first().sample(System.currentTimeMillis()/1000.0).first
        val clear = CitySites.clearPoint(CityPoint(point.x+1f,point.z))
        dbPlayers[first.id] = first.copy(cityX = clear.x,cityY = CityTerrain.walkingHeight(clear.x,clear.z),
            cityZ = clear.z,cityYaw = 0f)
        dbPlayers[second.id] = second.copy(cityX = 2500f,cityY = CityTerrain.walkingHeight(2500f,2500f),
            cityZ = 2500f,cityYaw = 0f)
        val city = cityWorld()
        city.join(first.id,first.sessionToken) as GameWorld.JoinResult.Ok
        city.join(second.id,second.sessionToken) as GameWorld.JoinResult.Ok
        city.updateWorld()
        val near = city.refresh(first.id)!!
        val far = city.refresh(second.id)!!
        val guard = near.entities.first { it.id == 2300L && it.type == WorldRules.CITY_GUARD_TYPE }
        assertTrue(guard.hp >= 1)
        assertTrue(far.entities.none { it.id == guard.id })
        city.leave(first.id); city.leave(second.id); city.flushPersistence()
    }

    @Test fun `city trade laboratory and positions survive restart without changing legacy position`() {
        val account = createAccount(gold = 100)
        val city = cityWorld()
        val joined = city.join(account.id,account.sessionToken) as GameWorld.JoinResult.Ok
        assertEquals(SiteProfile.CITY,joined.snapshot.siteProfile)
        val id = account.id
        assertTrue(city.interact(id,GameItems.MERCHANT_ID) is GameWorld.Outcome.Ok)
        val bought = city.buy(id,6) as GameWorld.Outcome.Ok
        val item = bought.snapshot.inventory.single()
        assertTrue(city.sell(id,item.invId) is GameWorld.Outcome.Ok)
        city.leave(id)
        city.flushPersistence()
        val saved = dbPlayers.getValue(id)
        assertEquals(account.x,saved.x)
        assertNotNull(saved.cityX)

        fun place(x: Float, z: Float) {
            val row = dbPlayers.getValue(id)
            dbPlayers[id] = row.copy(cityX = x,cityY = CityTerrain.walkingHeight(x,z),cityZ = z,cityYaw = 0f)
        }
        fun station(s: Laboratory.Station) {
            val p = CitySites.clearPoint(CitySites.lab.world(s.x,s.z))
            place(p.x,p.z)
        }
        val keeper = Laboratory.Station.KEEPER
        station(keeper)
        val restarted = cityWorld()
        restarted.join(id,account.sessionToken) as GameWorld.JoinResult.Ok
        assertTrue(restarted.interact(id,keeper.id) is GameWorld.Outcome.Ok)
        assertTrue(restarted.interact(id,Laboratory.Station.RETORT.id) is GameWorld.Outcome.Refused)
        restarted.leave(id)
        restarted.flushPersistence()
        assertEquals(Laboratory.BRIEFED,dbPlayers.getValue(id).laboratory)

        val guardian = CitySites.guardian()
        val beside = CitySites.clearPoint(game.shared.CityPoint(guardian.x+1f,guardian.z))
        place(beside.x,beside.z)
        val fight = cityWorld()
        fight.join(id,account.sessionToken) as GameWorld.JoinResult.Ok
        repeat(30) {
            if (fight.refresh(id)!!.entities.first { it.id == Laboratory.GUARDIAN }.isDead) return@repeat
            fight.attack(id,Laboratory.GUARDIAN)
            clock.addAndGet(1_300_000_000L)
        }
        assertTrue(fight.refresh(id)!!.entities.first { it.id == Laboratory.GUARDIAN }.isDead)
        fight.leave(id)
        fight.flushPersistence()
        station(Laboratory.Station.SAMPLE)
        val finish = cityWorld()
        finish.join(id,account.sessionToken) as GameWorld.JoinResult.Ok
        val sample = finish.interact(id,Laboratory.Station.SAMPLE.id) as GameWorld.Outcome.Ok
        assertEquals(Laboratory.SAMPLED,sample.snapshot.players.single { it.id == id }.laboratory)
        finish.leave(id)
        finish.flushPersistence()
        station(Laboratory.Station.RETORT)
        val last = cityWorld()
        last.join(id,account.sessionToken) as GameWorld.JoinResult.Ok
        val result = last.interact(id,Laboratory.Station.RETORT.id) as GameWorld.Outcome.Ok
        assertEquals(Laboratory.CONNECTED,result.snapshot.players.single { it.id == id }.laboratory)
        last.leave(id)
        last.flushPersistence()
        val legacy = world.join(id,account.sessionToken) as GameWorld.JoinResult.Ok
        assertEquals(account.x,legacy.snapshot.players.single { it.id == id }.x)
        assertEquals(Laboratory.CONNECTED,legacy.snapshot.players.single { it.id == id }.laboratory)
    }
}
