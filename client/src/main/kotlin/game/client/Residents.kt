package game.client

import game.shared.*
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.*
import kotlin.math.*

internal class Residents {
    var cityWorld = false
    private fun ground(x: Float,z: Float) =
        if (cityWorld) CityTerrain.walkingHeight(x,z) else Terrain.walkingHeight(x,z)
    private data class Stop(val time: Int, val x: Float, val z: Float)
    // Mirror the route across the avenue. Repeated points are stops for conversation or errands.
    private val route = listOf(
        Stop(0,7f,30f), Stop(4,7f,35f), Stop(9,0.8f,35f), Stop(17,0.8f,35f),
        Stop(23,0.8f,43f), Stop(27,0.8f,48f), Stop(31,0.8f,48f),
        Stop(39,4f,38f), Stop(43,9f,38f), Stop(48,9f,44f), Stop(54,9f,44f),
        Stop(61,9f,35f), Stop(63,7f,35f), Stop(67,7f,30f), Stop(72,7f,30f)
    )
    class Citizen(val name: String, val lines: List<String>) {
        var guard = false
        val pos = Vector3f()
        var yaw = 0f
        var walking = false
        var fleeing = false
        internal var civilianInitialized = false
        internal var returningToRoute = false
        internal var fleeUntil = 0.0
        internal val threat = Vector3f()
        internal val navigation = CreepNavigation()
        var receivedPosition = false
        internal val guardTarget = Vector3f()
        internal val lastGuardPosition = Vector3f()
        internal var movingUntil = 0.0
        internal var stridePhase = 0f
        internal var fullDetail = false
        var weapon = Weapon.HOLSTERED
        var previousWeapon = Weapon.HOLSTERED
        var weaponChangedAt = 0.0
        var attackProgress = -1f
        var attackObservedAt = 0.0
        var speaking: String? = null
        var alarmUntil = 0.0
        var alarmText = ""
        internal val steps = StepCadence()
        private var next = 0
        fun reply() = "$name — " + lines[next++ % lines.size]
    }
    private val basePeople = listOf(
        Citizen("Илья, звонарь", listOf("Колокол сняли за долги.", "А к утру он снова звонит.")),
        Citizen("Фёдор, писарь", listOf("Я веду список воскресших.", "Вчера нашёл там свою подпись.")),
        Citizen("Марк, аптекарь", listOf("Лавка под бордовой вывеской.", "Спросите, почём нынче забвение.")),
        Citizen("Лев, посыльный", listOf("Несу письмо в лабораторию.", "Печать тёплая. Оно дышит.")),
        Citizen("Пётр, сторож", listOf("Не стойте под шпилем.", "С него каплет воск. Даже зимой.")),
        Citizen("Савва, печатник", listOf("Печатаю отпущения оптом.", "Беднякам полагается полгреха.")),
        Citizen("Андрей, городской стражник", listOf("Порядок на улице — забота канцелярии.")).apply { guard = true },
        Citizen("Михаил, городской стражник", listOf("Держите оружие в ножнах.")).apply { guard = true }
    )
    private val cityPeople by lazy {
        basePeople.take(6) + List(CityPopulation.COUNT-6) { i ->
            Citizen("Горожанин ${i+7}", listOf("Доброго дня.", "У каждого своя служба."))
        } + basePeople.drop(6) + List(CityRoutes.guards.size-2) {
            Citizen("Городской стражник", listOf("Порядок на улице — забота канцелярии.")).apply { guard=true }
        }
    }
    val people get() = if (cityWorld) cityPeople else basePeople
    private val guardIndex get() = if (cityWorld) CityPopulation.COUNT else 6
    private val civilianId get() = if (cityWorld) CityPopulation.FIRST_ID else 2200L
    private var lastWeaponAlarm = Double.NEGATIVE_INFINITY
    private var serverGuards = false
    private var serverCivilians = false
    internal var lastDrawn = 0
        private set
    private val civilianIndices=linkedSetOf<Int>()
    private val guardIndices=linkedSetOf<Int>()
    internal fun actorIndices(): Iterable<Int> =
        if (cityWorld && serverCivilians && serverGuards) sequence {
            yieldAll(civilianIndices)
            yieldAll(guardIndices)
        }.asIterable()
        else people.indices
    fun clearSnapshots() {
        serverGuards = false
        serverCivilians = false
        civilianIndices.clear()
        guardIndices.clear()
        previousUpdate = null
        people.forEach {
            it.receivedPosition = false
            it.civilianInitialized = false
            it.returningToRoute = false
            it.fleeUntil = 0.0
            it.navigation.reset()
        }
    }
    fun applyCivilians(saved: List<EntitySnapshot>) {
        serverCivilians = true
        val next=saved.asSequence().map { (it.id-civilianId).toInt() }
            .filter { people.getOrNull(it)?.guard==false }.toSet()
        civilianIndices.filter { it !in next }.forEach { people[it].receivedPosition=false }
        civilianIndices.retainAll(next)
        saved.forEach { state ->
            val index=(state.id-civilianId).toInt()
            people.getOrNull(index)?.takeIf { !it.guard }?.let { p ->
                civilianIndices.add(index)
                if (!p.receivedPosition) p.pos.set(state.x,state.y,state.z)
                p.receivedPosition = true
                p.guardTarget.set(state.x,state.y,state.z)
                p.yaw = Math.toDegrees(state.yaw.toDouble()).toFloat()
                p.walking = state.hp != 0
                p.fleeing = state.windup
                p.speaking = when (state.maxHp) {
                    1 -> if (p.fleeing) "Уберите оружие!" else null
                    2 -> if (p.fleeing) "Выстрел! Берегитесь!" else null
                    3 -> gossip.getOrNull((state.id - civilianId).toInt()/2)?.first
                    4 -> gossip.getOrNull((state.id - civilianId).toInt()/2)?.second
                    else -> null
                }
            }
        }
    }
    fun applyGuards(guards: List<EntitySnapshot>, seconds: Double = System.currentTimeMillis()/1000.0) {
        serverGuards = true
        val firstId = if (cityWorld) 2300L else 2100L
        val next=guards.asSequence().map { guardIndex+(it.id-firstId).toInt() }
            .filter { people.getOrNull(it)?.guard==true }.toSet()
        guardIndices.filter { it !in next }.forEach { people[it].receivedPosition=false }
        guardIndices.retainAll(next)
        guards.forEach { saved ->
            val index=guardIndex+(saved.id-firstId).toInt()
            people.getOrNull(index)?.takeIf { it.guard }?.let {
                guardIndices.add(index)
                if (!it.receivedPosition) {
                    it.pos.set(saved.x,saved.y,saved.z)
                } else if (it.lastGuardPosition.distanceSquared(saved.x,saved.y,saved.z) > 0.000001f) {
                    it.movingUntil = seconds + 0.16
                }
                it.receivedPosition = true
                it.lastGuardPosition.set(saved.x,saved.y,saved.z)
                it.guardTarget.set(saved.x,saved.y,saved.z)
                it.yaw = Math.toDegrees(saved.yaw.toDouble()).toFloat()
                it.attackProgress = saved.attackProgress
                it.attackObservedAt = System.currentTimeMillis()/1000.0
                if (it.weapon != saved.weapon) {
                    it.previousWeapon = it.weapon
                    it.weapon = saved.weapon
                    it.weaponChangedAt = System.currentTimeMillis()/1000.0
                }
                if (saved.windup && saved.hp > 0) {
                    it.alarmUntil = System.currentTimeMillis()/1000.0 + 1.0
                    it.alarmText = if (saved.hp >= 3) "Сдавайтесь! Взаимодействуйте со стражником."
                        else "Предупреждение ${saved.hp}/3: уберите оружие!"
                }
            }
        }
    }
    fun reactToWeapon(seconds: Double, player: Vector3f, armed: Boolean) {
        if (!armed || seconds - lastWeaponAlarm < 15.0) return
        val witnesses = actorIndices().asSequence().map { people[it] }
            .filter { visible(it) && it.pos.distanceSquared(player) < 36f }.toList()
        if (witnesses.isEmpty()) return
        lastWeaponAlarm = seconds
        witnesses.forEach { it.alarmUntil = seconds + 4.0; it.alarmText = if (it.guard) "По приказу канцелярии, уберите оружие!" else "Уберите оружие!" }
    }
    fun reactToShot(seconds: Double, x: Float, y: Float, z: Float) {
        actorIndices().asSequence().map { people[it] }
            .filter { visible(it) && it.pos.distanceSquared(x,y,z) < 144f }.forEach {
            it.alarmUntil = seconds + 5.0
            it.alarmText = if (it.guard) "Выстрел! Прекратить стрельбу!" else "Выстрел! Берегитесь!"
            if (!it.guard && !serverCivilians && it.civilianInitialized) {
                it.threat.set(x,y,z)
                it.fleeUntil = seconds + 5.0
                it.returningToRoute = true
            }
        }
    }
    private val gossip = listOf(
        "Ты тоже слышал звон?" to "Тише. В башне пусто.",
        "Опять подорожали свечи?" to "Теперь и тени платят за свет.",
        "Видел вчерашний указ?" to "Да. Сны теперь сдают под расписку."
    )
    private var previousUpdate: Double? = null

