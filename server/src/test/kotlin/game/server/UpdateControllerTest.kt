package game.server

import game.server.cache.InMemoryGameCache
import game.server.update.UpdateController
import game.shared.GameApi
import java.nio.file.Files
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

/** Раздача обновлений: манифест и архив отдаются лаунчеру, пока они лежат в каталоге. */
class UpdateControllerTest {
    @Test
    fun `manifest and archive are served when published`() {
        val dir = Files.createTempDirectory("game-updates")
        Files.writeString(dir.resolve("manifest.txt"), "version=1\nfile=game-1.zip\nsha256=00\nsize=3\n")
        Files.writeString(dir.resolve("game-1.zip"), "abc")
        val mvc = MockMvcBuilders.standaloneSetup(UpdateController(dir.toString())).build()

        mvc.perform(get(GameApi.MANIFEST)).andExpect(status().isOk)
            .andExpect(content().string(containsString("version=1")))
        mvc.perform(get(GameApi.DOWNLOAD)).andExpect(status().isOk)
            .andExpect(content().bytes("abc".toByteArray()))
    }

    @Test
    fun `nothing is served when there is no published build`() {
        val dir = Files.createTempDirectory("game-updates-empty")
        val mvc = MockMvcBuilders.standaloneSetup(UpdateController(dir.toString())).build()

        mvc.perform(get(GameApi.MANIFEST)).andExpect(status().isNotFound)
        mvc.perform(get(GameApi.DOWNLOAD)).andExpect(status().isNotFound)
    }

    @Test
    fun `manifest is served from cache until it expires`() {
        val dir = Files.createTempDirectory("game-updates-cache")
        Files.writeString(dir.resolve("manifest.txt"), "version=1\nfile=game-1.zip\nsha256=00\nsize=3\n")
        Files.writeString(dir.resolve("game-1.zip"), "abc")
        val cache = InMemoryGameCache()
        val mvc = MockMvcBuilders.standaloneSetup(UpdateController(dir.toString(), cache)).build()

        mvc.perform(get(GameApi.MANIFEST)).andExpect(status().isOk)
            .andExpect(content().string(containsString("version=1")))
        Files.writeString(dir.resolve("manifest.txt"), "version=2\nfile=game-2.zip\nsha256=00\nsize=3\n")
        mvc.perform(get(GameApi.MANIFEST)).andExpect(status().isOk)
            .andExpect(content().string(containsString("version=1")))
        cache.manifest = null
        mvc.perform(get(GameApi.MANIFEST)).andExpect(status().isOk)
            .andExpect(content().string(containsString("version=2")))
    }
}
