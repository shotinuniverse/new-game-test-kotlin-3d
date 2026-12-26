package game.client

internal enum class RenderQuality(val label: String, val grass: Float, val trees: Float, val fxaa: Boolean) {
    LOW("Низкое",10f,15f,false),
    BALANCED("Среднее",18f,25f,true),
    HIGH("Высокое",24f,36f,true);

    companion object {
        var current = entries.firstOrNull { it.name.equals(System.getProperty("game.quality"),true) } ?: HIGH
        fun cycle() { current=entries[(current.ordinal+1)%entries.size] }
    }
}
