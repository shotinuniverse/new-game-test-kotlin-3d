package game.client

import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

internal enum class SoundChannel(val title: String) {
    MASTER("Общий звук"), WEATHER("Погода"), AMBIENCE("Окружение")
}

internal class AudioSettings(private val path: Path = Path.of(System.getProperty("user.home"),".game-client","audio.properties")) {
    private val values = SoundChannel.entries.associateWith { 1f }.toMutableMap()
    init {
        runCatching {
            val data = Properties()
            Files.newInputStream(path).use { data.load(it) }
            for (channel in SoundChannel.entries)
                data.getProperty(channel.name)?.toFloatOrNull()?.takeIf { it.isFinite() }?.let { values[channel] = it.coerceIn(0f,1f) }
        }
    }
    @Synchronized fun value(channel: SoundChannel) = values.getValue(channel)
    @Synchronized fun gain(channel: SoundChannel) = values.getValue(SoundChannel.MASTER) *
        if (channel == SoundChannel.MASTER) 1f else values.getValue(channel)
    @Synchronized fun set(channel: SoundChannel, gain: Float) {
        require(gain.isFinite())
        val next = values.toMutableMap().apply { put(channel,gain.coerceIn(0f,1f)) }
        val data = Properties()
        next.forEach { (key,value) -> data.setProperty(key.name,value.toString()) }
        Files.createDirectories(path.parent)
        val temp = path.resolveSibling(path.fileName.toString()+".tmp")
        Files.newOutputStream(temp).use { data.store(it,null) }
        Files.move(temp,path,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        values.putAll(next)
    }

    companion object {
        val current by lazy { AudioSettings() }
        fun channel(name: String) = when (name) {
            "rain.wav","wind.wav","strong wind.wav" -> SoundChannel.WEATHER
            "rustling of leaves.wav","twilight.wav","a sound near the lake.wav" -> SoundChannel.AMBIENCE
            else -> SoundChannel.MASTER
        }
    }
}

internal class InjuryVoiceCounter(private val next: () -> Int = { kotlin.random.Random.nextInt(3,7) }) {
    private var remaining = next()
    fun hit(): Boolean {
        remaining--
        if (remaining > 0) return false
        remaining = next()
        return true
    }
}
