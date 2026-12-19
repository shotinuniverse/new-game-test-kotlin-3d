package game.client

class GraphicsOptions {
    data class Resolution(val width: Int, val height: Int) {
        override fun toString() = "${width}x$height"
    }

    var fullscreen = true
    var resolution: Resolution? = null
    var sensitivity = 1f
        private set

    fun nextSensitivity() {
        sensitivity = when (sensitivity) {
            0.5f -> 0.75f
            0.75f -> 1f
            1f -> 1.25f
            1.25f -> 1.5f
            1.5f -> 2f
            else -> 0.5f
        }
    }

    fun nextResolution(available: List<Resolution>) {
        if (available.isEmpty()) return
        val index = available.indexOf(resolution)
        resolution = available.getOrNull(index + 1)
    }
}
