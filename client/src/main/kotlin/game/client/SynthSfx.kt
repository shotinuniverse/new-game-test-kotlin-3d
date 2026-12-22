package game.client

import game.shared.Attribute
import game.shared.Skill
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.pow

/**
 * Temporary synthesized cues for events that do not have a recording yet.
 * The names double as keys in [GameAudio]'s clip pool, so the mixer applies
 * the same channel gains and menu/overlay gating as it does to recorded sounds.
 */
internal object SynthSfx {
    const val SAMPLE_RATE = 22050
    const val POTION = "synth:potion"
    const val QUEST_ACCEPTED = "synth:quest-accepted"
    const val QUEST_COMPLETED = "synth:quest-completed"

    fun attributeSound(attribute: Attribute) = "synth:attribute-${attribute.ordinal}"
    fun skillSound(skill: Skill) = "synth:skill-${skill.ordinal}"

    /** Every generated cue is deterministic; tests compare the clips for distinctness. */
    val generators: Map<String, () -> ByteArray> = buildMap {
        put(POTION, ::potion)
        put(QUEST_ACCEPTED, ::questAccepted)
        put(QUEST_COMPLETED, ::questCompleted)
        for (attribute in Attribute.entries) {
            put(attributeSound(attribute)) { attributeRaised(attribute) }
        }
        for (skill in Skill.entries) {
            put(skillSound(skill)) { skillThreshold(skill) }
        }
    }

    /** Two soft gulps and a slurp; deliberately unlike the old pure-tone heal beep. */
    fun potion(): ByteArray {
        val random = Random(814L)
        var lowNoise = 0.0
        return render(0.58) { time ->
            var bubbles = 0.0
            for ((index, start) in doubleArrayOf(0.0, 0.16, 0.32).withIndex()) {
                val age = time - start
                if (age in 0.0..0.21) {
                    val envelope = min(1.0, age / 0.008) * exp(-age * 22.0)
                    val pitch = 145.0 + 42.0 * index
                    bubbles += sin(2.0 * PI * (pitch * age + 180.0 * age * age)) * envelope * 0.42
                }
            }
            val noise = random.nextDouble() * 2.0 - 1.0
            lowNoise += (noise - lowNoise) * 0.09
            val envelope = min(1.0, time / 0.025) * min(1.0, (0.56 - time) / 0.12).coerceAtLeast(0.0)
            val liquid = lowNoise * 0.48 * envelope * sin(PI * time / 0.58)
            (bubbles + liquid) * 0.9
        }
    }

    fun questAccepted(): ByteArray =
        chime(intArrayOf(74, 81), noteSeconds = 0.16, amplitude = 0.46, tail = 0.34, brightness = 1.15, seed = 7001)

    fun questCompleted(): ByteArray =
        chime(intArrayOf(74, 78, 81, 86), noteSeconds = 0.125, amplitude = 0.50, tail = 0.52,
            brightness = 1.35, seed = 7002)

    /** Each attribute owns a different base note and interval figure. */
    fun attributeRaised(attribute: Attribute): ByteArray {
        val figures = arrayOf(
            intArrayOf(0, 7),
            intArrayOf(0, 4, 7),
            intArrayOf(0, 5, 12),
            intArrayOf(0, 6, 13),
            intArrayOf(0, 7, 12),
            intArrayOf(0, 4, 9),
        )
        val figure = figures[attribute.ordinal % figures.size]
        val base = 60 + attribute.ordinal * 2
        return chime(IntArray(figure.size) { base + figure[it] }, noteSeconds = 0.105,
            amplitude = 0.48, tail = 0.30, brightness = 0.9 + attribute.ordinal * 0.10,
            seed = 3100L + attribute.ordinal)
    }

    /** One distinct short flourish for every skill threshold. */
    fun skillThreshold(skill: Skill): ByteArray {
        val figure = if (skill.ordinal % 2 == 0) intArrayOf(0, 7, 12) else intArrayOf(0, 4, 9, 12)
        val base = 55 + skill.ordinal
        return chime(IntArray(figure.size) { base + figure[it] }, noteSeconds = 0.075,
            amplitude = 0.42, tail = 0.24, brightness = 0.85 + (skill.ordinal % 5) * 0.12,
            seed = 5000L + skill.ordinal)
    }

    private fun midiFrequency(midi: Int): Double = 440.0 * 2.0.pow((midi - 69) / 12.0)

    private fun chime(
        notes: IntArray, noteSeconds: Double, amplitude: Double, tail: Double,
        brightness: Double, seed: Long,
    ): ByteArray {
        val total = notes.size * noteSeconds + tail
        val detune = ((seed % 7L) - 3L) * 0.0012
        return render(total) { time ->
            var value = 0.0
            for (index in notes.indices) {
                val age = time - index * noteSeconds
                if (age < 0.0) continue
                val release = noteSeconds + tail
                if (age > release) continue
                val frequency = midiFrequency(notes[index]) * (1.0 + detune)
                val last = index == notes.lastIndex
                val decay = if (last) 7.5 else 18.0
                val envelope = min(1.0, age / 0.006) * exp(-age * decay) *
                    min(1.0, (release - age) / 0.035).coerceAtLeast(0.0)
                value += envelope * (
                    sin(2.0 * PI * frequency * age) +
                        0.30 * brightness * sin(2.0 * PI * frequency * 2.004 * age) * exp(-age * 22.0) +
                        0.10 * brightness * sin(2.0 * PI * frequency * 3.01 * age) * exp(-age * 38.0)
                    )
            }
            value * amplitude
        }
    }

    private fun render(seconds: Double, sample: (Double) -> Double): ByteArray {
        val frames = (seconds * SAMPLE_RATE).roundToInt()
        val bytes = ByteArray(frames * 2)
        for (frame in 0 until frames) {
            val value = (sample(frame.toDouble() / SAMPLE_RATE).coerceIn(-1.0, 1.0) * Short.MAX_VALUE)
                .roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            bytes[frame * 2] = value.toByte()
            bytes[frame * 2 + 1] = (value shr 8).toByte()
        }
        return bytes
    }
}
