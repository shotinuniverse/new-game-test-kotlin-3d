package game.client
import java.nio.file.Files
import kotlin.test.*

class AudioSettingsTest {
 @Test fun gainsPersistAndMasterMultipliesChannels() {
  val path=Files.createTempDirectory("audio").resolve("settings")
  val settings=AudioSettings(path)
  settings.set(SoundChannel.MASTER,0.5f)
  settings.set(SoundChannel.WEATHER,0.4f)
  assertEquals(0.2f,AudioSettings(path).gain(SoundChannel.WEATHER))
  assertEquals(0.5f,settings.gain(SoundChannel.MASTER))
  settings.set(SoundChannel.MASTER,0f)
  assertEquals(0f,settings.gain(SoundChannel.AMBIENCE))
 }
 @Test fun injuryVoiceWaitsForThreeThenSixHits() {
  var draws=0
  val counter=InjuryVoiceCounter { if (draws++==0) 3 else 6 }
  repeat(2) { assertFalse(counter.hit()) }
  assertTrue(counter.hit())
  repeat(5) { assertFalse(counter.hit()) }
  assertTrue(counter.hit())
 }
}