    private fun approachSnapshot(p: Citizen, dt: Float) {
        val fraction = 1f - exp(-14f * dt)
        if (cityWorld) {
            val (x,z) = interpolateCityActor(p.pos.x,p.pos.z,p.guardTarget.x,p.guardTarget.z,fraction)
            p.pos.x = x; p.pos.z = z
            p.pos.y += (p.guardTarget.y-p.pos.y)*fraction
        } else {
            p.pos.x += (p.guardTarget.x - p.pos.x) * fraction
            p.pos.z += (p.guardTarget.z - p.pos.z) * fraction
            p.pos.y = ground(p.pos.x,p.pos.z)
        }
    }

    fun update(seconds: Double, listener: Vector3f? = null, armedPlayers: List<Vector3f> = emptyList()) {
        val dt = previousUpdate?.let { (seconds - it).toFloat().coerceIn(0f, 0.1f) } ?: 0f
        previousUpdate = seconds
        for (i in actorIndices()) {
            val p=people[i]
            if (cityWorld && !visible(p)) continue
            if (p.guard) {
                if (serverGuards) {
                    val beforeX = p.pos.x
                    val beforeZ = p.pos.z
                    approachSnapshot(p,dt)
                    if (p.pos.distanceSquared(p.guardTarget.x,p.pos.y,p.guardTarget.z) < 0.000025f) {
                        p.pos.x = p.guardTarget.x
                        p.pos.z = p.guardTarget.z
                    }
                    if (!cityWorld) p.pos.y = ground(p.pos.x,p.pos.z)
                    p.walking = seconds < p.movingUntil
                    if (p.walking) p.stridePhase += hypot(p.pos.x-beforeX,p.pos.z-beforeZ) * 6f
                    p.speaking = if (seconds < p.alarmUntil) p.alarmText else null
                    continue
                }
                val phase = ((seconds + (i-6)*34) % 68).toFloat()
                val progress = if (phase < 34f) phase/34f else (68f-phase)/34f
                val x = if (i == 6) -4f else 4f
                val z = 23f+progress*25f
                p.pos.set(x,Terrain.walkingHeight(x,z),z)
                p.yaw = if (phase < 34f) 0f else 180f
                p.walking = true
                p.stridePhase += dt * 8f
                p.speaking = if (seconds < p.alarmUntil) p.alarmText else null
                continue
            }
            if (serverCivilians) {
                val beforeX = p.pos.x; val beforeZ = p.pos.z
                approachSnapshot(p,dt)
                if (p.walking) p.stridePhase += hypot(p.pos.x-beforeX,p.pos.z-beforeZ)*6f
                continue
            }
            val side = if (i%2 == 0) -1f else 1f
            val t = ((seconds + i/2*24) % 72).toFloat().coerceAtMost(71.99999f)
            val k = route.indexOfFirst { it.time > t }
            val a = route[k-1]
            val b = route[k]
            val fraction = (t-a.time)/(b.time-a.time)
            val dx = side*(b.x-a.x)
            val dz = b.z-a.z
            val x = side*a.x+fraction*dx
            val z = a.z+fraction*dz
            if (!p.civilianInitialized) {
                p.pos.set(x, Terrain.walkingHeight(x,z), z)
                p.civilianInitialized = true
            }
            val armed = armedPlayers.filter { p.pos.distanceSquared(it) < 64f }
                .minByOrNull { p.pos.distanceSquared(it) }
            if (armed != null) {
                if (seconds >= p.fleeUntil) {
                    p.alarmText = "Уберите оружие!"
                    p.alarmUntil = seconds + 4.0
                }
                p.threat.set(armed)
                p.fleeUntil = maxOf(p.fleeUntil, seconds + 3.0)
                p.returningToRoute = true
            }
            if (seconds < p.fleeUntil) {
                p.fleeing = true
                val dxAway = p.pos.x - p.threat.x
                val dzAway = p.pos.z - p.threat.z
                val length = hypot(dxAway,dzAway)
                if (length < 12f && dt > 0f) {
                    val heading = if (length > 0.001f) atan2(dxAway,dzAway) else i * 1.1f
                    val step = dt * 3.5f
                    val candidate = listOf(0f, 0.55f, -0.55f, 1.1f, -1.1f, 1.57f, -1.57f)
                        .map { angle -> p.pos.x + sin(heading+angle)*step to p.pos.z + cos(heading+angle)*step }
                        .firstOrNull { (nx,nz) -> p.navigation.canReach(p.pos.x,p.pos.z,nx,nz) }
                    if (candidate != null) {
                        val (nx,nz) = candidate
                        p.yaw = Math.toDegrees(atan2(nx-p.pos.x,nz-p.pos.z).toDouble()).toFloat()
                        p.pos.set(nx,Terrain.walkingHeight(nx,nz),nz)
                        p.walking = true
                        p.stridePhase += step * 6f
                    } else p.walking = false
                } else p.walking = false
                p.speaking = if (seconds < p.alarmUntil) p.alarmText else null
                continue
            }
            p.fleeing = false
            if (p.returningToRoute) {
                val distance = hypot(x-p.pos.x,z-p.pos.z)
                if (distance > 0.15f) {
                    val (nx,nz) = p.navigation.step(p.pos.x,p.pos.z,x,z,dt*2.5f)
                    val moved = hypot(nx-p.pos.x,nz-p.pos.z)
                    p.walking = moved > 0.0001f
                    if (p.walking) p.yaw = Math.toDegrees(atan2(nx-p.pos.x,nz-p.pos.z).toDouble()).toFloat()
                    p.pos.set(nx,Terrain.walkingHeight(nx,nz),nz)
                    p.stridePhase += moved*6f
                    p.speaking = if (seconds < p.alarmUntil) p.alarmText else null
                    continue
                }
                p.returningToRoute = false
                p.navigation.reset()
            }
            p.pos.set(x,Terrain.walkingHeight(x,z),z)
            p.walking = dx != 0f || dz != 0f
            p.yaw = when {
                p.walking -> Math.toDegrees(atan2(dx,dz).toDouble()).toFloat()
                a.time == 9 -> -90f*side
                else -> 0f
            }
            p.speaking = when {
                seconds < p.alarmUntil -> p.alarmText
                a.time != 9 -> null
                t < 13 && side < 0 -> gossip[i/2].first
                t >= 13 && side > 0 -> gossip[i/2].second
                else -> null
            }
        }
    }

