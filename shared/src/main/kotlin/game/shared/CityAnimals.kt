package game.shared

import kotlin.math.*

/** Small local circuits in courtyards. Sampling is independent of loaded chunks. */
object CityAnimals {
    private data class Animal(val id: Long, val type: String, val route: CityRoutes.Route)
    private val animals: List<Animal> by lazy {
        buildList {
            for ((index,yard) in CityStreets.yards.withIndex()) {
                if (index%17 != 0) continue
                val a=CityPoint((yard[0].x+yard[1].x)/2,(yard[0].z+yard[1].z)/2)
                val b=(0 until 16).asSequence().map { n ->
                    val angle=n*PI.toFloat()/8
                    CityPoint(a.x+cos(angle)*3f,a.z+sin(angle)*3f)
                }.firstOrNull { CityRoutes.clearLine(a,it) }
                if (b == null || !CityDecor.canStand(a.x,a.z)) continue
                val type=when ((index/17)%5) {
                    0,1 -> WorldRules.CHICKEN_TYPE
                    2 -> WorldRules.CAT_TYPE
                    else -> WorldRules.DOG_TYPE
                }
                val speed=when (type) {
                    WorldRules.CHICKEN_TYPE -> .65f
                    WorldRules.CAT_TYPE -> .8f
                    else -> 1.1f
                }
                add(Animal(2400L+index,type,CityRoutes.Route(listOf(a,b),speed,index*3.7)))
            }
        }
    }

    /** Keep avoidance in the world simulation so animals walk away from wheels. */
    class Simulation {
        private data class Position(var x: Float,var z: Float,var yaw: Float,var walking: Boolean=false)
        private val positions=mutableMapOf<Long,Position>()
        private var seconds=0.0

        fun update(time: Double,dt: Float,vehicles: List<CityCarriages.VehiclePose>,
                   players: List<CityPoint>? = null) {
            seconds=time
            for (animal in animals) {
                val (goal,yaw)=animal.route.sample(time)
                val old=positions[animal.id]
                if (players!=null && !CityInterest.near(goal.x,goal.z,players,CityInterest.ACTIVATE) &&
                    (old==null || !CityInterest.near(old.x,old.z,players,CityInterest.RELEASE))) {
                    positions.remove(animal.id)
                    continue
                }
                val p=positions.getOrPut(animal.id) { Position(goal.x,goal.z,yaw) }
                val danger=vehicles.minByOrNull { hypot(p.x-it.body.x,p.z-it.body.z) }
                    ?.takeIf { minOf(hypot(p.x-it.body.x,p.z-it.body.z),
                        hypot(p.x-it.horse.x,p.z-it.horse.z))<4.5f }
                val target=if (danger==null) goal else {
                    val angle=atan2(p.x-danger.body.x,p.z-danger.body.z)
                    (listOf(0f,.8f,-.8f,1.6f,-1.6f,3.14f)).asSequence().map {
                        CityPoint(p.x+sin(angle+it)*3f,p.z+cos(angle+it)*3f)
                    }.firstOrNull { CityRoutes.clearLine(CityPoint(p.x,p.z),it) }
                        ?: CityPoint(p.x,p.z)
                }
                val dx=target.x-p.x; val dz=target.z-p.z
                val d=hypot(dx,dz)
                val step=minOf(d,dt.coerceIn(0f,.2f)*if (danger!=null) 2.5f else 1.5f)
                val nx=if (d>.001f) p.x+dx/d*step else p.x
                val nz=if (d>.001f) p.z+dz/d*step else p.z
                p.walking=step>.001f && CityRoutes.clearLine(CityPoint(p.x,p.z),CityPoint(nx,nz))
                if (p.walking) { p.x=nx; p.z=nz; p.yaw=atan2(dx,dz) }
                else if (danger==null) p.yaw=yaw
            }
        }

        fun snapshots(): List<EntitySnapshot> = animals.map { animal ->
            val p=positions[animal.id]
            if (p==null) {
                val (point,yaw)=animal.route.sample(seconds)
                EntitySnapshot(animal.id,point.x,CityTerrain.walkingHeight(point.x,point.z),point.z,
                    yaw,animal.type,1,1,animalState=AnimalState.WALK)
            } else EntitySnapshot(animal.id,p.x,CityTerrain.walkingHeight(p.x,p.z),p.z,p.yaw,
                animal.type,1,1,animalState=if (p.walking) AnimalState.WALK else AnimalState.SIT)
        }
    }

    fun snapshots(seconds: Double): List<EntitySnapshot> = animals.map { animal ->
        val (p,yaw)=animal.route.sample(seconds)
        EntitySnapshot(animal.id,p.x,CityTerrain.walkingHeight(p.x,p.z),p.z,yaw,animal.type,
            1,1,animalState=AnimalState.WALK)
    }
}
