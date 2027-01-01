package game.client

import kotlin.math.*

/** Local-space architectural samples. The same dimensions can later be fitted to a plot. */
internal object CityFacade {
    enum class Style { STONE, WOOD, CORNER, SHOP, FACTORY, WING }
    enum class Side { FRONT, BACK, LEFT, RIGHT }
    enum class Variant { CLASSIC, ARCADE, BALCONY, GATEWAY, MANSARD, BRICK, RUSTIC, GABLE, SHUTTERS }
    enum class Treatment { STANDARD, CLASSICISM, MERCHANT, INDUSTRIAL, PROVINCIAL, COURTYARD, CAPITAL }
    data class Plot(
        val id: Int, val width: Float, val depth: Float, val floors: Int,
        val style: Style, val exposed: Set<Side> = Side.entries.toSet(),
        val variant: Variant = Variant.CLASSIC, val treatment: Treatment = Treatment.STANDARD,
        val clearance: Map<Side,Int> = emptyMap()
    ) {
        fun allows(side: Side, u: Float, length: Float, span: Float): Boolean {
            if (side !in exposed) return false
            val mask=clearance[side] ?: return true
            val lo=floor(((u-span/2)/length+.5f)*32).toInt()
            val hi=floor(((u+span/2)/length+.5f)*32).toInt()
            if (lo < 0 || hi > 31) return false
            return (lo..hi).all { (mask ushr it) and 1 != 0 }
        }
    }
    data class Point(val x: Float, val y: Float, val z: Float)
    data class Face(val points: List<Point>, val color: Int)
    data class Model(val faces: List<Face>)

    private val stone = intArrayOf(0xB4A17D, 0xA88F73, 0xB7AA89, 0x9E8C79)
    private val wood = intArrayOf(0x846647, 0x967854, 0x77634D)
    private fun hash(id: Int): Int {
        var n = id * 0x45d9f3b + 0x13579
        n = (n xor (n ushr 16)) * 0x45d9f3b
        return n xor (n ushr 16)
    }
    private fun bays(plot: Plot, length: Float): Int {
        val width=when (plot.treatment) {
            Treatment.INDUSTRIAL -> 3.15f
            Treatment.CLASSICISM, Treatment.CAPITAL -> 2.65f
            Treatment.PROVINCIAL -> 2.05f
            Treatment.COURTYARD -> 2.5f
            else -> if (plot.style == Style.FACTORY) 2.5f else 2.25f
        }
        return max(2, floor(length/width).toInt())
    }
    private fun windowWidth(plot: Plot, floor: Int, spacing: Float) = min(when {
        plot.treatment == Treatment.INDUSTRIAL -> 1.55f
        plot.treatment == Treatment.MERCHANT && floor == 0 -> 1.48f
        plot.treatment == Treatment.PROVINCIAL -> .83f
        else -> 1.08f
    },spacing*.61f)
    private fun glass(plot: Plot, floor: Int, bay: Int, side: Side): Int =
        if (Math.floorMod(hash(plot.id xor (floor*137+bay*31+side.ordinal*19)),5) == 0) 0x47665F else 0x35484A
    private fun doorBay(plot: Plot, length: Float, count: Int): Int {
        val preferred=if (plot.treatment == Treatment.PROVINCIAL || plot.treatment == Treatment.COURTYARD)
            max(0,count-2) else count/2
        return (0 until count).filter {
            plot.allows(Side.FRONT,-length/2+(it+.5f)*length/count,length,1.3f)
        }.minByOrNull { abs(it-preferred) } ?: -1
    }
    private fun wallColor(plot: Plot): Int {
        val timber=plot.style == Style.WOOD || plot.style == Style.WING
        val palette=if (timber) wood else stone
        val originalColor=when (plot.variant) {
            Variant.ARCADE -> 0xB59A68
            Variant.BALCONY -> 0x9EA89A
            Variant.GATEWAY -> 0xB38A71
            Variant.MANSARD -> 0xA8A38B
            Variant.BRICK -> 0x986B53
            Variant.RUSTIC -> 0x89704E
            Variant.GABLE -> 0x9B805A
            Variant.SHUTTERS -> 0xA48D66
            else -> palette[Math.floorMod(hash(plot.id),palette.size)]
        }
        return when (plot.treatment) {
            Treatment.CLASSICISM -> intArrayOf(0xC3AE82,0xB5A17B,0xB8AA8F)[Math.floorMod(hash(plot.id),3)]
            Treatment.MERCHANT -> intArrayOf(0xA78469,0xB5976F,0xA89C7D)[Math.floorMod(hash(plot.id),3)]
            Treatment.INDUSTRIAL -> intArrayOf(0x98634D,0x8E6C58,0xA47C61)[Math.floorMod(hash(plot.id),3)]
            Treatment.PROVINCIAL -> intArrayOf(0x94734E,0xA28A60,0x847257)[Math.floorMod(hash(plot.id),3)]
            Treatment.COURTYARD -> intArrayOf(0x969786,0xA49B86,0x938C7A)[Math.floorMod(hash(plot.id),3)]
            Treatment.CAPITAL -> intArrayOf(0xB8A783,0x9DA79D,0xB39A81)[Math.floorMod(hash(plot.id),3)]
            Treatment.STANDARD -> originalColor
        }
    }