    private fun visible(p: Citizen) = if (p.guard) !serverGuards || p.receivedPosition
        else !serverCivilians || p.receivedPosition

    fun nearest(eye: Vector3f, cityWorld: Boolean = false) = actorIndices().asSequence()
        .map { people[it] }.filter(::visible).minByOrNull { it.pos.distanceSquared(eye) }
        ?.takeIf { it.pos.distanceSquared(eye) < 5f && (1..5).none { step ->
            val f = step/6f
            val x = eye.x+(it.pos.x-eye.x)*f
            val z = eye.z+(it.pos.z-eye.z)*f
            if (cityWorld) !CityBuildings.canStand(x,z,0f) else WorldCollision.blocked(x,0f,z)
        } }

    fun draw(time: Float, drawCivilians: Boolean = true, view: org.joml.Matrix4f? = null,
             eye: Vector3f? = null, loaded: (Float,Float)->Boolean = { _,_ -> true }) {
        lastDrawn=0
        for (i in actorIndices()) {
            val p=people[i]
            if (!visible(p)) continue
            val distanceSquared=eye?.distanceSquared(p.pos) ?: 0f
            val range=CityActorDetail.range(RenderQuality.current)
            if (cityWorld && (distanceSquared>range.far*range.far || !loaded(p.pos.x,p.pos.z))) continue
            p.fullDetail=CityActorDetail.full(p.fullDetail, sqrt(distanceSquared),range.full)
            if (view!=null && !view.testSphere(p.pos.x,p.pos.y+1f,p.pos.z,1.65f)) continue
            if (!p.guard && !drawCivilians) continue
            lastDrawn++
            glPushMatrix()
            glTranslatef(p.pos.x,p.pos.y,p.pos.z)
            glRotatef(p.yaw,0f,1f,0f)
            if (p.guard && cityWorld && !p.fullDetail) {
                CityCrowdModels.draw(cityGuardModel, 6, p.walking, false, p.stridePhase, true)
            } else if (p.guard) drawGuard(p,time,cityWorld) else drawPerson(i,p.walking,time,p.fleeing,p.stridePhase,
                cityWorld, !p.fullDetail)
            glPopMatrix()
        }
    }

