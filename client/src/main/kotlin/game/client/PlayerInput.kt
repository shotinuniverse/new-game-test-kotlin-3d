package game.client

data class PlayerInput(
    val forward: Boolean = false,
    val backward: Boolean = false,
    val left: Boolean = false,
    val right: Boolean = false,
    val jump: Boolean = false,
    val sprint: Boolean = false,
    val interact: Boolean = false
)
