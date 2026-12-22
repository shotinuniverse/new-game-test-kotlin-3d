package game.client

import javax.sound.sampled.AudioFormat
import kotlin.test.*

class RecordedSoundTest {
    @Test fun loopRecordingsJoinAdjacentFramesAtTheSeam() {
        for (name in listOf("wind.wav", "strong wind.wav", "swim.wav", "a sound near the lake.wav")) {
            val (format, source) = GameAudio.decode(name)
            val loop = crossfadeLoop(format, source)
            assertTrue(loop.size < source.size)
            assertEquals(0, loop.size % format.frameSize)
            assertContentEquals(source.copyOfRange(loop.size, loop.size + format.frameSize),
                loop.copyOfRange(0, format.frameSize), name)
            assertContentEquals(source.copyOfRange(loop.size - format.frameSize, loop.size),
                loop.copyOfRange(loop.size - format.frameSize, loop.size), name)
        }
    }

    @Test fun allSuppliedRecordingsArePackagedAndDecodeToPlayablePcm() {
        val files = listOf("a sound near the lake.wav","damage_person.wav",
            "drawing a sword from its sheath.wav","flip_page.wav","flip_page_var2.wav",
            "hitting with a sword.wav","jump_in_grass.wav","jump_in_water.wav","levelup.wav",
            "open_skill.wav","parrying a blow.wav","rain.wav","reload_pistol.wav",
            "run_on_concrete.wav","run_on_grass.wav","rustling of leaves.wav",
            "sheathing the sword.wav","shortness.wav","step_on_concrete.wav","step_on_grass.wav",
            "strong wind.wav","swim.wav","swing_sword.wav","sword_block.wav",
            "twilight.wav","wind.wav")
        for (name in files) {
            val (format,bytes) = GameAudio.decode(name)
            assertEquals(AudioFormat.Encoding.PCM_SIGNED,format.encoding,name)
            assertEquals(16,format.sampleSizeInBits,name)
            assertTrue(bytes.isNotEmpty(),name)
            assertEquals(0,bytes.size%format.frameSize,name)
        }
    }

    @Test fun quietLakeAmbienceCanBeLiftedWithoutClipping() {
        val (format, source) = GameAudio.decode("a sound near the lake.wav")
        val amplified = amplifyPcm16(format, source, 12f)
        assertEquals(source.size, amplified.size)
        var sourcePeak = 0
        var amplifiedPeak = 0
        for (i in source.indices step 2) {
            val before = ((source[i].toInt() and 255) or (source[i + 1].toInt() shl 8)).toShort().toInt()
            val after = ((amplified[i].toInt() and 255) or (amplified[i + 1].toInt() shl 8)).toShort().toInt()
            sourcePeak = maxOf(sourcePeak, kotlin.math.abs(before))
            amplifiedPeak = maxOf(amplifiedPeak, kotlin.math.abs(after))
        }
        assertTrue(sourcePeak > 0)
        assertTrue(amplifiedPeak in (sourcePeak * 11)..Short.MAX_VALUE)
    }
}
