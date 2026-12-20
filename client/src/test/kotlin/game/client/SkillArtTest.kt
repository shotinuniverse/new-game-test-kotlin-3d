package game.client

import game.shared.Skill
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SkillArtTest {
    @Test
    fun `all skills have distinct valid regions and approved revisions are used`() {
        val regions = Skill.entries.map(SkillArt::region)
        assertEquals(Skill.entries.size, regions.distinct().size)
        regions.forEach { region ->
            assertTrue(region.u0 >= 0f && region.v0 >= 0f && region.u1 <= 1f && region.v1 <= 1f)
            assertTrue(region.u0 < region.u1 && region.v0 < region.v1)
        }
        for (skill in listOf(Skill.ONE_HANDED, Skill.TWO_HANDED, Skill.HARDINESS, Skill.ELOQUENCE, Skill.ALCHEMICAL_PROTECTION)) {
            assertEquals("skills-revised-atlas", SkillArt.region(skill).key)
        }
    }
}
