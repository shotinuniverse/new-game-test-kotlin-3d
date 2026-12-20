package game.server

import game.server.entities.Player
import game.server.repositories.PlayerRepository
import game.shared.Attribute
import game.shared.CharacterProgress
import game.shared.Skill
import game.shared.SkillBook
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.annotation.Transactional

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties = ["spring.datasource.url=jdbc:h2:mem:character_progress_jpa;MODE=MySQL;DB_CLOSE_DELAY=-1"],
)
@Transactional
class CharacterProgressPersistenceTest {
    @Autowired private lateinit var players: PlayerRepository
    @Autowired private lateinit var entityManager: EntityManager

    @Test
    fun `migrated server database stores attributes skill practice and book use`() {
        val player = players.save(Player(username = "progress-test", passwordHash = "test", displayName = "Test"))
        val trained = CharacterProgress.decode(player.characterProgress)
            .raise(Attribute.STRENGTH, 1, 2)!!
            .practice(Skill.ONE_HANDED, CharacterProgress.COMBAT_XP)
            .read(SkillBook.LOCKS)!!
        players.saveAndFlush(player.copy(characterProgress = trained.encode(includeRighteousness = true)))
        entityManager.clear()

        val restored = CharacterProgress.decode(players.findById(player.id).orElseThrow().characterProgress)
        assertEquals(trained, restored)
        assertEquals(null, restored.read(SkillBook.LOCKS))
    }
}
