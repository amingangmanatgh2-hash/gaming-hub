// Headless check of the City Run checkpoints (CitySim): courses are built, a simple bot that follows
// the route arrow reaches every checkpoint, and the time each course takes (for the medal limits).
//   bash tools/local-kc/kc.sh && bash tools/cityrun-sim/run.sh
import com.amin.racing3d.game.City
import com.amin.racing3d.game.CitySim
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max

const val GameData_SEC_PER_KM = 105f   // keep in sync with GameData.defaultConfig(MODE_CITY_RUN).timeLimit
var fails = 0
fun check(name: String, ok: Boolean, info: String = "") { println((if (ok) "PASS " else "FAIL ") + name + if (info.isNotEmpty()) " — $info" else ""); if (!ok) fails++ }

/** heading-relative turn to the next route point (+ = right), like CityMapPainter.routeTurn */
fun turnTo(s: CitySim): Float {
    s.nav()
    var tx = s.navX; var tz = s.navZ
    if (s.routeLen > 0) {
        var k = 0
        while (k < s.routeLen - 1 && abs(City.nodeX(s.route[k]) - s.x) + abs(City.nodeZ(s.route[k]) - s.z) < 14f) k++
        val nx = City.nodeX(s.route[k]); val nz = City.nodeZ(s.route[k])
        val last = k == s.routeLen - 1 && abs(nx - s.x) + abs(nz - s.z) < 14f
        // the target is closer than the next junction: head straight for it
        if (!last && abs(tx - s.x) + abs(tz - s.z) > abs(nx - s.x) + abs(nz - s.z)) { tx = nx; tz = nz }
    }
    val want = atan2(-(tx - s.x), -(tz - s.z))
    var d = s.yaw - want
    while (d > Math.PI) d -= (2 * Math.PI).toFloat()
    while (d < -Math.PI) d += (2 * Math.PI).toFloat()
    return d
}

fun main() {
    val dt = 1f / 60f
    val perKm = ArrayList<Float>()
    var done = 0; var total = 0
    for (seed in 1L..24L) {
        val s = CitySim()
        s.maxV = 190f / 3.6f; s.accel = 7f; s.brakeDec = 8f * 1.85f; s.handling = 0.5f
        s.reset(City.lineCoord(City.AVENUE) + City.laneOffset(City.AVENUE, 0), City.lineCoord(7) - 24f, 0f)
        s.startRun(5, seed)
        total++
        var t = 0f; var stuck = 0f; var lastIdx = 0; var reverseT = 0f
        while (t < 600f && !s.runDone) {
            val turn = turnTo(s)
            var steer = (turn * 2.2f).coerceIn(-1f, 1f)
            // slow for corners, a careful but not timid driver (~70 km/h on straights)
            val wantV = if (abs(turn) > 1.2f) 4.5f else if (abs(turn) > 0.5f) 7f else if (abs(turn) > 0.2f) 12f else 19.5f
            var gas = if (s.speed < wantV) 1f else 0f
            var brake = if (s.speed > wantV + 3f) 1f else 0f
            if (s.runIndex != lastIdx) { lastIdx = s.runIndex; stuck = 0f }
            if (abs(s.speed) < 1f) stuck += dt else stuck = max(0f, stuck - dt)
            if (stuck > 3f) { reverseT = 1.6f; stuck = 0f }
            if (reverseT > 0f) { reverseT -= dt; gas = 0f; brake = 1f; steer = -steer }
            s.update(dt, steer, gas, brake, false, 1f, 1f, 0.5f, 1f)
            t += dt
        }
        if (s.runDone) { done++; perKm.add(t / (s.runLength / 1000f)) }
        println("seed=$seed length=${s.runLength.toInt()} m  reached=${s.runIndex}/${s.runCount}  time=%.1f s  %.0f s/km".format(t, t / (s.runLength / 1000f)))
    }
    val sorted = perKm.sorted()
    // the game's limit (World.cityRunLimit): this bot must at least finish every course in time
    val limitOk = perKm.all { it < GameData_SEC_PER_KM }
    check("the bot finishes inside the City Run time limit", done == total && limitOk)
    check("courses are completed by a simple route-following bot", done >= total * 0.85f, "$done/$total")
    if (sorted.isNotEmpty()) println("s/km: min=%.0f median=%.0f max=%.0f".format(sorted.first(), sorted[sorted.size / 2], sorted.last()))
    // courses are deterministic per seed (story missions are repeatable)
    // heading-aware routing: a car mid-street should be routed via the junction ahead unless the
    // target is clearly behind. 400 random spots on north-south streets, targets far away.
    run {
        val r = java.util.Random(5)
        var behind = 0; var uturnNeeded = 0
        val out = IntArray(64)
        for (k in 0 until 400) {
            val i = 1 + r.nextInt(City.N - 1); val j = r.nextInt(City.N)
            val x = City.lineCoord(i) + 3.5f; val z = City.lineCoord(j) + City.P * (0.3f + 0.4f * r.nextFloat())
            val north = r.nextBoolean(); val yaw = if (north) 0f else Math.PI.toFloat()   // yaw 0 = towards -z
            val tx = City.lineCoord(r.nextInt(City.N + 1)); val tz = City.lineCoord(r.nextInt(City.N + 1))
            val n = City.route(x, z, tx, tz, out, yaw)
            if (n == 0) continue
            val fz = if (north) -1f else 1f
            val ahead = (City.nodeZ(out[0]) - z) * fz > 0f
            // turning back can only be right when the target is behind the car
            val targetBehind = (tz - z) * fz < 0f
            if (!ahead) { behind++; if (!targetBehind) uturnNeeded++ }
        }
        check("heading-aware start: no U-turn when the target isn't behind", uturnNeeded == 0, "behind=$behind, wrong=$uturnNeeded of 400")
    }
    val a = CitySim(); a.reset(100f, 100f, 0f); a.startRun(4, 77L)
    val b = CitySim(); b.reset(100f, 100f, 0f); b.startRun(4, 77L)
    check("the same seed gives the same course", (0 until 20).all { a.runPts[it] == b.runPts[it] })
    check("checkpoints are spread out", (0 until 4).all { i -> (0 until i).all { k -> abs(a.runPts[i * 5 + 3] - a.runPts[k * 5 + 3]) + abs(a.runPts[i * 5 + 4] - a.runPts[k * 5 + 4]) >= 150f } })
    println(if (fails == 0) "cityrun-sim: all checks passed" else "cityrun-sim: $fails FAILED")
    if (fails > 0) System.exit(1)
}
