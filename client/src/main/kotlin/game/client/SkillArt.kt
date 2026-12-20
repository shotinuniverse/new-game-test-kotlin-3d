package game.client

import game.shared.Skill

/** Regions of the two approved icon sheets. Atlas icons are not on an even 3x6 grid. */
internal object SkillArt {
    data class Region(val key: String, val u0: Float, val v0: Float, val u1: Float, val v1: Float)

    private const val ATLAS_W = 1145f
    private const val ATLAS_H = 1374f

    fun region(skill: Skill): Region {
        when (skill) {
            Skill.ONE_HANDED -> return revised(0f, 0f, 0.5f, 0.333f)
            Skill.TWO_HANDED -> return revised(0.5f, 0f, 1f, 0.333f)
            Skill.HARDINESS -> return revised(0f, 0.333f, 0.5f, 0.667f)
            Skill.ELOQUENCE -> return revised(0.5f, 0.333f, 1f, 0.667f)
            Skill.ALCHEMICAL_PROTECTION -> return revised(0.14f, 0.667f, 0.82f, 1f)
            else -> Unit
        }
        val box = when (skill) {
            Skill.PISTOLS -> intArrayOf(802, 49, 1098, 211)
            Skill.LONG_GUNS -> intArrayOf(30, 276, 376, 419)
            Skill.STEALTH -> intArrayOf(446, 225, 709, 447)
            Skill.LOCKPICKING -> intArrayOf(856, 225, 1050, 438)
            Skill.TRADE -> intArrayOf(815, 451, 1085, 641)
            Skill.BREWING -> intArrayOf(51, 660, 361, 860)
            Skill.LIGHT_ARMOR -> intArrayOf(495, 656, 675, 872)
            Skill.MEDIUM_ARMOR -> intArrayOf(858, 652, 1048, 874)
            Skill.RIDING -> intArrayOf(466, 875, 709, 1084)
            Skill.BOMBS -> intArrayOf(864, 878, 1038, 1079)
            Skill.GATHERING -> intArrayOf(65, 1098, 358, 1339)
            Skill.ENGINEERING -> intArrayOf(456, 1098, 724, 1337)
            else -> error("Missing skill art: $skill")
        }
        return atlas(box[0], box[1], box[2], box[3])
    }

    private fun atlas(x0: Int, y0: Int, x1: Int, y1: Int): Region {
        val pad = 2
        val left = (x0 - pad).coerceAtLeast(0)
        val top = (y0 - pad).coerceAtLeast(0)
        val right = (x1 + 1 + pad).coerceAtMost(ATLAS_W.toInt())
        val bottom = (y1 + 1 + pad).coerceAtMost(ATLAS_H.toInt())
        return Region("skills-atlas", left / ATLAS_W, top / ATLAS_H, right / ATLAS_W, bottom / ATLAS_H)
    }

    private fun revised(u0: Float, v0: Float, u1: Float, v1: Float) =
        Region("skills-revised-atlas", u0, v0, u1, v1)
}
