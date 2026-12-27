package game.client

internal class ClientSession(
    val connection: ServerLink?,
    createOffline: () -> OfflineSimulation,
) {
    val isOnline get() = connection != null
    val offline by lazy(createOffline)

    inline fun <T> route(online: ServerLink.() -> T, local: OfflineSimulation.() -> T): T =
        if (connection != null) connection.online() else offline.local()

    fun advanceOffline(dt: Float) {
        if (connection == null) offline.step(dt)
    }
}
