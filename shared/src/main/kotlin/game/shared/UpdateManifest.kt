package game.shared

/** Опубликованная сборка: какой архив актуален и как его проверить после скачивания. */
data class UpdateManifest(
    val version: String,
    val file: String,
    val sha256: String,
    val size: Long,
    val notes: List<String> = emptyList(),
    val protocol: Int? = null,
) {
    fun encode(): String = buildString {
        append("version=").append(version).append('\n')
        append("file=").append(file).append('\n')
        append("sha256=").append(sha256).append('\n')
        append("size=").append(size).append('\n')
        protocol?.let { append("protocol=").append(it).append('\n') }
        for (note in notes) append("note=").append(note).append('\n')
    }

    companion object {
        /** Версия становится именем каталога — только безопасные символы. */
        val SAFE_NAME = Regex("[A-Za-z0-9._-]+")

        fun parse(text: String): UpdateManifest {
            val values = KeyValues.lines(text)
            fun value(key: String): String =
                values.firstOrNull { it.first == key }?.second?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalArgumentException("Manifest has no $key")

            val manifest = UpdateManifest(
                version = value("version"),
                file = value("file"),
                sha256 = value("sha256"),
                size = value("size").toLongOrNull() ?: throw IllegalArgumentException("Manifest has a bad size"),
                notes = values.filter { it.first == "note" }.map { it.second },
                protocol = values.firstOrNull { it.first == "protocol" }?.second?.toIntOrNull(),
            )
            require(SAFE_NAME.matches(manifest.version) && SAFE_NAME.matches(manifest.file)) {
                "Manifest has an unsafe name"
            }
            return manifest
        }
    }
}