    companion object {
        private val models = List(6) { i ->
            SkeletalModel().apply {
                investigatorEnabled = false
                if (i%2 == 0) wardrobe = wardrobe.select(Outfit.STEALTH)
                if (i%3 == 1) wardrobe = wardrobe.toggle(WearSlot.HEAD)
                if (i%3 != 2) wardrobe = wardrobe.toggle(WearSlot.SHOULDERS)
            }
        }
        private val cityModels = List(6) { i ->
            SkeletalModel().apply {
                investigatorEnabled=false
                if (i%3==1) wardrobe=wardrobe.toggle(WearSlot.HEAD)
                if (i%3!=0) wardrobe=wardrobe.toggle(WearSlot.SHOULDERS)
                if (i%3==2) wardrobe=wardrobe.toggle(WearSlot.CHEST)
            }
        }
        private val cityGuardModel = SkeletalModel().apply {
            investigatorEnabled = false
            wardrobe = wardrobe.select(Outfit.DAILY)
        }
        private val legacyGuardModel = SkeletalModel().apply {
            wardrobe = wardrobe.select(Outfit.DAILY)
            investigatorResource = "/meshes/hero_investigator.glb"
        }
        private fun drawGuard(guard: Citizen, time: Float, city: Boolean) {
            val guardModel = if (city) cityGuardModel else legacyGuardModel
            SkeletalAnimator.animate(guardModel,if (guard.walking) SkeletalAnimator.State.WALK else SkeletalAnimator.State.IDLE,if (guard.walking) guard.stridePhase else time*2f,0f)
            val elapsed = (System.currentTimeMillis()/1000.0 - guard.weaponChangedAt).toFloat()
            val progress = (elapsed / Flintlock.DRAW_SECONDS).coerceIn(0f, 1f)
            val visible = if (guard.weapon == Weapon.HOLSTERED && progress < 1f) guard.previousWeapon else guard.weapon
            if (visible == Weapon.SWORD) {
                val attack = if (guard.attackProgress >= 0f)
                    (guard.attackProgress + ((System.currentTimeMillis()/1000.0 - guard.attackObservedAt) / 0.5).toFloat()).coerceIn(0f, 1f)
                else 0f
                SkeletalAnimator.attack(guardModel, attack)
                SkeletalAnimator.readyWeapon(guardModel, visible, if (guard.weapon == Weapon.HOLSTERED) 1f-progress else progress, false, 0f)
                SkeletalAnimator.draw(guardModel, SwordModel::draw)
            } else SkeletalAnimator.draw(guardModel)
        }

        private val walks = mutableMapOf<Int, Walk>()
        private class Walk(var last:Float, var phase:Float=0f, var strength:Float=0f) {
            fun sample(now:Float,moving:Boolean,running:Boolean):Float {
                val dt=(now-last).coerceIn(0f,.1f)
                last=now
                val target=if(!moving) 0f else if(running) 1.45f else 1f
                strength+=(target-strength)*(1f-kotlin.math.exp(-dt*12f))
                phase+=dt*(7f+maxOf(0f,strength-1f)*12f)
                return strength
            }
        }

        fun drawPerson(i: Int, moving: Boolean = false, time: Float = 0f, fleeing: Boolean = false,
                       stride: Float = 0f, city: Boolean = false, distant: Boolean = false) {
            val choices=if (city) cityModels else models
            val model = choices[i % choices.size]
            if (city) {
                glPushMatrix()
                glScalef(1f,.93f+.024f*(i%6),1f)
                try {
                    CityCrowdModels.draw(model,i%choices.size,moving,fleeing,
                        if (moving) stride else time*2f+i,distant)
                } finally { glPopMatrix() }
                return
            }
            val state = if (moving && fleeing) SkeletalAnimator.State.SPRINT else if (moving) SkeletalAnimator.State.WALK else SkeletalAnimator.State.IDLE
            SkeletalAnimator.animate(model,state,if (fleeing && moving) stride else time*(if (moving) 8f else 2f)+i,0f)
            model.head.animRot.x += 0.17f
            glPushMatrix()
            glScalef(1f,.93f+.024f*(i%6),1f)
            try {
                model.draw()
            } finally { glPopMatrix() }
        }
    }
}

/** Snap across a corner or a distant correction to the authoritative position.
 * Rendering must never run the simulation's A* search on the GL thread. */
internal fun interpolateCityActor(x: Float, z: Float, tx: Float, tz: Float, fraction: Float): Pair<Float,Float> {
    val dx=tx-x
    val dz=tz-z
    val distanceSquared=dx*dx+dz*dz
    if (distanceSquared<.000001f) return x to z
    // Normal snapshot steps are short. Avoid geometry queries on every rendered frame.
    if (distanceSquared<=.25f) {
        val f=fraction.coerceIn(0f,1f)
        return (x+dx*f) to (z+dz*f)
    }
    if (!CityBuildings.canStand(tx,tz)) return x to z
    if (distanceSquared>16f || (distanceSquared>.25f &&
        !CityRoutes.clearLine(CityPoint(x,z),CityPoint(tx,tz)))) return tx to tz
    return (x+dx*fraction.coerceIn(0f,1f)) to (z+dz*fraction.coerceIn(0f,1f))
}
