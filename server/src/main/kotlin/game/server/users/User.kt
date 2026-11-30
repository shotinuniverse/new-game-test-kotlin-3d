package game.server.users

data class User(
    val name: String,
    val surname: String,
    val username: String,
    val password: String,
    val email: String,
) {
    override fun toString(): String = "User(username=$username)"
}
