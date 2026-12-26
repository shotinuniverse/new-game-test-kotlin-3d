package game.server.metrics

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.servlet.HandlerMapping

/**
 * Считает APDEX HTTP-эндпоинтов по времени обработки запроса.
 *
 * Метрики отдаются в Prometheus через Actuator:
 * - `game_http_apdex{method,uri}` — gauge APDEX за скользящее окно;
 * - `game_http_requests_total{method,uri,outcome}` — счётчик исходов
 *   `satisfied`, `tolerating`, `frustrated`.
 */
@Component
class HttpApdexMetrics(
    private val registry: MeterRegistry,
    @Value("\${game.metrics.apdex.threshold:100ms}") threshold: Duration,
    @Value("\${game.metrics.apdex.window:1m}") window: Duration,
) : OncePerRequestFilter() {
    private val thresholdNanos = threshold.toNanos().coerceAtLeast(1L)
    private val bucketCount = WINDOW_BUCKETS
    private val bucketNanos = (window.toNanos() / bucketCount).coerceAtLeast(1L)
    private val states = ConcurrentHashMap<EndpointKey, ApdexWindow>()

    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        val path = request.requestURI
        return path.startsWith("/actuator") || path.startsWith("/h2-console")
    }

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val startedAt = System.nanoTime()
        try {
            filterChain.doFilter(request, response)
        } finally {
            val elapsed = (System.nanoTime() - startedAt).coerceAtLeast(0L)
            val pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE) as? String
            recordRequest(request.method, pattern ?: UNKNOWN_URI, elapsed)
        }
    }

    /** Записывает один запрос; вынесено отдельно, чтобы проверять классификацию без реальной задержки. */
    fun recordRequest(method: String, uri: String, elapsedNanos: Long) {
        val key = EndpointKey(method, uri)
        val state = states.computeIfAbsent(key) {
            ApdexWindow(bucketCount).also { window ->
                Gauge.builder("game.http.apdex", window) { it.apdex(bucketNanos) }
                    .tags("method", method, "uri", uri)
                    .description("HTTP APDEX over the configured sliding window")
                    .register(registry)
            }
        }
        val outcome = when {
            elapsedNanos <= thresholdNanos -> "satisfied"
            elapsedNanos <= thresholdNanos * 4 -> "tolerating"
            else -> "frustrated"
        }
        state.record(outcome, bucketNanos)
        registry.counter("game.http.requests", "method", method, "uri", uri, "outcome", outcome).increment()
    }

    private data class EndpointKey(val method: String, val uri: String)

    private class ApdexWindow(private val bucketCount: Int) {
        private val bucketIndex = LongArray(bucketCount) { Long.MIN_VALUE }
        private val satisfied = LongArray(bucketCount)
        private val tolerating = LongArray(bucketCount)
        private val frustrated = LongArray(bucketCount)

        @Synchronized
        fun record(outcome: String, bucketNanos: Long) {
            val bucket = Math.floorDiv(System.nanoTime(), bucketNanos)
            val index = Math.floorMod(bucket, bucketCount.toLong()).toInt()
            if (bucketIndex[index] != bucket) {
                bucketIndex[index] = bucket
                satisfied[index] = 0
                tolerating[index] = 0
                frustrated[index] = 0
            }
            when (outcome) {
                "satisfied" -> satisfied[index]++
                "tolerating" -> tolerating[index]++
                else -> frustrated[index]++
            }
        }

        @Synchronized
        fun apdex(bucketNanos: Long): Double {
            val currentBucket = Math.floorDiv(System.nanoTime(), bucketNanos)
            val oldestBucket = currentBucket - bucketCount + 1
            var totalSatisfied = 0L
            var totalTolerating = 0L
            var total = 0L
            for (index in 0 until bucketCount) {
                if (bucketIndex[index] < oldestBucket) continue
                totalSatisfied += satisfied[index]
                totalTolerating += tolerating[index]
                total += satisfied[index] + tolerating[index] + frustrated[index]
            }
            return if (total == 0L) Double.NaN else (totalSatisfied + totalTolerating * 0.5) / total
        }
    }

    private companion object {
        const val WINDOW_BUCKETS = 6
        const val UNKNOWN_URI = "UNKNOWN"
    }
}
