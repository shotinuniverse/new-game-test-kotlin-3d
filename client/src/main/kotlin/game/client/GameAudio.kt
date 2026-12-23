package game.client

import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicReference
import javax.sound.sampled.*
import java.io.BufferedInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Overlap the end with the beginning so each side of the seam follows the source waveform. */
internal fun crossfadeLoop(format: AudioFormat, pcm: ByteArray): ByteArray {
    val frames = pcm.size / format.frameSize
    val overlap = minOf((format.sampleRate * 1.5f).roundToInt(), frames / 3)
    if (overlap < 2) return pcm

    val loop = pcm.copyOf((frames - overlap) * format.frameSize)
    val output = ByteBuffer.wrap(loop).order(ByteOrder.LITTLE_ENDIAN)
    val source = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
    source.position(loop.size)
    for (frame in 0 until overlap) {
        val phase = (PI / 2) * frame / (overlap - 1)
        val tailGain = cos(phase)
        val headGain = sin(phase)
        repeat(format.channels) {
            val head = output.getShort(output.position())
            val mixed = (source.getShort() * tailGain + head * headGain).roundToInt()
            output.putShort(mixed.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
        }
    }
    return loop
}

/** Some ambience recordings arrive very quiet; lift them before handing them to the mixer. */
internal fun amplifyPcm16(format: AudioFormat, pcm: ByteArray, factor: Float): ByteArray {
    if (factor == 1f) return pcm
    val bytes = pcm.copyOf()
    val samples = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    while (samples.remaining() >= 2) {
        val value = (samples.getShort().toInt() * factor).roundToInt()
            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        samples.putShort(samples.position() - 2, value.toShort())
    }
    return bytes
}

/** Audio work is confined to one daemon thread. World updates only replace the desired mix. */
internal object GameAudio {
    data class Mix(val active: Boolean = false, val walking: String? = null,
        val quiet: Boolean = false, val exhausted: Boolean = false,
        val night: Float = 0f, val leaves: Float = 0f, val npcSteps: Map<Int,Float> = emptyMap(),
        val swimming: Boolean = false, val lake: Float = 0f, val rain: Float = 0f, val wind: Float = 0f)
    private val mix = AtomicReference(Mix())
    private val shots = ArrayBlockingQueue<Pair<String,Float>>(24)
    private val loops = mutableMapOf<String,Clip>()
    private val failed = mutableSetOf<String>()
    private val ones = mutableListOf<Clip>()
    private val pool = mutableMapOf<String,Clip>()
    private val injury = InjuryVoiceCounter()
    private var pageTurns = 0
    private val loopedRecordings = setOf(
        "wind.wav", "strong wind.wav", "rain.wav", "swim.wav", "a sound near the lake.wav",
    )
    private val recordingBoosts = mapOf("a sound near the lake.wav" to 12f)
    private val synthesizedFormat = AudioFormat(22050f, 16, 1, true, false)
    fun damage(volume: Float) { if (injury.hit()) play("damage_person.wav",volume) }
    private val worker = Executors.newSingleThreadScheduledExecutor { job ->
        Thread(job,"recorded-game-audio").apply { isDaemon = true }
    }
    init {
        worker.execute { open("swing_sword.wav")?.let { pool["swing_sword.wav"] = it } }
        worker.scheduleWithFixedDelay({ runCatching { update() } },0,20,TimeUnit.MILLISECONDS)
    }

    fun setMix(value: Mix) { mix.set(value) }
    fun play(name: String, volume: Float = 0.65f) { shots.offer(name to volume) }
    fun pageTurn() {
        val variant = if (pageTurns++ % 2 == 0) "flip_page.wav" else "flip_page_var2.wav"
        play(variant, 0.65f)
    }
    fun weaponChange(from: game.shared.Weapon,to: game.shared.Weapon) {
        if (from == to) return
        if (from == game.shared.Weapon.SWORD) play("sheathing the sword.wav")
        if (to == game.shared.Weapon.SWORD) play("drawing a sword from its sheath.wav")
    }

    fun decode(name: String): Pair<AudioFormat,ByteArray> {
        val resource = checkNotNull(javaClass.getResourceAsStream("/sound/$name")) { "Missing sound $name" }
        BufferedInputStream(resource).use { source ->
            AudioSystem.getAudioInputStream(source).use { input ->
                val original = input.format
                val pcm = AudioFormat(AudioFormat.Encoding.PCM_SIGNED,original.sampleRate,16,
                    original.channels,original.channels*2,original.sampleRate,false)
                AudioSystem.getAudioInputStream(pcm,input).use { converted ->
                    return pcm to converted.readBytes()
                }
            }
        }
    }

    private fun open(name: String): Clip? {
        if (name in failed) return null
        return runCatching {
            val generated = SynthSfx.generators[name]?.invoke()
            val format: AudioFormat
            val decoded: ByteArray
            if (generated != null) {
                format = synthesizedFormat
                decoded = generated
            } else {
                val (fileFormat, fileBytes) = decode(name)
                format = fileFormat
                decoded = fileBytes
            }
            val recording = amplifyPcm16(format, decoded, recordingBoosts[name] ?: 1f)
            val bytes = if (name in loopedRecordings) crossfadeLoop(format, recording) else recording
            val clip = AudioSystem.getClip()
            try { clip.open(format,bytes,0,bytes.size); clip }
            catch (error: Exception) { clip.close(); throw error }
        }.getOrElse { failed += name; null }
    }
    private fun volume(clip: Clip, value: Float) {
        if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
            val control = clip.getControl(FloatControl.Type.MASTER_GAIN) as FloatControl
            control.value = (20*kotlin.math.log10(value.coerceAtLeast(0.0001f))).coerceIn(control.minimum,control.maximum)
        }
    }
    private fun update() {
        if (AudioSettings.current.value(SoundChannel.MASTER) == 0f)
            pool.values.forEach { it.stop() }
        val state = mix.get()
        val desired = if (!state.active) emptyMap() else buildMap {
            put("wind.wav",0.10f + 0.18f*state.wind)
            if (state.wind > 0.05f) put("strong wind.wav", 0.50f*state.wind)
            if (state.rain > 0.02f) put("rain.wav", 0.52f*state.rain)
            if (state.leaves > 0f) put("rustling of leaves.wav",0.12f*state.leaves)
            if (state.night > 0f) put("twilight.wav",0.20f*state.night)
            if (state.exhausted) put("shortness.wav",0.75f)
            if (state.swimming) put("swim.wav",0.5f)
            if (state.lake > 0f) put("a sound near the lake.wav",0.35f*state.lake)
            state.walking?.let {
                val base = if (state.quiet) 0.25f else 0.7f
                put(it,base * if (it == "step_on_concrete.wav") 1.5f else 1f)
            }
            state.npcSteps.forEach { (id,gain) -> put("npc-step-$id",gain*1.5f) }
        }
        for ((name,clip) in loops) if (name !in desired && clip.isRunning) clip.stop()
        for ((name,gain) in desired) {
            val npc = name.startsWith("npc-step-")
            val clip = loops[name] ?: open(if (npc) "step_on_concrete.wav" else name)?.also { loops[name] = it } ?: continue
            val effective = gain*AudioSettings.current.gain(if (npc) SoundChannel.AMBIENCE else AudioSettings.channel(name))
            if (effective <= 0f) { clip.stop(); continue }
            volume(clip,effective)
            if (!clip.isRunning) {
                clip.framePosition = 0
                clip.loop(Clip.LOOP_CONTINUOUSLY)
            }
        }
        while (true) {
            val (name,gain) = shots.poll() ?: break
            if (!state.active) continue
            val clip = pool[name] ?: open(name)?.also { pool[name] = it } ?: continue
            val effective = gain*AudioSettings.current.gain(AudioSettings.channel(name))
            if (effective <= 0f) continue
            clip.stop()
            clip.framePosition = 0
            volume(clip,effective)
            clip.start()
        }
    }
    fun stop() {
        mix.set(Mix())
        shots.clear()
    }
}
