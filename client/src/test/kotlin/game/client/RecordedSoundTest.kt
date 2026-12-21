package game.client

import javax.sound.sampled.AudioFormat
import kotlin.test.*

class RecordedSoundTest {
    @Test fun windLoopJoinsAdjacentFramesAtTheSeam() {
        for (name in listOf("wind.wav", "strong wind.wav")) {
            val (format, source) = GameAudio.decode(name)
            val loop = crossfadeWindLoop(format, source)
            assertTrue(loop.size < source.size)
            assertEquals(0, loop.size % format.frameSize)
            assertContentEquals(source.copyOfRange(loop.size, loop.size + format.frameSize),
                loop.copyOfRange(0, format.frameSize), name)
            assertContentEquals(source.copyOfRange(loop.size - format.frameSize, loop.size),
                loop.copyOfRange(loop.size - format.frameSize, loop.size), name)
        }
    }

    @Test fun allSuppliedRecordingsArePackagedAndDecodeToPlayablePcm() {
        val files = listOf("damage_person.wav","drawing a sword from its sheath.wav",
            "jump_in_grass.wav","rain.wav","run_on_concrete.wav","run_on_grass.wav",
            "rustling of leaves.wav","sheathing the sword.wav","shortness.wav",
            "step_on_concrete.wav","step_on_grass.wav","strong wind.wav",
            "swing_sword.wav","twilight.wav","wind.wav")
        for (name in files) {
            val (format,bytes) = GameAudio.decode(name)
            assertEquals(AudioFormat.Encoding.PCM_SIGNED,format.encoding,name)
            assertEquals(16,format.sampleSizeInBits,name)
            assertTrue(bytes.isNotEmpty(),name)
            assertEquals(0,bytes.size%format.frameSize,name)
        }
    }
}
