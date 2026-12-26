package game.client

import org.joml.Quaternionf

/** Sampling for glTF STEP, LINEAR and CUBICSPLINE animation channels. */
internal object GlbAnimation {
    enum class Interpolation { STEP, LINEAR, CUBICSPLINE }

    fun sample(times: FloatArray, values: FloatArray, components: Int, time: Float,
               interpolation: Interpolation, rotation: Boolean = false): FloatArray {
        val stride = components * if (interpolation == Interpolation.CUBICSPLINE) 3 else 1
        require(times.isNotEmpty() && components > 0 && values.size.toLong() == times.size.toLong() * stride)
        require(time.isFinite() && times.all(Float::isFinite) && values.all(Float::isFinite))
        require((1 until times.size).all { times[it] > times[it - 1] }) { "Animation times must increase" }
        require(!rotation || components == 4)
        val result = FloatArray(components)
        fun copy(index: Int) {
            val start = index * stride + if (interpolation == Interpolation.CUBICSPLINE) components else 0
            values.copyInto(result, 0, start, start + components)
        }
        if (time <= times.first()) { copy(0); return result }
        if (time >= times.last()) { copy(times.lastIndex); return result }
        var low = 0
        var high = times.lastIndex
        while (low + 1 < high) {
            val mid = (low + high) ushr 1
            if (times[mid] <= time) low = mid else high = mid
        }
        if (interpolation == Interpolation.STEP) { copy(low); return result }
        val fraction = (time - times[low]) / (times[high] - times[low])
        if (interpolation == Interpolation.CUBICSPLINE) {
            val t2 = fraction * fraction
            val t3 = t2 * fraction
            val h00 = 2f * t3 - 3f * t2 + 1f
            val h10 = t3 - 2f * t2 + fraction
            val h01 = -2f * t3 + 3f * t2
            val h11 = t3 - t2
            val duration = times[high] - times[low]
            for (i in 0 until components) {
                val a = low * stride
                val b = high * stride
                result[i] = h00 * values[a + components + i] + h10 * duration * values[a + 2 * components + i] +
                    h01 * values[b + components + i] + h11 * duration * values[b + i]
            }
            if (rotation) {
                val q = Quaternionf(result[0], result[1], result[2], result[3])
                require(q.lengthSquared() > 1e-12f) { "Invalid interpolated rotation" }
                q.normalize()
                return floatArrayOf(q.x, q.y, q.z, q.w)
            }
            return result
        }
        if (rotation) {
            fun quaternion(index: Int): Quaternionf {
                val i = index * 4
                return Quaternionf(values[i], values[i + 1], values[i + 2], values[i + 3])
            }
            val q = quaternion(low).slerp(quaternion(high), fraction).normalize()
            return floatArrayOf(q.x, q.y, q.z, q.w)
        }
        for (i in 0 until components) {
            val a = values[low * components + i]
            result[i] = a + (values[high * components + i] - a) * fraction
        }
        return result
    }
}
