package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GameProtocolTest {
    @Test
    fun `sword animation snapshot preserves skill and swing for living and dead players`() {
        val alive = PlayerSnapshot(1, 0f, 0f, 0f, 0f, swordSkill = 100, swordSwing = 42, swordSwingAge = 0.125f)
        val dead = PlayerSnapshot(2, 0f, 0f, 0f, 0f, isDead = true, swordSkill = 75,
            swordSwing = 9, swordSwingAge = 0.2f, swordSwingStage = 3, swordSwingLinked = true,
            swordSwingLinking = true)
        val result = GameProtocol.parseSnapshot(GameProtocol.encodeSnapshot(WorldSnapshot(1, listOf(alive, dead))))
        assertEquals(alive, result.players[0])
        assertEquals(dead, result.players[1])
    }

    @Test
    fun `guard attack animation travels in entity snapshots`() {
        val guard = EntitySnapshot(2100, 1f, 0f, 2f, 0f, WorldRules.CITY_GUARD_TYPE,
            3, 3, windup = true, weapon = Weapon.SWORD, attackProgress = 0.5f)
        val parsed = GameProtocol.parseSnapshot(GameProtocol.encodeSnapshot(
            WorldSnapshot(1, listOf(PlayerSnapshot(1, 0f, 0f, 0f, 0f)), entities = listOf(guard))))
        assertEquals(guard, parsed.entities.single())
    }

    @Test
    fun `level travels in alive and dead player lines`() {
        val alive = PlayerSnapshot(1, 1f, 2f, 3f, 0.5f, hp = 80, maxHp = 120, gold = 15, xp = 125, level = 2)
        val dead = PlayerSnapshot(2, 1f, 2f, 3f, 0.5f, isDead = true, respawnTimer = 3.5f, level = 7, respawnCount = 2)
        val chest = ChestSnapshot(1001, 4f, 0f, -5f, isOpen = true)
        val body = GameProtocol.encodeSnapshot(WorldSnapshot(1, listOf(alive, dead), chests = listOf(chest)))

        val parsed = GameProtocol.parseSnapshot(body)

        assertTrue(body.startsWith("V ${GameProtocol.VERSION}\n"))
        assertEquals(listOf(alive, dead), parsed.players)
        assertEquals(listOf(chest), parsed.chests)
    }

    @Test
    fun `unversioned or foreign snapshots are rejected`() {
        assertFailsWith<IllegalArgumentException> {
            GameProtocol.parseSnapshot("1\n7 1 2 3 0.5 80 100 15 125 0")
        }
        assertFailsWith<IllegalArgumentException> {
            GameProtocol.parseSnapshot("V 99\n1\n1 0 0 0 0")
        }
        assertEquals(false, GameProtocol.protocolMatches(null))
        assertEquals(false, GameProtocol.protocolMatches("0"))
        assertEquals(true, GameProtocol.protocolMatches(GameProtocol.VERSION.toString()))
    }

    @Test
    fun `snapshot without level is read as level one`() {
        // Формат до появления уровня: живой игрок и мёртвый с таймером возрождения
        val parsed = GameProtocol.parseSnapshot("V ${GameProtocol.VERSION}\n1\n7 1 2 3 0.5 80 100 15 125 0\n8 1 2 3 0.5 0 100 0 0 1 4.25")

        assertEquals(listOf(1, 1), parsed.players.map { it.level })
        assertEquals(4.25f, parsed.players[1].respawnTimer, 1e-6f)
    }

    @Test
    fun `join is a bare command or names the returning player`() {
        assertEquals(ClientCommand.Join(), GameProtocol.parseRequest("JOIN"))
        assertEquals(ClientCommand.Join(7), GameProtocol.parseRequest("JOIN 7"))
        assertEquals(null, GameProtocol.parseRequest("JOIN x"))
        assertEquals(null, GameProtocol.parseRequest("JOIN 1 2"))

        assertEquals("JOIN", GameProtocol.joinRequest())
        assertEquals("JOIN 7", GameProtocol.joinRequest(7))
        assertEquals("JOIN", GameProtocol.joinRequest(0))
    }

    @Test
    fun `combat sends intentions and pose carries the respawn count`() {
        assertEquals(ClientCommand.Attack(7, 1000), GameProtocol.parseRequest(GameProtocol.attackRequest(7, 1000)))
        assertEquals(ClientCommand.Interact(7, 1001), GameProtocol.parseRequest(GameProtocol.interactRequest(7, 1001)))
        assertEquals(ClientCommand.Pose(7, 1f, 2f, 3f, 0f, 2),
            GameProtocol.parseRequest(GameProtocol.poseRequest(7, 1f, 2f, 3f, 0f, 2)))
        assertEquals(null, GameProtocol.parseRequest("ATTACK 7 x"))
        assertEquals(null, GameProtocol.parseRequest("INTERACT 7"))
        assertEquals(null, GameProtocol.parseRequest("STATE 7 90 15 125"))
    }

    @Test
    fun `shop and inventory travel in snapshot lines`() {
        val body = "V ${GameProtocol.VERSION}\n1\n" +
            "1 0 0 0 0 100 100 50 25 0 1\n" +
            "E 1000 5 0 5 0 creep 80 80 0\n" +
            "S 1 100 armor Броня\n" +
            "S 3 50 potion Зелье здоровья\n" +
            "I 7 3\n"

        val parsed = GameProtocol.parseSnapshot(body)

        assertEquals(
            listOf(
                ShopEntry(1, "armor", "Броня", 100),
                ShopEntry(3, "potion", "Зелье здоровья", 50),
            ),
            parsed.shop,
        )
        assertEquals(50, parsed.shop[0].sellPrice)
        assertEquals(listOf(InventoryEntry(7, 3)), parsed.inventory)
        assertEquals(50, parsed.players[0].gold)
    }

    @Test
    fun `register carries the password and login keeps it`() {
        assertEquals(
            ClientCommand.Register("hero", "secret", "Hero"),
            GameProtocol.parseRequest(GameProtocol.registerRequest("hero", "secret", "Hero")),
        )
        assertEquals(
            ClientCommand.Login("hero", "secret"),
            GameProtocol.parseRequest(GameProtocol.loginRequest("hero", "secret")),
        )
        assertEquals(null, GameProtocol.parseRequest("REGISTER hero Hero"))
        assertEquals(null, GameProtocol.parseRequest("LOGIN hero"))
    }

    @Test
    fun `trade commands parse player and item ids`() {
        assertEquals(ClientCommand.Buy(1, 3), GameProtocol.parseRequest("BUY 1 3"))
        assertEquals(ClientCommand.Buy(1, 3, "retrykey01"), GameProtocol.parseRequest("BUY 1 3 retrykey01"))
        assertEquals("BUY 1 3 retrykey01", GameProtocol.buyRequest(1, 3, "retrykey01"))
        assertEquals(null, GameProtocol.parseRequest("BUY 1 3 bad key"))
        assertEquals(null, GameProtocol.parseRequest("BUY 1 3 short"))
        assertEquals(ClientCommand.Use(1, 7), GameProtocol.parseRequest("USE 1 7"))
        assertEquals(ClientCommand.Sell(1, 7), GameProtocol.parseRequest("SELL 1 7"))
        assertEquals(ClientCommand.Drop(1, 7), GameProtocol.parseRequest("DROP 1 7"))

        assertEquals(null, GameProtocol.parseRequest("BUY 1"))
        assertEquals(null, GameProtocol.parseRequest("SELL 1 x"))
        assertEquals(null, GameProtocol.parseRequest("DROP 1 2 3"))
    }

    @Test
    fun `maneuver state travels in snapshots for alive and dead players`() {
        val alive = PlayerSnapshot(
            1, 0f, 0f, 0f, 0f, stamina = 43.5f, exhausted = true, dodgeSerial = 7,
            dodgeAge = 0.125f, dodgeDirX = -0.6f, dodgeDirZ = 0.8f,
        )
        val dead = PlayerSnapshot(2, 0f, 0f, 0f, 0f, isDead = true, stamina = 100f, dodgeSerial = 2)
        val parsed = GameProtocol.parseSnapshot(GameProtocol.encodeSnapshot(WorldSnapshot(1, listOf(alive, dead))))
        assertEquals(alive, parsed.players[0])
        assertEquals(dead, parsed.players[1])
        // Старый снимок без строки M читается как полный запас без манёвра.
        val legacy = GameProtocol.parseSnapshot(
            "V ${GameProtocol.VERSION}\n1\n1 0 0 0 0 100 100 0 0 0 1",
        ).players.single()
        assertEquals(StaminaRules.MAX, legacy.stamina)
        assertEquals(false, legacy.exhausted)
        assertEquals(0, legacy.dodgeSerial)
        assertEquals(-1f, legacy.dodgeAge)
    }

    @Test
    fun `dodge command carries respawn life and input axes`() {
        assertEquals(ClientCommand.Dodge(7, 2, -1, 1), GameProtocol.parseRequest(GameProtocol.dodgeRequest(7, 2, -1, 1)))
        assertEquals("DODGE 7 0 0 0", GameProtocol.dodgeRequest(7, 0))
        assertEquals(ClientCommand.Dodge(7, 0, 0, 0), GameProtocol.parseRequest("DODGE 7 0 0 0"))
        assertEquals(null, GameProtocol.parseRequest("DODGE 7 0 2 0"))
        assertEquals(null, GameProtocol.parseRequest("DODGE 7 -1 0 0"))
        assertEquals(null, GameProtocol.parseRequest("DODGE 7 0 0"))
        assertEquals(null, GameProtocol.parseRequest("DODGE 7 0 0 0 0"))
    }

    @Test
    fun `combat stance travels in snapshots and commands`() {
        val aggressive = PlayerSnapshot(1, 0f, 0f, 0f, 0f, stance = CombatStance.AGGRESSIVE)
        val defensive = PlayerSnapshot(2, 0f, 0f, 0f, 0f, isDead = true, stance = CombatStance.DEFENSIVE)
        val neutral = PlayerSnapshot(3, 0f, 0f, 0f, 0f)
        val parsed = GameProtocol.parseSnapshot(GameProtocol.encodeSnapshot(WorldSnapshot(1, listOf(aggressive, defensive, neutral))))
        assertEquals(listOf(CombatStance.AGGRESSIVE, CombatStance.DEFENSIVE, CombatStance.NEUTRAL), parsed.players.map { it.stance })
        // Снимок без строки G читается как нейтральная стойка.
        val legacy = GameProtocol.parseSnapshot("V ${GameProtocol.VERSION}\n1\n1 0 0 0 0").players.single()
        assertEquals(CombatStance.NEUTRAL, legacy.stance)

        assertEquals(
            ClientCommand.Stance(7, 2, CombatStance.DEFENSIVE),
            GameProtocol.parseRequest(GameProtocol.stanceRequest(7, 2, CombatStance.DEFENSIVE)),
        )
        assertEquals("STANCE 7 0 AGGRESSIVE", GameProtocol.stanceRequest(7, 0, CombatStance.AGGRESSIVE))
        assertEquals(null, GameProtocol.parseRequest("STANCE 7 0"))
        assertEquals(null, GameProtocol.parseRequest("STANCE 7 -1 AGGRESSIVE"))
        assertEquals(null, GameProtocol.parseRequest("STANCE 7 0 FENCING"))
        assertEquals(null, GameProtocol.parseRequest("STANCE 7 0 AGGRESSIVE extra"))
    }

    @Test
    fun `wound timers travel in snapshots`() {
        val wounded = PlayerSnapshot(
            1, 0f, 0f, 0f, 0f, legWound = 12.5f, armWound = 4f,
            legBleed = 9f, armBleed = 3f, legBleedRate = 0.6f, armBleedRate = 0.25f,
        )
        val healthy = PlayerSnapshot(2, 0f, 0f, 0f, 0f)
        val parsed = GameProtocol.parseSnapshot(
            GameProtocol.encodeSnapshot(WorldSnapshot(1, listOf(wounded, healthy))),
        )
        assertEquals(12.5f, parsed.players[0].legWound, 0.0001f)
        assertEquals(4f, parsed.players[0].armWound, 0.0001f)
        assertEquals(9f, parsed.players[0].legBleed, 0.0001f)
        assertEquals(3f, parsed.players[0].armBleed, 0.0001f)
        assertEquals(0.6f, parsed.players[0].legBleedRate, 0.0001f)
        assertEquals(0.25f, parsed.players[0].armBleedRate, 0.0001f)
        assertEquals(0f, parsed.players[1].legWound)
        assertEquals(0f, parsed.players[1].armWound)
        assertEquals(0f, parsed.players[1].legBleed)
        val legacy = GameProtocol.parseSnapshot("V ${GameProtocol.VERSION}\n1\n1 0 0 0 0").players.single()
        assertEquals(0f, legacy.legWound)
        assertEquals(0f, legacy.armWound)
        assertEquals(0f, legacy.legBleed)
    }

    @Test
    fun `a wounded sword miss travels as a combat event`() {
        val miss = CombatEvent(9, CombatKind.MISS, 0, 1.5f, 0.95f, -2f, 1.5f, 0.95f, -2f, 4L, 1000L)
        val parsed = GameProtocol.parseSnapshot(
            GameProtocol.encodeSnapshot(WorldSnapshot(1, listOf(PlayerSnapshot(1, 0f, 0f, 0f, 0f)), combat = listOf(miss))),
        )
        assertEquals(miss, parsed.combat.single())
    }

    @Test
    fun `pose sprint and block flags parse together and separately`() {
        fun parsed(blocking: Boolean, sprinting: Boolean) =
            GameProtocol.parseRequest(GameProtocol.poseRequest(7, 1f, 2f, 3f, 0.5f, 2, blocking, sprinting))
        assertEquals(ClientCommand.Pose(7, 1f, 2f, 3f, 0.5f, 2), parsed(false, false))
        assertEquals(ClientCommand.Pose(7, 1f, 2f, 3f, 0.5f, 2, blocking = true), parsed(true, false))
        assertEquals(ClientCommand.Pose(7, 1f, 2f, 3f, 0.5f, 2, sprinting = true), parsed(false, true))
        assertEquals(ClientCommand.Pose(7, 1f, 2f, 3f, 0.5f, 2, blocking = true, sprinting = true), parsed(true, true))
        assertEquals(
            ClientCommand.Pose(7, 1f, 2f, 3f, 0.5f, 0, sprinting = true),
            GameProtocol.parseRequest("POSE 7 1 2 3 0.5 0 SPRINT"),
        )
        assertEquals(
            ClientCommand.Pose(7, 1f, 2f, 3f, 0.5f, 0, blocking = true, sprinting = true),
            GameProtocol.parseRequest("POSE 7 1 2 3 0.5 0 BLOCK+SPRINT"),
        )
        assertEquals(null, GameProtocol.parseRequest("POSE 7 1 2 3 0.5 0 UNKNOWN"))
        assertEquals(null, GameProtocol.parseRequest("POSE 7 1 2 3 0.5 0 BLOCK+BLOCK"))
    }

    @Test
    fun `weapon durability travels in snapshots and repair commands`() {
        val hero = PlayerSnapshot(
            1, 0f, 0f, 0f, 0f, swordDurability = 63, pistolDurability = 0,
        )
        val sword = InventoryEntry(7, 2, durability = 42)
        val parsed = GameProtocol.parseSnapshot(GameProtocol.encodeSnapshot(
            WorldSnapshot(1, listOf(hero), inventory = listOf(sword)),
        ))
        assertEquals(63, parsed.players.single().swordDurability)
        assertEquals(0, parsed.players.single().pistolDurability)
        assertEquals(listOf(sword), parsed.inventory)

        // Старый снимок без прочности читается как целое оружие.
        val legacy = GameProtocol.parseSnapshot(
            "V ${GameProtocol.VERSION}\n1\n1 0 0 0 0\nI 7 2\nW 1 SWORD 1 0.0000",
        )
        assertEquals(listOf(InventoryEntry(7, 2, Durability.MAX)), legacy.inventory)
        assertEquals(Durability.MAX, legacy.players.single().swordDurability)
        assertEquals(Durability.MAX, legacy.players.single().pistolDurability)

        assertEquals(ClientCommand.Repair(7, invId = 5), GameProtocol.parseRequest("REPAIR 7 5"))
        assertEquals(ClientCommand.Repair(7, weapon = Weapon.SWORD),
            GameProtocol.parseRequest(GameProtocol.repairGearRequest(7, Weapon.SWORD)))
        assertEquals(ClientCommand.Repair(7, weapon = Weapon.PISTOL),
            GameProtocol.parseRequest(GameProtocol.repairGearRequest(7, Weapon.PISTOL)))
        assertEquals("REPAIR 7 5", GameProtocol.repairRequest(7, 5))
        assertEquals(null, GameProtocol.parseRequest("REPAIR 7 0"))
        assertEquals(null, GameProtocol.parseRequest("REPAIR 7 HOLSTERED"))
        assertEquals(null, GameProtocol.parseRequest("REPAIR 7"))
    }

    @Test
    fun `pose carries crouch together with the other flags`() {
        fun parsed(crouching: Boolean) =
            GameProtocol.parseRequest(GameProtocol.poseRequest(7, 1f, 2f, 3f, 0.5f, 2, crouching = crouching))
        assertEquals(ClientCommand.Pose(7, 1f, 2f, 3f, 0.5f, 2), parsed(false))
        assertEquals(
            ClientCommand.Pose(7, 1f, 2f, 3f, 0.5f, 2, crouching = true),
            parsed(true),
        )
        assertEquals(
            ClientCommand.Pose(7, 1f, 2f, 3f, 0.5f, 0, blocking = true, sprinting = true, crouching = true),
            GameProtocol.parseRequest("POSE 7 1 2 3 0.5 0 BLOCK+SPRINT+CROUCH"),
        )
        assertEquals(
            ClientCommand.Pose(7, 1f, 2f, 3f, 0.5f, 0, crouching = true),
            GameProtocol.parseRequest("POSE 7 1 2 3 0.5 0 CROUCH"),
        )
        assertEquals(null, GameProtocol.parseRequest("POSE 7 1 2 3 0.5 0 CROUCH+CROUCH"))
        assertEquals(null, GameProtocol.parseRequest("POSE 7 1 2 3 0.5 0 BLOCK+CROUCHING"))
    }

    @Test
    fun `crouch travels in snapshot as a separate player line`() {
        val crouching = PlayerSnapshot(7, 1f, 2f, 3f, 0.5f, crouching = true)
        val standing = PlayerSnapshot(8, 1f, 2f, 3f, 0.5f)
        val body = GameProtocol.encodeSnapshot(WorldSnapshot(7, listOf(crouching, standing)))
        assertTrue(body.lines().contains("K 7 1"))
        assertTrue(body.lines().contains("K 8 0"))
        val parsed = GameProtocol.parseSnapshot(body)
        assertTrue(parsed.players.single { it.id == 7L }.crouching)
        assertFalse(parsed.players.single { it.id == 8L }.crouching)
        // Снимок без строки K читается как обычный стоящий герой.
        val legacy = GameProtocol.parseSnapshot("V ${GameProtocol.VERSION}\n1\n1 0 0 0 0").players.single()
        assertFalse(legacy.crouching)
    }
}
