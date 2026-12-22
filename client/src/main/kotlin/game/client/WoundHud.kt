package game.client

import game.shared.Wounds

/** One fixed HUD position per limb; an active bleed takes visual priority. */
internal object WoundHud {
    fun armIcon(wounds: Wounds): String? = when {
        wounds.hasArmBleed -> "bleeding-arm"
        wounds.hasArm -> "wound-arm"
        else -> null
    }

    fun legIcon(wounds: Wounds): String? = when {
        wounds.hasLegBleed -> "bleeding-leg"
        wounds.hasLeg -> "wound-leg"
        else -> null
    }
}
