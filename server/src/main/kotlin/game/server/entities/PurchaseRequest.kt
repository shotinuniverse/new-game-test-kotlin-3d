package game.server.entities

/** Журнал применённых сделок. Для операций помимо BUY ключ содержит тип сделки, itemId равен нулю. */
data class PurchaseRequest(
    val id: PurchaseRequestKey = PurchaseRequestKey(),
    val itemId: Long = 0,
)

data class PurchaseRequestKey(
    val playerId: Long = 0,
    val requestKey: String = "",
)
