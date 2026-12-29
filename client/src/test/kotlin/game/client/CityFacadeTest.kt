package game.client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CityFacadeTest {
    private val plot = CityFacade.Plot(42,10.8f,8f,3,CityFacade.Style.STONE)

    @Test fun repeatableAndBounded() {
        val model = CityFacade.build(plot)
        assertEquals(model,CityFacade.build(plot))
        assertNotEquals(model,CityFacade.build(plot.copy(id=43)))
        assertTrue(model.faces.isNotEmpty())
        assertTrue(model.faces.all { it.points.size in 3..4 })
        assertTrue(model.faces.flatMap { it.points }.all {
            it.x.isFinite() && it.y.isFinite() && it.z.isFinite() &&
                it.y >= 0f && kotlin.math.abs(it.x) <= plot.width/2+1f &&
                kotlin.math.abs(it.z) <= plot.depth/2+1f
        })
    }
    @Test fun sharedWallsHaveNoWindows() {
        val all = CityFacade.build(plot)
        val front = CityFacade.build(plot.copy(exposed=setOf(CityFacade.Side.FRONT)))
        assertTrue(front.faces.size < all.faces.size)
        // No window glass projects beyond either side wall.
        assertTrue(front.faces.filter { it.color == 0x35484A }.flatMap { it.points }
            .all { kotlin.math.abs(it.x) < plot.width/2 })
    }
    @Test fun stylesAndInvalidDimensions() {
        for (style in CityFacade.Style.entries) assertTrue(CityFacade.build(plot.copy(style=style)).faces.isNotEmpty())
        assertFailsWith<IllegalArgumentException> { CityFacade.build(plot.copy(floors=4)) }
        assertFailsWith<IllegalArgumentException> { CityFacade.build(plot.copy(width=0f)) }
    }
    @Test fun variantsAreDistinctAndRepeatable() {
        val models=CityFacade.Variant.entries.map { variant ->
            val p=plot.copy(variant=variant)
            val model=CityFacade.build(p)
            assertEquals(model,CityFacade.build(p))
            model
        }
        assertEquals(models.size,models.toSet().size)
    }
    @Test fun gatewayLeavesGroundPassageOpen() {
        val model=CityFacade.build(plot.copy(variant=CityFacade.Variant.GATEWAY))
        assertTrue(model.faces.flatMap { it.points }.none {
            kotlin.math.abs(it.x) < 1f && it.y < 2f
        })
    }
    @Test fun catalogHasFortyEightDistinctNewGeometries() {
        val plots=(3 until CityFacadeSamples.PAGES).flatMap { CityFacadeSamples.plots(it) }
        assertEquals(48,plots.size)
        assertEquals(48,plots.map { it.id }.toSet().size)
        val shapes=plots.map { plot -> CityFacade.build(plot).faces.map { it.points } }
        assertEquals(48,shapes.toSet().size)
        for (plot in plots.filter { it.variant == CityFacade.Variant.GATEWAY }) {
            assertTrue(CityFacade.build(plot).faces.flatMap { it.points }.none {
                kotlin.math.abs(it.x) < 1f && it.y < .3f
            })
        }
    }
}
