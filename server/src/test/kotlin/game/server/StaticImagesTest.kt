package game.server

import game.server.cache.InMemoryGameCache
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.boot.DefaultApplicationArguments

class StaticImagesTest {
    @Test
    fun `loads bundled icons and skill atlases without replacing database images`() {
        val dataSource = DriverManagerDataSource("jdbc:h2:mem:seed-images-${System.nanoTime()};DB_CLOSE_DELAY=-1", "sa", "")
        val jdbc = JdbcTemplate(dataSource)
        jdbc.execute("CREATE TABLE static_images (image_key VARCHAR(128) PRIMARY KEY, content_type VARCHAR(100), image_data BLOB)")
        jdbc.update("INSERT INTO static_images VALUES (?, ?, ?)", "heart-hp", "image/png", byteArrayOf(9))
        StaticImages(jdbc).run(DefaultApplicationArguments())
        assertArrayEquals(byteArrayOf(9), jdbc.queryForObject("SELECT image_data FROM static_images WHERE image_key = 'heart-hp'", ByteArray::class.java))
        val lung = jdbc.queryForObject("SELECT image_data FROM static_images WHERE image_key = 'lung-stamina'", ByteArray::class.java)
        val resource = javaClass.getResourceAsStream("/static-images/lung-stamina.png")!!.use { it.readBytes() }
        assertArrayEquals(resource, lung)
        for (key in listOf("wound-arm", "wound-leg", "bleeding-arm", "bleeding-leg", "hotbar-saber", "hotbar-pistol", "skills-atlas", "skills-revised-atlas")) {
            val stored = jdbc.queryForObject("SELECT image_data FROM static_images WHERE image_key = ?", ByteArray::class.java, key)
            val source = javaClass.getResourceAsStream("/static-images/$key.png")!!.use { it.readBytes() }
            assertArrayEquals(source, stored)
        }
    }

    @Test
    fun `serves current database bytes and supports conditional requests`() {
        val dataSource = DriverManagerDataSource("jdbc:h2:mem:images-${System.nanoTime()};DB_CLOSE_DELAY=-1", "sa", "")
        val jdbc = JdbcTemplate(dataSource)
        jdbc.execute("CREATE TABLE static_images (image_key VARCHAR(128) PRIMARY KEY, content_type VARCHAR(100), image_data BLOB)")
        jdbc.update("INSERT INTO static_images VALUES (?, ?, ?)", "heart-hp", "image/png", byteArrayOf(1, 2, 3))
        val mvc = MockMvcBuilders.standaloneSetup(StaticImagesController(jdbc)).build()
        val first = mvc.perform(get("/static-images/heart-hp")).andExpect(status().isOk).andReturn().response
        assertArrayEquals(byteArrayOf(1, 2, 3), first.contentAsByteArray)
        assertEquals("image/png", first.contentType)
        val tag = first.getHeader("ETag")!!
        mvc.perform(get("/static-images/heart-hp").header("If-None-Match", tag)).andExpect(status().isNotModified)
        jdbc.update("UPDATE static_images SET image_data = ? WHERE image_key = ?", byteArrayOf(4, 5), "heart-hp")
        val changed = mvc.perform(get("/static-images/heart-hp").header("If-None-Match", tag)).andExpect(status().isOk).andReturn().response
        assertArrayEquals(byteArrayOf(4, 5), changed.contentAsByteArray)
        mvc.perform(get("/static-images/absent")).andExpect(status().isNotFound)
    }

    @Test
    fun `serves static image from cache when redis is available`() {
        val dataSource = DriverManagerDataSource("jdbc:h2:mem:images-cache-${System.nanoTime()};DB_CLOSE_DELAY=-1", "sa", "")
        val jdbc = JdbcTemplate(dataSource)
        jdbc.execute("CREATE TABLE static_images (image_key VARCHAR(128) PRIMARY KEY, content_type VARCHAR(100), image_data BLOB)")
        jdbc.update("INSERT INTO static_images VALUES (?, ?, ?)", "heart-hp", "image/png", byteArrayOf(1, 2, 3))
        val cache = InMemoryGameCache()
        val mvc = MockMvcBuilders.standaloneSetup(StaticImagesController(jdbc, cache)).build()

        val first = mvc.perform(get("/static-images/heart-hp")).andExpect(status().isOk).andReturn().response
        assertArrayEquals(byteArrayOf(1, 2, 3), first.contentAsByteArray)
        assertEquals(3, cache.images.getValue("heart-hp").bytes.size)

        // База изменилась, но до истечения TTL картинку отдаёт кэш.
        jdbc.update("UPDATE static_images SET image_data = ? WHERE image_key = ?", byteArrayOf(4, 5), "heart-hp")
        val cached = mvc.perform(get("/static-images/heart-hp")).andExpect(status().isOk).andReturn().response
        assertArrayEquals(byteArrayOf(1, 2, 3), cached.contentAsByteArray)

        cache.images.clear()
        val refreshed = mvc.perform(get("/static-images/heart-hp")).andExpect(status().isOk).andReturn().response
        assertArrayEquals(byteArrayOf(4, 5), refreshed.contentAsByteArray)
    }
}
