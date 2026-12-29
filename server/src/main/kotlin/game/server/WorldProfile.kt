package game.server

import game.shared.SiteProfile

/** One profile per server process. */
internal object WorldProfile {
    fun read(): SiteProfile = SiteProfile.configured()
}
