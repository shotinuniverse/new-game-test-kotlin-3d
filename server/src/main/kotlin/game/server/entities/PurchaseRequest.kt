package game.server.entities

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Table
import java.io.Serializable

/** Журнал применённых сделок. Для операций помимо BUY ключ содержит тип сделки, itemId равен нулю. */
@Entity
@Table(name = "purchase_requests")
data class PurchaseRequest(
    @EmbeddedId val id: PurchaseRequestKey = PurchaseRequestKey(),
    @Column(name = "item_id", nullable = false) val itemId: Long = 0,
)

@Embeddable
data class PurchaseRequestKey(
    @Column(name = "player_id") val playerId: Long = 0,
    @Column(name = "request_key", length = 64) val requestKey: String = "",
) : Serializable
