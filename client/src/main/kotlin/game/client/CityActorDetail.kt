package game.client

import kotlin.math.*

/** Rendering only. Simulation and IDs are independent of these thresholds. */
internal object CityActorDetail {
    data class Range(val full: Float,val far: Float)
    fun range(quality: RenderQuality): Range = when (quality) {
        RenderQuality.LOW -> Range(10f,72f)
        RenderQuality.BALANCED -> Range(14f,90f)
        else -> Range(18f,110f)
    }
    fun full(previous: Boolean,distance: Float,threshold: Float) =
        distance < threshold + if (previous) 2f else -2f

    /** Conservative footprint, including chunks between the two ends. */
    fun areaLoaded(minX: Float,minZ: Float,maxX: Float,maxZ: Float,
                   loaded: (Float,Float)->Boolean): Boolean {
        val lo=CityKey.at(minX,minZ)
        val hi=CityKey.at(maxX,maxZ)
        for (z in lo.z..hi.z) for (x in lo.x..hi.x) {
            val px=(x*CityKey.SIZE).coerceIn(minX,maxX)
            val pz=(z*CityKey.SIZE).coerceIn(minZ,maxZ)
            if (!loaded(px,pz)) return false
        }
        return true
    }
}
