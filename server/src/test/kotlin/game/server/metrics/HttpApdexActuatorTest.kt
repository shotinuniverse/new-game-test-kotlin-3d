package game.server.metrics

import game.shared.GameApi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability
import org.springframework.boot.test.web.client.TestRestTemplate
import org.springframework.http.HttpStatus

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "spring.datasource.url=jdbc:h2:mem:apdex_actuator;MODE=MySQL;DB_CLOSE_DELAY=-1",
    ],
)
@AutoConfigureObservability
class HttpApdexActuatorTest {
    @Autowired private lateinit var rest: TestRestTemplate

    @Test
    fun `actuator prometheus exposes apdex metric for an http endpoint`() {
        rest.getForEntity(GameApi.MANIFEST, String::class.java)
        val metrics = rest.getForEntity("/actuator/prometheus", String::class.java)
        assertEquals(HttpStatus.OK, metrics.statusCode)
        val body = metrics.body.orEmpty()
        assertTrue(body.contains("game_http_apdex"))
        assertTrue(body.contains("uri=\"${GameApi.MANIFEST}\""))
    }
}
