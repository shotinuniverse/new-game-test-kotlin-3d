package game.server

import game.server.entities.Player
import game.shared.GameProtocol
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class GameSessionExchangeTest : GameExchangeFixture() {
    @Test
    fun `commands without the matching protocol version are rejected`() {
        mvc.perform(post("/game").contentType(MediaType.TEXT_PLAIN).content("JOIN"))
            .andExpect(status().isUpgradeRequired)
        mvc.perform(
            post("/game").contentType(MediaType.TEXT_PLAIN).content("JOIN")
                .header(GameProtocol.VERSION_HEADER, "0"),
        ).andExpect(status().isUpgradeRequired)
        mvc.perform(get(GameProtocol.PROTOCOL_PATH))
            .andExpect(status().isOk)
            .andExpect { result ->
                assertEquals(GameProtocol.protocolBody(), result.response.contentAsString)
                assertEquals(GameProtocol.VERSION.toString(), result.response.getHeader(GameProtocol.VERSION_HEADER))
            }
    }

    @Test
    fun `malformed V11 commands return 400`() {
        for (body in listOf("{broken", "REGISTER\nusername=hero\npassword", "POSE 1 NaN 0 0 0", "A".repeat(4097))) {
            mvc.perform(gamePost(body)).andExpect(status().isBadRequest)
        }
        mvc.perform(gamePost("JOIN").header(GameProtocol.COMBAT_ACK_HEADER, "-1"))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `commands without a session are rejected`() {
        val me = snapshot(exchange("JOIN")).selfId
        // Свой id без подписи ничего не даёт: так было до сессий, когда хватало одного числа
        mvc.perform(gamePost(GameProtocol.moveRequest(me, 1, 0, 0)))
            .andExpect(status().isUnauthorized)
        mvc.perform(gamePost(GameProtocol.leaveRequest(me)))
            .andExpect(status().isUnauthorized)
        // Разобранная команда отклоняется и без сессии
        mvc.perform(gamePost("HELLO"))
            .andExpect(status().isBadRequest)
        refuse("MOVE 1 2 0 0")
        refuse("STATE 1 90 500 999")
        refuse("ATTACK 1 invalid")
    }

    @Test
    fun `a command in another player's name is rejected`() {
        val me = snapshot(exchange("JOIN")).selfId
        val stranger = snapshot(exchange("JOIN")).selfId

        val response = mvc.perform(
            gamePost(GameProtocol.poseRequest(me, 1f, 0f, 0f, 0f))
                .header(GameProtocol.SESSION_HEADER, tokens.getValue(stranger)),
        ).andExpect(status().isUnauthorized).andReturn().response
        // Свой секрет в ответе не приходит: узнать его через чужой id нельзя
        assertEquals(null, response.getHeader(GameProtocol.SESSION_HEADER))
        // Позиция игрока не изменилась
        assertEquals(0f, exchange(GameProtocol.snapshotRequest(me)).self().x)
    }

    @Test
    fun `leave removes the player from later snapshots`() {
        val joined = snapshot(exchange("JOIN")).selfId
        val body = exchange(GameProtocol.leaveRequest(joined))
        assertEquals("OK", body)
        refuse(GameProtocol.moveRequest(joined, 0, 0, 0))
        val other = snapshot(exchange("JOIN"))
        assertTrue(other.players.none { it.id == joined })
    }

    @Test
    fun `join with an unknown session is rejected instead of opening a new guest`() {
        // Отозванный или устаревший секрет не должен молча превращаться в нового игрока
        val response = mvc.perform(
            gamePost(GameProtocol.joinRequest())
                .header(GameProtocol.SESSION_HEADER, "no-such-session"),
        ).andExpect(status().isUnauthorized).andReturn().response
        assertEquals(null, response.getHeader(GameProtocol.SESSION_HEADER))
    }

    @Test
    fun `already connected player cannot join again`() {
        val me = snapshot(exchange("JOIN")).selfId
        approach(me, 5f, 0f, 2f)
        mvc.perform(
            gamePost(GameProtocol.joinRequest())
                .header(GameProtocol.SESSION_HEADER, tokens.getValue(me)),
        ).andExpect(status().isConflict)
        assertEquals(5f, exchange(GameProtocol.snapshotRequest(me)).self().x)

        clock.addAndGet(30_000_000_000L)
        assertEquals(5f, joinAs(me).self().x)
    }

    @Test
    fun `a client that lost the server re-joins by id with its session`() {
        val me = snapshot(exchange("JOIN")).selfId
        approach(me, 2f, 0f, 3f)
        // Игрок долго молчал: сервер снял его из мира, прогресс остался в базе
        clock.addAndGet(31_000_000_000L)

        // Секрет сессии и id возвращают того же игрока с тем же прогрессом
        val rejoined = mvc.perform(
            gamePost(GameProtocol.joinRequest(me))
                .header(GameProtocol.SESSION_HEADER, tokens.getValue(me)),
        ).andExpect(status().isOk).andReturn().response
        assertEquals(me, snapshot(rejoined.contentAsString).selfId)

        // Чужой секрет под тем же id не подходит, а несуществующего игрока сервер не знает
        mvc.perform(
            gamePost(GameProtocol.joinRequest(me))
                .header(GameProtocol.SESSION_HEADER, "someone-elses-secret"),
        ).andExpect(status().isUnauthorized)
        mvc.perform(
            gamePost(GameProtocol.joinRequest(999L))
                .header(GameProtocol.SESSION_HEADER, tokens.getValue(me)),
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `login command checks the password and a saved id needs that session`() {
        val registered = exchange(GameProtocol.registerRequest("hero", "secret", "Hero"))
        assertTrue(registered.startsWith("REGISTERED "))
        val id = registered.substringAfter(' ').trim().toLong()
        perform(GameProtocol.loginRequest("hero", "nope")).andExpect(status().isUnauthorized)
        assertEquals("LOGGED $id", exchange(GameProtocol.loginRequest("hero", "secret")))

        // Секрет из ответа на вход открывает сохранённого игрока, команда без него — нет
        val joined = exchange(GameProtocol.joinRequest(id)).self()
        assertEquals(id, joined.id)
        mvc.perform(
            gamePost(GameProtocol.moveRequest(id, 1, 0, 0)),
        ).andExpect(status().isUnauthorized)

        // Отозванный секрет больше не открывает игрока
        val secret = tokens.getValue(id)
        dbPlayers[id] = dbPlayers.getValue(id).copy(sessionToken = "replaced-secret")
        mvc.perform(
            gamePost(GameProtocol.joinRequest(id))
                .header(GameProtocol.SESSION_HEADER, secret),
        ).andExpect(status().isUnauthorized)
    }

    @Test
    fun `the same password cannot be read back from the stored account`() {
        exchange(GameProtocol.registerRequest("dave", "secret", "Dave"))
        val stored = dbPlayers.values.single { it.username == "dave" }
        assertTrue(stored.passwordHash != "hashed_secret" && !stored.passwordHash.contains("secret"))
    }
}
