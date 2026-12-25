package game.server.metrics

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import java.time.Duration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.web.servlet.HandlerMapping

class HttpApdexMetricsTest {
    @Test
    fun `exposes apdex gauge and outcome counters in prometheus`() {
        val registry = SimpleMeterRegistry()
        val metrics = HttpApdexMetrics(registry, Duration.ofMillis(100), Duration.ofMinutes(1))

        metrics.recordRequest("GET", "/game", 50_000_000)
        metrics.recordRequest("GET", "/game", 200_000_000)
        metrics.recordRequest("GET", "/game", 500_000_000)

        val gauge = registry.find("game.http.apdex").tag("method", "GET").tag("uri", "/game").gauge()!!
        assertEquals(0.5, gauge.value(), 1e-9)
        assertEquals(
            1.0,
            registry.find("game.http.requests")
                .tags("method", "GET", "uri", "/game", "outcome", "satisfied").counter()!!.count(),
            1e-9,
        )
        assertEquals(
            1.0,
            registry.find("game.http.requests")
                .tags("method", "GET", "uri", "/game", "outcome", "tolerating").counter()!!.count(),
            1e-9,
        )
        assertEquals(
            1.0,
            registry.find("game.http.requests")
                .tags("method", "GET", "uri", "/game", "outcome", "frustrated").counter()!!.count(),
            1e-9,
        )
        val names = registry.meters.map { it.id.name }.toSet()
        assertTrue("game.http.apdex" in names)
        assertTrue("game.http.requests" in names)
    }

    @Test
    fun `filter uses matched route pattern and skips actuator requests`() {
        val registry = SimpleMeterRegistry()
        val metrics = HttpApdexMetrics(registry, Duration.ofSeconds(10), Duration.ofMinutes(1))
        val request = MockHttpServletRequest("POST", "/game")
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/game")

        metrics.doFilter(request, MockHttpServletResponse(), MockFilterChain())

        val gauge = registry.find("game.http.apdex").tag("method", "POST").tag("uri", "/game").gauge()!!
        assertEquals(1.0, gauge.value(), 1e-9)

        val actuator = MockHttpServletRequest("GET", "/actuator/prometheus")
        metrics.doFilter(actuator, MockHttpServletResponse(), MockFilterChain())
        assertNull(registry.find("game.http.apdex").tag("method", "GET").tag("uri", "/actuator/prometheus").gauge())
    }
}
