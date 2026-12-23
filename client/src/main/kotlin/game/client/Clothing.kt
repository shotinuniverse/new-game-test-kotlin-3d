package game.client

import game.shared.Wardrobe

/**
 * Wardrobe dispatcher. All silhouette, garment and material detail now comes from the
 * Blender-authored people kit (see HeritagePeople); these entry points keep the existing
 * SkeletalModel bone transforms, armour slots and wound-flush feedback intact.
 */
internal object Clothing {
    fun head(w: Wardrobe) = HeritagePeople.draw("head", w)
    fun body(w: Wardrobe) = HeritagePeople.draw("spine", w)
    fun shoulder(w: Wardrobe, flush: Float = 0f) = HeritagePeople.draw("arm", w, flush)
    fun forearm(w: Wardrobe, flush: Float = 0f) = HeritagePeople.draw("forearm", w, flush)
    fun thigh(w: Wardrobe) = HeritagePeople.draw("thigh", w)
    fun shin(w: Wardrobe) = HeritagePeople.draw("shin", w)
    fun foot(w: Wardrobe) = HeritagePeople.draw("foot", w)
}
