package game.client

import game.shared.SkyCycle
import game.shared.Terrain
import game.shared.WeatherKind
import game.shared.WeatherState
import game.shared.WorldTime
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DynamicShadowsTest {
    private val clear = WeatherState(WeatherKind.CLEAR, 0f, 0f, 1f, 1f)
    private val overcast = WeatherState(WeatherKind.OVERCAST, 1f, 0f, 0.58f, 0f)
    private val noon = SkyCycle.state(WorldTime.DAY_MILLIS / 2)
    private val dusk = SkyCycle.state(WorldTime.DAY_MILLIS * 17 / 24)
    private val midnight = SkyCycle.state(0)

    @Test fun sunShadowsAreLongestNearSunsetAndAbsentAtNight() {
        val x = 2.3f; val z = -1.7f
        val g = Terrain.walkingHeight(x, z)
        val noonTip = DynamicShadows.projectSun(x, g + 2f, z, g, noon)
        val duskTip = DynamicShadows.projectSun(x, g + 2f, z, g, dusk)
        val noonLen = hypot(noonTip[0] - x, noonTip[2] - z)
        val duskLen = hypot(duskTip[0] - x, duskTip[2] - z)
        assertTrue(noonLen < 3f, "noon shadow should be short, was $noonLen")
        assertTrue(duskLen > noonLen + 1f, "low sun should cast a much longer shadow ($duskLen vs $noonLen)")
        // At 17:00 the sun is in the west (-X), so the shadow falls to the east (+X).
        assertTrue(duskTip[0] > x)
        assertEquals(0f, DynamicShadows.sunStrength(midnight, clear))
        assertTrue(DynamicShadows.sunStrength(noon, clear) > 0.9f)
        assertEquals(0f, DynamicShadows.sunStrength(noon, overcast), "overcast hides the sun disc and its shadows")
    }

    @Test fun lanternsCastCharacterShadowsOnlyAfterDark() {
        assertEquals(1f, DynamicShadows.lampStrength(midnight), 0.01f)
        assertEquals(0f, DynamicShadows.lampStrength(noon), 0.01f)
        val lx = 5f; val lz = 13f
        val ground = Terrain.walkingHeight(lx, lz)
        val ly = ground + 2.75f
        val tip = DynamicShadows.projectLamp(lx, ly, lz, lx - 0.8f, ground + 1.7f, lz + 0.3f, ground)
        assertNotNull(tip)
        assertTrue(hypot(tip[0] - lx, tip[2] - lz) > hypot(0.8f, 0.3f), "shadow must fall away from the lamp")
        assertNull(DynamicShadows.projectLamp(lx, ly, lz, lx, ly + 0.5f, lz, ground), "taller than the lamp cannot cast")
    }
}
