package game.client

/** Рисует одобренную GLB-модель ближнего оружия в системе хвата (начало в кулаке, +Y вдоль клинка). */
internal object MeleeWeaponRenderer {
    private val resources = mapOf(
        "H2" to "/meshes/weapons/h2.glb",
        "T1" to "/meshes/weapons/t1.glb",
        "K3" to "/meshes/weapons/k3.glb",
    )
    private val failed = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun draw(modelKey: String) {
        val resource = resources[modelKey]
        if (resource == null || resource in failed) {
            SwordModel.draw()
            return
        }
        try {
            GlbModels.draw(resource)
        } catch (failure: Throwable) {
            failed += resource
            System.err.println("Weapon GLB render fallback ($modelKey): ${failure.message}")
            SwordModel.draw()
        }
    }
}
