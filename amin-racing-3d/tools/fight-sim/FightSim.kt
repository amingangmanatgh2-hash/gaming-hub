// Headless check of the on-foot street fights in the open city (CitySim): thugs spawn, punches and
// kicks land, knockouts count, the player can be knocked down and recovers, thugs flee from a car.
//   bash tools/local-kc/kc.sh && bash tools/fight-sim/run.sh
import com.amin.racing3d.game.City
import com.amin.racing3d.game.CitySim
import kotlin.math.atan2
import kotlin.math.sqrt

var fails = 0
fun check(name: String, ok: Boolean, info: String = "") { println((if (ok) "PASS " else "FAIL ") + name + if (info.isNotEmpty()) " — $info" else ""); if (!ok) fails++ }

fun nearest(s: CitySim): CitySim.Goon? = s.goons.filter { it.active && it.state != CitySim.G_DOWN && it.state != CitySim.G_FLEE }
    .minByOrNull { (it.x - s.footX) * (it.x - s.footX) + (it.z - s.footZ) * (it.z - s.footZ) }

fun main() {
    val s = CitySim()
    val dt = 1f / 60f
    fun step(n: Int = 1, steer: Float = 0f, gas: Float = 0f) = repeat(n) { s.update(dt, steer, gas, 0f, false, 1f, 0.5f, 0.6f, 1f) }
    s.reset(City.lineCoord(City.AVENUE) + City.laneOffset(City.AVENUE, 0), City.lineCoord(7) - 24f, 0f)
    s.fightEnabled = true
    step(30)
    s.exitCar()
    check("player gets out of the car", s.onFoot)

    // 1) thugs show up
    var t = 0f
    while (t < 15f && s.goons.none { it.active }) { step(); t += dt }
    check("thugs arrive while walking", s.goons.any { it.active }, "after %.1f s, line=\"${s.line}\"".format(t))
    check("they announce themselves", s.alertSeq >= 1 && s.line.isNotEmpty())

    // 2) fight back: face the nearest thug, punch-punch-kick when close
    var kos = 0; t = 0f; var hits = 0; var nan = false
    val ko0 = s.koCount
    var seqPrev = s.punchSeq
    var k = 0
    while (t < 40f && s.koCount - ko0 < 1) {
        val g = nearest(s)
        if (g != null) {
            s.footYaw = atan2(-(g.x - s.footX), -(g.z - s.footZ))
            val d = sqrt((g.x - s.footX) * (g.x - s.footX) + (g.z - s.footZ) * (g.z - s.footZ))
            if (d < 1.3f && s.attackT <= 0f) { if (k % 3 == 2) s.kick() else s.punch(); k++ }
        }
        step(); t += dt
        if (s.punchSeq != seqPrev) { hits += s.punchSeq - seqPrev; seqPrev = s.punchSeq }
        if (s.footX.isNaN() || s.goons.any { it.active && (it.x.isNaN() || it.z.isNaN()) }) nan = true
    }
    kos = s.koCount - ko0
    check("punches and kicks land", hits >= 3, "$hits hits")
    check("a thug is knocked out", kos >= 1, "KOs=$kos in %.1f s, player hp %.0f".format(t, s.hp))
    check("no NaN positions", !nan)
    step(60 * 6)
    check("knocked-out thugs disappear", s.goons.none { it.active && it.state == CitySim.G_DOWN })

    // 3) stand still and take it: the player goes down, the thugs leave, the player gets up
    t = 0f
    while (t < 60f && s.downT <= 0f) { step(); t += dt }
    check("an undefended player is knocked down", s.downT > 0f, "after %.1f s".format(t))
    step(10)
    check("thugs walk away from a downed player", s.goons.all { !it.active || it.state == CitySim.G_FLEE || it.state == CitySim.G_DOWN })
    step(60 * 4)
    check("player stands up with health back", s.downT == 0f && s.hp >= 50f, "hp %.0f".format(s.hp))

    // 4) getting back in the car ends the fight
    t = 0f
    while (t < 40f && s.goons.none { it.active && it.state == CitySim.G_APPROACH }) { step(); t += dt }
    // walk back to the car and get in
    var tries = 0
    while (!s.nearCar() && tries < 60 * 30) {
        s.footYaw = atan2(-(s.x - s.footX), -(s.z - s.footZ)); step(gas = 1f); tries++
    }
    s.enterCar()
    check("player can get back in the car", !s.onFoot)
    step(60 * 8)
    check("thugs flee from the car and despawn", s.goons.none { it.active && it.state != CitySim.G_FLEE }, s.goons.filter { it.active }.joinToString { "state=${it.state}" })
    check("no new thugs while driving", run { step(60 * 40); s.goons.none { it.active } })

    // 5) robustness: from 60 spots all over the city, do thugs actually reach the player?
    //    (the emulator demo once had a thug stuck behind a building for the whole fight)
    run {
        val rng = java.util.Random(7)
        var reached = 0; var onScreen = 0; var spots = 0
        for (trial in 0 until 60) {
            val q = CitySim()
            fun st(n: Int) = repeat(n) { q.update(dt, 0f, 0f, 0f, false, 1f, 0.5f, 0.6f, 1f) }
            val line = 1 + rng.nextInt(9); val cross = 1 + rng.nextInt(9)
            q.reset(City.lineCoord(line) + City.laneOffset(line, 0), City.lineCoord(cross) - 14f - rng.nextFloat() * 40f, 0f)
            q.fightEnabled = true
            st(20); q.exitCar(); if (!q.onFoot) continue
            spots++
            q.debugGoons(); st(2)
            val g = q.goons.firstOrNull { it.active } ?: continue
            // spawned in front of the player (within ±60° of where they look)?
            val fx = -kotlin.math.sin(q.footYaw); val fz = -kotlin.math.cos(q.footYaw)
            val dx = g.x - q.footX; val dz = g.z - q.footZ
            if ((dx * fx + dz * fz) / sqrt(dx * dx + dz * dz) > 0.5f) onScreen++
            var tt = 0f
            while (tt < 12f && q.hp >= 100f) { st(1); tt += dt }
            if (q.hp < 100f) reached++
        }
        check("thugs reach the player from anywhere in the city", spots >= 40 && reached >= spots * 0.9f, "$reached/$spots reached in 12 s")
        check("thugs usually appear in front of the player", onScreen >= spots * 0.7f, "$onScreen/$spots in view")
    }

    println(if (fails == 0) "fight-sim: all checks passed" else "fight-sim: $fails FAILED")
    if (fails > 0) System.exit(1)
}
