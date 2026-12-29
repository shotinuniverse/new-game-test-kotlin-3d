package game.client

import com.google.gson.Gson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CityFacadeParcelTest {
    @Test fun allSurveyedHousesMatchTheOriginalMap() {
        val gson=Gson()
        val keys=javaClass.getResourceAsStream("/city-facades/index.txt")!!.bufferedReader().use { it.readLines() }
        var count=0
        var usable=0
        val ids=mutableSetOf<Int>()
        for (name in keys) {
            val parts=name.split('_').map { it.toInt() }
            val key=CityKey(parts[0],parts[1])
            val parcels=CityFacadeParcel.read(key)
            val pieces=javaClass.getResourceAsStream("/city-full/$name.json")!!.bufferedReader().use {
                gson.fromJson(it,Array<CityPiece>::class.java)
            }
            for (parcel in parcels) {
                count++
                assertTrue(ids.add(parcel.id),"Duplicate ID ${parcel.id}")
                assertEquals(1,pieces.count(parcel::matches),"Unmatched house in $name: ${parcel.id}")
                val plot=parcel.plot()
                if (plot != null) {
                    usable++
                    assertTrue(CityFacade.Side.FRONT in plot.exposed)
                    assertTrue(plot.variant != CityFacade.Variant.GATEWAY)
                }
            }
        }
        assertEquals(3108,count)
        assertTrue(usable > 3000,"Only $usable usable plots")
    }

    @Test fun packedLevelsAreFiniteAndRepeatable() {
        val parcel=CityFacadeParcel.read(CityKey(0,0)).first { it.plot() != null }
        val plot=assertNotNull(parcel.plot())
        for (level in 0..2) {
            fun packed(): FloatArray {
                val out=CityFacadeVertices()
                val model=if (level == 2) CityFacade.build(plot) else CityFacade.simplified(plot,level == 1)
                parcel.append(plot,model,out)
                return out.finish()
            }
            val vertices=packed()
            assertTrue(vertices.isNotEmpty() && vertices.size%18 == 0)
            assertTrue(vertices.all { it.isFinite() })
            assertTrue(vertices.contentEquals(packed()))
        }
    }
}
