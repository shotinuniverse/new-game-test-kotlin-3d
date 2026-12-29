package game.client

/** Eight plots per page. The first two pages retain the original approved-for-viewing samples. */
internal object CityFacadeSamples {
    const val PAGES = 9
    val treatments = listOf(
        CityFacade.Treatment.CLASSICISM, CityFacade.Treatment.MERCHANT, CityFacade.Treatment.INDUSTRIAL,
        CityFacade.Treatment.PROVINCIAL, CityFacade.Treatment.COURTYARD, CityFacade.Treatment.CAPITAL
    )
    private val variants = CityFacade.Variant.entries.drop(1)

    fun plots(page: Int): List<CityFacade.Plot> {
        require(page in 3 until PAGES)
        val treatment=treatments[page-3]
        return (0 until 8).map { index ->
            val variant=variants[(index+(page-3)*3)%variants.size]
            val style=when (treatment) {
                CityFacade.Treatment.INDUSTRIAL ->
                    if (index == 6) CityFacade.Style.WING else CityFacade.Style.FACTORY
                CityFacade.Treatment.PROVINCIAL ->
                    if (index%3 == 0) CityFacade.Style.WING else CityFacade.Style.WOOD
                CityFacade.Treatment.MERCHANT -> when (index%3) {
                    0 -> CityFacade.Style.SHOP
                    1 -> CityFacade.Style.CORNER
                    else -> CityFacade.Style.STONE
                }
                CityFacade.Treatment.COURTYARD ->
                    if (index%2 == 0) CityFacade.Style.WING else CityFacade.Style.STONE
                else -> if (index%3 == 0) CityFacade.Style.CORNER else CityFacade.Style.STONE
            }
            val width=listOf(10.4f,11.1f,9.6f,10.8f,11.2f,9.9f,10.6f,10.1f)[index]
            val depth=listOf(8f,7f,9f,8.5f,7.5f,9f,8f,7f)[index]
            val floors=when (treatment) {
                CityFacade.Treatment.PROVINCIAL, CityFacade.Treatment.COURTYARD -> 2
                CityFacade.Treatment.INDUSTRIAL -> if (index%3 == 0) 3 else 2
                else -> if (index%3 == 0) 3 else 2
            }
            val exposed=buildSet {
                add(CityFacade.Side.FRONT); add(CityFacade.Side.BACK)
                if (index%4 == 0 || style == CityFacade.Style.CORNER) add(CityFacade.Side.LEFT)
                if (index%4 == 3 || style == CityFacade.Style.CORNER) add(CityFacade.Side.RIGHT)
            }
            CityFacade.Plot(page*100+index,width,depth,floors,style,exposed,variant,treatment)
        }
    }
}
