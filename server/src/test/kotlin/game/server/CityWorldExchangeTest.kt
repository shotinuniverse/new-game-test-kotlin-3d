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
    @Test fun `two observers separate and return while city guard responds`() {
        val first = createAccount()
        val second = createAccount()
        val city = cityWorld()
        city.setClockForTest(clock::get, 0L)
        val guardRoute = CityRoutes.guards.first()
        val start = guardRoute.sample(0.0).first
        for (id in listOf(first.id, second.id)) {
            val row = dbPlayers.getValue(id)
            dbPlayers[id] = row.copy(cityX=start.x, cityY=CityTerrain.walkingHeight(start.x,start.z),
                cityZ=start.z, cityYaw=0f)
            city.join(id, if (id == first.id) first.sessionToken else second.sessionToken) as GameWorld.JoinResult.Ok
        }
        try {
            val guardId = 2300L
            val a = city.refresh(first.id)!!.entities.first { it.id == guardId }
            val b = city.refresh(second.id)!!.entities.first { it.id == guardId }
            assertEquals(a.x,b.x); assertEquals(a.z,b.z)
            assertTrue(city.equip(first.id,game.shared.Weapon.SWORD) is GameWorld.Outcome.Ok)
            val trail = mutableListOf<Triple<Float,Float,Float>>()
            trail.add(Triple(start.x,CityTerrain.walkingHeight(start.x,start.z),start.z))
            repeat(60) {
                clock.addAndGet(100_000_000L)
                val prev = trail.last()
                val nx = prev.first + 0.2f
                val nz = prev.third
                val frame = city.setPose(second.id,nx,CityTerrain.walkingHeight(nx,nz),nz,0f,0)!!
                val player = frame.players.first { it.id == second.id }
                trail.add(Triple(player.x,player.y,player.z))
                city.updateWorld()
            }
            assertTrue(kotlin.math.hypot(trail.last().first-start.x,trail.last().third-start.z)>4f,
                "Second observer must actually travel")
            repeat(40) {
                clock.addAndGet(100_000_000L)
                city.updateWorld()
            }
            // The warning counter is server-only and is deliberately absent from snapshots.
            val stateField = GameWorld::class.java.getDeclaredField("state").apply { isAccessible = true }
            val state = stateField.get(city) as game.server.world.WorldState
            assertTrue(state.watch.first { it.id == guardId }.warnings >= 3,
                "Guard must raise the warning level")
            val observed = city.refresh(first.id)!!.entities.first { it.id == guardId }
            val patrol = guardRoute.sample(10.0).first
            assertTrue(kotlin.math.hypot(observed.x-patrol.x,observed.z-patrol.z)>0.1f,
                "Guard must deviate from the scheduled patrol in response")
            assertTrue(city.equip(first.id,game.shared.Weapon.HOLSTERED) is GameWorld.Outcome.Ok)
            for (point in trail.asReversed().drop(1)) {
                clock.addAndGet(100_000_000L)
                city.setPose(second.id,point.first,point.second,point.third,0f,0)
                city.updateWorld()
            }
            val returned = city.refresh(second.id)!!
            val player = returned.players.first { it.id == second.id }
            assertTrue(kotlin.math.hypot(player.x-start.x,player.z-start.z)<0.5f)
            val shared = returned.entities.first { it.id == guardId }
            val other = city.refresh(first.id)!!.entities.first { it.id == guardId }
            assertEquals(other.x,shared.x); assertEquals(other.z,shared.z)
        } finally {
            city.leave(first.id); city.leave(second.id); city.flushPersistence()
        }
    }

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

    @Test fun `two city observers share traffic and recover interest after leaving`() {
        val first=createAccount()
        val second=createAccount()
        val cart=game.shared.CityCarriages.Traffic().snapshots().first()
        val p=CitySites.clearPoint(CityPoint(cart.x,cart.z))
        fun locate(id: Long,x: Float,z: Float) {
            val row=dbPlayers.getValue(id)
            dbPlayers[id]=row.copy(cityX=x,cityY=CityTerrain.walkingHeight(x,z),cityZ=z,cityYaw=0f)
        }
        locate(first.id,p.x,p.z)
        locate(second.id,p.x,p.z)
        val city=cityWorld()
        city.join(first.id,first.sessionToken) as GameWorld.JoinResult.Ok
        city.join(second.id,second.sessionToken) as GameWorld.JoinResult.Ok
        try {
            val report=java.io.File("build/reports/city-acceptance").apply { mkdirs() }
            java.io.File(report,"server-ticks.csv").bufferedWriter().use { log ->
                log.write("tick,update_ms,first_bytes,second_bytes,first_entities,second_entities\n")
                repeat(100) { tick ->
                    clock.addAndGet(100_000_000L)
                    val start=System.nanoTime()
                    city.updateWorld()
                    val ms=(System.nanoTime()-start)/1e6
                    val a=city.refresh(first.id)!!
                    val b=city.refresh(second.id)!!
                    assertEquals(a.entities.first { it.id==cart.id },b.entities.first { it.id==cart.id })
                    val common=a.entities.filter { it.type==WorldRules.CITY_GUARD_TYPE }.map { it.id }.toSet()
                        .intersect(b.entities.map { it.id }.toSet())
                    for (id in common) {
                        val ga=a.entities.first { it.id==id }; val gb=b.entities.first { it.id==id }
                        assertEquals(ga.x,gb.x); assertEquals(ga.z,gb.z)
                    }
                    log.write(listOf(tick,ms,game.shared.GameProtocol.encodeSnapshot(a).toByteArray().size,
                        game.shared.GameProtocol.encodeSnapshot(b).toByteArray().size,a.entities.size,b.entities.size)
                        .joinToString(",")+"\n")
                }
            }
            city.leave(second.id); city.flushPersistence()
            locate(second.id,2500f,2500f)
            city.join(second.id,second.sessionToken) as GameWorld.JoinResult.Ok
            city.updateWorld()
            assertTrue(city.refresh(second.id)!!.entities.none { it.id==cart.id })
            assertTrue(city.refresh(first.id)!!.entities.any { it.id==cart.id })
            city.leave(second.id); city.flushPersistence()
            locate(second.id,p.x,p.z)
            val returned=city.join(second.id,second.sessionToken) as GameWorld.JoinResult.Ok
            assertTrue(returned.snapshot.entities.any { it.id==cart.id })
        } finally {
            city.leave(first.id); city.leave(second.id); city.flushPersistence()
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
        val account = createAccount(gold = 1000)
        val city = cityWorld()
        val joined = city.join(account.id,account.sessionToken) as GameWorld.JoinResult.Ok
        assertEquals(SiteProfile.CITY,joined.snapshot.siteProfile)
        val id = account.id
        assertTrue(city.interact(id,GameItems.MERCHANT_ID) is GameWorld.Outcome.Ok)
        val bought = city.buy(id,6) as GameWorld.Outcome.Ok
        val item = bought.snapshot.inventory.single()
        assertTrue(city.sell(id,item.invId) is GameWorld.Outcome.Ok)
        assertTrue(city.buy(id,10) is GameWorld.Outcome.Ok)
        city.leave(id)
        city.flushPersistence()
        val questItem = dbInventory.values.single { it.playerId==id && it.itemId==10L }
        val saved = dbPlayers.getValue(id)
        assertEquals(account.x,saved.x)
        assertNotNull(saved.cityX)

        fun place(x: Float, z: Float, yaw: Float = 0f) {
            val row = dbPlayers.getValue(id)
            dbPlayers[id] = row.copy(cityX = x,cityY = CityTerrain.walkingHeight(x,z),cityZ = z,cityYaw = yaw)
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
        place(beside.x,beside.z,kotlin.math.atan2(guardian.x-beside.x,guardian.z-beside.z))
        val fight = cityWorld()
        fight.join(id,account.sessionToken) as GameWorld.JoinResult.Ok
        assertTrue(fight.equipItem(id,questItem.id) is GameWorld.Outcome.Ok)
        clock.addAndGet(2_000_000_000L)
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