    /** Shared silhouette for medium and far LOD. Window planes remain inside the footprint. */
    fun simplified(plot: Plot, windows: Boolean): Model {
        val faces=mutableListOf<Face>()
        fun face(c: Int,vararg p: Point) { faces.add(Face(p.toList(),c)) }
        fun p(x: Float,y: Float,z: Float) = Point(x,y,z)
        val x=plot.width/2; val z=plot.depth/2
        val h=.62f+plot.floors*3.05f
        val color=wallColor(plot)
        val timber=plot.style == Style.WOOD || plot.style == Style.WING
        val roof=if (timber) 0x5C5042 else 0x51595A
        val a=p(-x,0f,-z); val b=p(x,0f,-z); val c=p(x,0f,z); val d=p(-x,0f,z)
        val aa=p(-x,h,-z); val bb=p(x,h,-z); val cc=p(x,h,z); val dd=p(-x,h,z)
        face(color,a,b,bb,aa); face(color,b,c,cc,bb)
        face(color,c,d,dd,cc); face(color,d,a,aa,dd)
        val gable=plot.variant == Variant.GABLE || timber || plot.treatment == Treatment.PROVINCIAL
        val mansard=plot.variant == Variant.MANSARD ||
            plot.treatment == Treatment.CAPITAL && plot.variant != Variant.GABLE
        val rx=x+.26f; val rz=z+.26f
        val ridge=if (gable && !mansard) rx else max(0f,rx-rz*.65f)
        val rise=when {
            mansard -> 2.8f
            plot.treatment == Treatment.INDUSTRIAL -> 1.15f
            plot.treatment == Treatment.COURTYARD -> 1.45f
            gable -> 2.35f
            else -> 1.85f
        }
        val ra=p(-rx,h,-rz); val rb=p(rx,h,-rz); val rc=p(rx,h,rz); val rd=p(-rx,h,rz)
        val l=p(-ridge,h+rise,0f); val r=p(ridge,h+rise,0f)
        if (mansard) {
            val ix=rx*.83f; val iz=rz*.68f; val y=h+1.55f
            val u=p(-ix,y,-iz); val v=p(ix,y,-iz); val w=p(ix,y,iz); val t=p(-ix,y,iz)
            face(roof,ra,rb,v,u); face(roof,rb,rc,w,v)
            face(roof,rc,rd,t,w); face(roof,rd,ra,u,t)
            face(roof,u,v,r,l); face(roof,w,t,l,r); face(roof,t,u,l); face(roof,v,w,r)
        } else {
            face(roof,ra,rb,r,l); face(roof,rc,rd,l,r)
            face(if (gable) color else roof,rd,ra,l); face(if (gable) color else roof,rb,rc,r)
        }
        // A single chimney preserves the roof silhouette at distance.
        val cx=x*.52f
        val lo=h+rise*.6f; val hi=h+rise+.55f
        face(0x806653,p(cx-.3f,lo,-.3f),p(cx+.3f,lo,-.3f),p(cx+.3f,hi,-.3f),p(cx-.3f,hi,-.3f))
        face(0x806653,p(cx+.3f,lo,-.3f),p(cx+.3f,lo,.3f),p(cx+.3f,hi,.3f),p(cx+.3f,hi,-.3f))
        face(0x806653,p(cx+.3f,hi,-.3f),p(cx+.3f,hi,.3f),p(cx-.3f,hi,.3f),p(cx-.3f,hi,-.3f))
        if (windows) for (side in plot.exposed) {
            val length=if (side == Side.FRONT || side == Side.BACK) plot.width else plot.depth
            val count=bays(plot,length)
            fun at(u: Float,y: Float) = when (side) {
                Side.FRONT -> p(u,y,-z-.025f)
                Side.BACK -> p(u,y,z+.025f)
                Side.LEFT -> p(-x-.025f,y,u)
                Side.RIGHT -> p(x+.025f,y,u)
            }
            for (floor in 0 until plot.floors) for (i in 0 until count) {
                val u=-length/2+(i+.5f)*length/count
                val y=1.22f+floor*3.05f
                val door=side == Side.FRONT && floor == 0 && i == doorBay(plot,length,count)
                val width=windowWidth(plot,floor,length/count)
                if (!plot.allows(side,u,length,if (door) 1.3f else width+.3f)) continue
                val bottom=if (door) .64f else y
                val top=if (door) 2.85f else y+1.65f
                val half=if (door) .5f else width/2
                face(if (door) 0x493729 else glass(plot,floor,i,side),at(u-half,bottom),at(u+half,bottom),
                    at(u+half,top),at(u-half,top))
            }
        }
        return Model(faces)
    }
    fun build(plot: Plot): Model {
        require(plot.width >= 4f && plot.depth >= 3f && plot.floors in 1..3)
        val faces = mutableListOf<Face>()
        fun face(color: Int, vararg p: Point) { faces.add(Face(p.toList(),color)) }
        fun box(x: Float,y: Float,z: Float,w: Float,h: Float,d: Float,c: Int) {
            val a=x-w/2; val b=x+w/2; val l=z-d/2; val r=z+d/2; val t=y+h
            fun p(x: Float,y: Float,z: Float) = Point(x,y,z)
            face(c,p(a,y,l),p(b,y,l),p(b,t,l),p(a,t,l))
            face(c,p(b,y,r),p(a,y,r),p(a,t,r),p(b,t,r))
            face(c,p(a,y,r),p(a,y,l),p(a,t,l),p(a,t,r))
            face(c,p(b,y,l),p(b,y,r),p(b,t,r),p(b,t,l))
            face(c,p(a,t,l),p(b,t,l),p(b,t,r),p(a,t,r))
        }
        val w=plot.width; val d=plot.depth
        val timber=plot.style == Style.WOOD || plot.style == Style.WING
        val treatment=plot.treatment
        val color=wallColor(plot)
        val base=0x71675B
        val trim=if (timber) 0xA48761 else 0xC7B795
        val roof=if (timber) 0x5C5042 else 0x51595A
        val floorH=3.05f
        val h=.62f+plot.floors*floorH
        val passage=plot.variant == Variant.GATEWAY && w >= 6f &&
            Side.FRONT in plot.exposed && Side.BACK in plot.exposed
        if (passage) {
            val wing=(w-2.5f)/2
            box(-(1.25f+wing/2),0f,0f,wing,.62f,d,base)
            box(1.25f+wing/2,0f,0f,wing,.62f,d,base)
        } else box(0f,0f,0f,w,.62f,d,base)
        if (passage) {
            val gap=2.5f
            val wing=(w-gap)/2
            box(-(gap+wing)/2,.62f,0f,wing,h-.62f,d,color)
            box((gap+wing)/2,.62f,0f,wing,h-.62f,d,color)
            box(0f,3.45f,0f,gap,h-3.45f,d,color)
            // Fill the corners above the vault and build its underside through the house.
            for (i in 0 until 8) {
                fun edge(j: Int, z: Float): Point {
                    val angle=PI.toFloat()*j/8
                    return Point(cos(angle)*1.25f,2.18f+sin(angle)*1.25f,z)
                }
                val a=edge(i,-d/2); val b=edge(i+1,-d/2)
                val c=edge(i,d/2); val e=edge(i+1,d/2)
                face(color,a,b,Point(b.x,3.45f,b.z),Point(a.x,3.45f,a.z))
                face(color,e,c,Point(c.x,3.45f,c.z),Point(e.x,3.45f,e.z))
                face(base,a,c,e,b)
            }
        } else box(0f,.62f,0f,w,h-.62f,d,color)
        box(0f,h-.20f,0f,w+.34f,.22f,d+.34f,trim)
        if (treatment == Treatment.CLASSICISM || treatment == Treatment.CAPITAL) {
            box(0f,h-.40f,0f,w+.22f,.13f,d+.22f,trim)
            box(0f,h+.02f,0f,w+.48f,.12f,d+.48f,trim)
        }
        if (!timber) for (floor in 1 until plot.floors)
            box(0f,.62f+floor*floorH-.13f,0f,w+.12f,.13f,d+.12f,trim)

        // Each side has its own outward normal. Shared walls are left blank.
        for (side in plot.exposed) {
            val length=if (side == Side.FRONT || side == Side.BACK) w else d
            fun panel(u: Float,y: Float,offset: Float,span: Float,height: Float,thick: Float,c: Int) {
                when (side) {
                    Side.FRONT -> box(u,y,-d/2-offset,span,height,thick,c)
                    Side.BACK -> box(u,y,d/2+offset,span,height,thick,c)
                    Side.LEFT -> box(-w/2-offset,y,u,thick,height,span,c)
                    Side.RIGHT -> box(w/2+offset,y,u,thick,height,span,c)
                }
            }
            fun surface(u: Float,y: Float,offset: Float) = when (side) {
                Side.FRONT -> Point(u,y,-d/2-offset)
                Side.BACK -> Point(u,y,d/2+offset)
                Side.LEFT -> Point(-w/2-offset,y,u)
                Side.RIGHT -> Point(w/2+offset,y,u)
            }
            fun arch(u: Float, y: Float, radius: Float, thickness: Float) {
                for (segment in 0 until 8) {
                    val a=PI.toFloat()*segment/8
                    val b=PI.toFloat()*(segment+1)/8
                    fun at(angle: Float,r: Float) = surface(u+cos(angle)*r,y+sin(angle)*r,.22f)
                    face(trim,at(a,radius),at(b,radius),at(b,radius+thickness),at(a,radius+thickness))
                }
            }
            if (passage && (side == Side.FRONT || side == Side.BACK)) {
                panel(-1.38f,0f,.08f,.26f,2.2f,.24f,trim)
                panel(1.38f,0f,.08f,.26f,2.2f,.24f,trim)
                arch(0f,2.18f,1.25f,.20f)
            }
            if (plot.variant == Variant.BRICK || plot.variant == Variant.RUSTIC) {
                val step=if (plot.variant == Variant.BRICK) .32f else .63f
                for (course in 1 until (h/step).toInt()) {
                    val c=if (plot.variant == Variant.BRICK) 0x785B4A else 0x897A65
                    if (passage && (side == Side.FRONT || side == Side.BACK) && course*step < 3.45f) {
                        val span=(length-2.6f)/2
                        for (sign in listOf(-1f,1f))
                            panel(sign*(1.3f+span/2),course*step,.006f,span,.025f,.025f,c)
                    } else panel(0f,course*step,.006f,length,.025f,.025f,c)
                }
            }
            val bays=bays(plot,length)
            val spacing=length/bays
            if (treatment == Treatment.CLASSICISM || treatment == Treatment.CAPITAL) {
                for (i in 0..bays) {
                    val u=(-length/2+i*spacing).coerceIn(-length/2+.17f,length/2-.17f)
                    if (passage && (side == Side.FRONT || side == Side.BACK) && abs(u) < 1.5f) continue
                    panel(u,.68f,.055f,.20f,h-.98f,.15f,trim)
                    panel(u,h-.55f,.10f,.38f,.18f,.22f,trim)
                }
            }
            if (treatment == Treatment.MERCHANT && side == Side.FRONT) {
                panel(0f,3.18f,.17f,length*.68f,.39f,.32f,0x554533)
                panel(0f,3.57f,.27f,length*.72f,.10f,.56f,base)
            }
            if (treatment == Treatment.COURTYARD || treatment == Treatment.INDUSTRIAL) {
                if (passage && (side == Side.FRONT || side == Side.BACK)) {
                    val span=(length-2.6f)/2
                    for (s in listOf(-1f,1f)) panel(s*(1.3f+span/2),.38f,.055f,span,.20f,.14f,base)
                } else panel(0f,.38f,.055f,length,.20f,.14f,base)
                if (treatment == Treatment.INDUSTRIAL)
                    panel(0f,h-.72f,.05f,length,.19f,.15f,trim)
            }
            if (!timber) for (edge in listOf(-1f,1f)) {
                val u=edge*(length/2-.22f)
                for (course in 0 until (h/.58f).toInt())
                    panel(u,.67f+course*.58f,.035f,if (course%2 == 0) .42f else .31f,
                        .39f,.10f,trim)
            }
            for (floor in 0 until plot.floors) for (bay in 0 until bays) {
                val u=-length/2+(bay+.5f)*spacing
                if (passage && floor == 0 && (side == Side.FRONT || side == Side.BACK) &&
                    abs(u) < 2.1f) continue
                val y=.62f+floor*floorH+.60f
                val entrance=!passage && floor == 0 && side == Side.FRONT && bay == doorBay(plot,length,bays)
                val ww=windowWidth(plot,floor,spacing)
                val extra=if (plot.variant == Variant.SHUTTERS || treatment == Treatment.PROVINCIAL) .8f else .3f
                if (!plot.allows(side,u,length,if (entrance) 1.3f else ww+extra)) continue
                if (entrance) {
                    panel(u,.63f,.045f,1.22f,2.42f,.13f,trim)
                    panel(u,.64f,.13f,1.00f,2.22f,.10f,0x493729)
                    panel(u,2.38f,.19f,.80f,.38f,.055f,0x35484A)
                    panel(u,1.04f,.19f,.67f,.94f,.055f,0x604934)
                    panel(u+.33f,1.62f,.20f,.09f,.12f,.09f,0xB18B4C)
                } else {
                    val wh=when {
                        treatment == Treatment.PROVINCIAL -> 1.42f
                        plot.style == Style.FACTORY -> 1.65f
                        else -> 1.72f
                    }
                    panel(u,y-.10f,.045f,ww+.22f,wh+.20f,.13f,trim)
                    val pane=glass(plot,floor,bay,side)
                    panel(u,y,.13f,ww,wh,.10f,pane)
                    panel(u,y,.20f,.055f,wh,.055f,trim)
                    panel(u,y+wh*.61f,.20f,ww,.05f,.055f,trim)
                    if (treatment == Treatment.INDUSTRIAL) {
                        panel(u,y+wh*.30f,.20f,ww,.045f,.055f,trim)
                        for (s in listOf(-1f,1f)) panel(u+s*ww/3,y,.20f,.045f,wh,.055f,trim)
                    }
                    panel(u,y-.14f,.16f,ww+.32f,.12f,.32f,base)
                    if ((plot.variant == Variant.ARCADE || treatment == Treatment.MERCHANT) && floor == 0) {
                        arch(u,y+wh,ww/2,.14f)
                        for (segment in 0 until 8) {
                            val a=PI.toFloat()*segment/8
                            val b=PI.toFloat()*(segment+1)/8
                            face(pane,surface(u,y+wh,.19f),
                                surface(u+cos(a)*ww/2,y+wh+sin(a)*ww/2,.19f),
                                surface(u+cos(b)*ww/2,y+wh+sin(b)*ww/2,.19f))
                        }
                    } else if (!timber) {
                        panel(u,y+wh+.09f,.10f,ww+.36f,.13f,.21f,trim)
                        if (floor == 1 && plot.style != Style.FACTORY)
                            panel(u,y+wh+.22f,.12f,ww+.10f,.10f,.24f,trim)
                    }
                    if (plot.variant == Variant.SHUTTERS || treatment == Treatment.PROVINCIAL) for (edge in listOf(-1f,1f)) {
                        val shutter=u+edge*(ww/2+.27f)
                        panel(shutter,y,.12f,.36f,wh,.12f,0x586653)
                        for (slat in 1..5)
                            panel(shutter,y+slat*wh/6,.19f,.31f,.035f,.05f,0x46523F)
                    } else if (timber && plot.style == Style.WOOD)
                        for (edge in listOf(-1f,1f))
                            panel(u+edge*(ww/2+.15f),y,.10f,.18f,wh,.10f,0x655640)
                    if ((plot.variant == Variant.BALCONY || treatment == Treatment.CAPITAL && bay == bays/2) &&
                        floor == 1 && side == Side.FRONT) {
                        panel(u,y-.25f,.43f,ww+.46f,.15f,.92f,base)
                        panel(u,y+.65f,.85f,ww+.40f,.06f,.07f,0x414441)
                        for (bar in -2..2)
                            panel(u+bar*(ww+.3f)/4,y-.1f,.85f,.045f,.78f,.06f,0x414441)
                    }
                }
            }
            if (timber) for (row in 1 until (h/.38f).toInt())
                panel(0f,row*.38f,.006f,length,.022f,.025f,0x69513D)
        }
        val rw=w/2+.26f; val rd=d/2+.26f
        val mansard=plot.variant == Variant.MANSARD ||
            treatment == Treatment.CAPITAL && plot.variant != Variant.GABLE
        val gable=!mansard && (timber || plot.variant == Variant.GABLE || treatment == Treatment.PROVINCIAL)
        val rise=when {
            mansard -> 2.8f
            treatment == Treatment.INDUSTRIAL -> 1.15f
            treatment == Treatment.COURTYARD -> 1.45f
            gable -> 2.35f
            else -> 1.85f
        }
        val ridge=if (gable) rw else max(0f,rw-rd*.65f)
        fun p(x: Float,y: Float,z: Float) = Point(x,y,z)
        val a=p(-rw,h,-rd); val b=p(rw,h,-rd); val c=p(rw,h,rd); val e=p(-rw,h,rd)
        val l=p(-ridge,h+rise,0f); val r=p(ridge,h+rise,0f)
        if (mansard) {
            val ix=rw*.83f; val iz=rd*.68f; val mid=h+1.55f
            val aa=p(-ix,mid,-iz); val bb=p(ix,mid,-iz)
            val cc=p(ix,mid,iz); val ee=p(-ix,mid,iz)
            val ll=p(-ridge,h+rise,0f); val rr=p(ridge,h+rise,0f)
            face(roof,a,b,bb,aa); face(roof,b,c,cc,bb)
            face(roof,c,e,ee,cc); face(roof,e,a,aa,ee)
            face(roof,aa,bb,rr,ll); face(roof,cc,ee,ll,rr)
            face(roof,ee,aa,ll); face(roof,bb,cc,rr)
            for (i in -1..1) {
                val x=i*w*.26f
                box(x,h+.40f,-rd*.83f,.94f,1.05f,.72f,trim)
                box(x,h+.57f,-rd*.83f-.37f,.65f,.67f,.06f,0x35484A)
                box(x,h+1.43f,-rd*.83f,1.10f,.12f,.85f,roof)
            }
        } else {
            face(roof,a,b,r,l); face(roof,c,e,l,r)
            face(if (gable) color else roof,e,a,l)
            face(if (gable) color else roof,b,c,r)
        }
        if (treatment == Treatment.CLASSICISM && Side.FRONT in plot.exposed && !passage) {
            val z=-d/2-.24f
            val half=min(w*.27f,2.6f)
            face(trim,p(-half,h+.12f,z),p(half,h+.12f,z),p(0f,h+1.05f,z))
            box(0f,h+.05f,z,half*2+.16f,.14f,.30f,trim)
        }
        if (treatment == Treatment.INDUSTRIAL) {
            for (i in listOf(-1f,1f)) {
                box(i*w*.34f,h+.12f,d*.21f,.68f,1.55f,.68f,0x755845)
                box(i*w*.34f,h+1.60f,d*.21f,.85f,.16f,.85f,base)
            }
        }
        box(0f,h+rise-.06f,0f,max(.3f,ridge*2),.12f,.19f,roof)
        if (plot.style == Style.SHOP && Side.FRONT in plot.exposed) {
            box(0f,3.08f,-d/2-.16f,min(w-.5f,4.8f),.48f,.24f,0x503E32)
            box(0f,3.58f,-d/2-.38f,min(w-.3f,5.2f),.13f,.82f,0x625D50)
        }
        if (plot.style == Style.FACTORY) {
            box(w*.28f,h,0f,1.2f,rise+1.9f,1.2f,0x755847)
            box(w*.28f,h+rise+1.75f,0f,1.45f,.22f,1.45f,base)
        }
        val chimneyX=if (hash(plot.id) and 1 == 0) w*.27f else -w*.27f
        box(chimneyX,h+rise*.68f,0f,.65f,1.45f,.70f,0x806653)
        box(chimneyX,h+rise*.68f+1.32f,0f,.82f,.17f,.87f,base)
        // Rainwater pipes on exposed fronts, kept clear of door bays.
        if (Side.FRONT in plot.exposed) {
            val x=w/2-.32f
            if (plot.allows(Side.FRONT,x,w,.22f)) {
                val z=-d/2-.15f
                val metal=0x635B4D
                box(x,.30f,z,.12f,h-.30f,.12f,metal)
                box(x,h-.15f,z-.05f,.18f,.22f,.23f,metal)
                box(x,.22f,z-.12f,.14f,.14f,.34f,metal)
            }
        }
        return Model(faces)
    }
}
