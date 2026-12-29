package game.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ForcedDayTest {
    @Test fun daylightAndCityScheduleStayInDaytime() {
        if (!WorldTime.FORCE_DAY) return
        for (hour in 0..23) {
            val time=WorldTime.DAY_MILLIS*hour/24
            val sky=SkyCycle.state(WorldTime.displayMillis(time))
            assertEquals(12f,sky.hour)
            assertTrue(sky.sunUp)
            assertEquals(1f,sky.daylight)
        }
        val people=CityPopulation.people
        for (minute in 0 until 1440 step 60) {
            val outside=people.count { !CityPopulation.goal(it,minute*1000L).indoors }
            assertTrue(outside>people.size/2,"Only $outside outside at $minute")
        }
    }
}
