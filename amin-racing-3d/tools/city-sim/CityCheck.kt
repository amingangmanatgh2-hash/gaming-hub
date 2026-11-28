// Deterministic checks for the v2.1 open-world city (layout, car handling, traffic, taxi loop).
// Runs on a plain JVM: see tools/city-sim/run.sh.
import com.amin.racing3d.game.City
import com.amin.racing3d.game.CitySim
import kotlin.math.abs
import kotlin.math.sqrt

var failures = 0
fun check(name: String, ok: Boolean, info: String) { println((if (ok) "PASS " else "FAIL ") + name + " — " + info); if (!ok) failures++ }

fun main() {
    // ---------------- layout
    var solids = 0; var props = 0
    val perDistrict = IntArray(11)
    for (b in City.blocks) { solids += b.solids.size; props += b.props.size; perDistrict[b.district]++ }
    println("city: ${City.N}x${City.N} blocks, ${City.SIZE} m, solids=$solids props=$props outer=${City.outerProps.size} pois=${City.pois.size}")
    println("districts: " + perDistrict.joinToString())
    check("all districts present", perDistrict.count { it > 0 } == 11, perDistrict.joinToString())
    // streets must be free of solids
    var blocked = 0
    val out = FloatArray(3)
    for (i in 0..City.N) for (k in 0..200) {
        val z = k / 200f * City.SIZE
        City.collide(City.lineCoord(i), z, 1.0f, out); if (out[2] > 0f) blocked++
        City.collide(z, City.lineCoord(i), 1.0f, out); if (out[2] > 0f) blocked++
    }
    check("street centrelines are drivable", blocked == 0, "$blocked blocked samples")

    // ---------------- handling
    val s = CitySim()
    s.maxV = 60f; s.accel = 9.5f; s.brakeDec = 15f; s.handling = 1f; s.driftK = 1f
    s.reset(City.lineCoord(5), City.lineCoord(9) - 20f, 0f)   // on the boulevard, heading north
    var t = 0f
    while (t < 6f) { s.update(1f / 60f, 0f, 1f, 0f, false, 1f, 0f, 0f, 1f); t += 1f / 60f }
    check("accelerates on the boulevard", s.speed > 25f, "speed after 6 s = %.1f m/s".format(s.speed))
    check("drives straight", abs(s.x - City.lineCoord(5)) < 0.5f, "lateral drift %.2f m".format(s.x - City.lineCoord(5)))
    // brake to a stop, then reverse
    t = 0f; while (t < 4f) { s.update(1f / 60f, 0f, 0f, 1f, false, 1f, 0f, 0f, 1f); t += 1f / 60f }
    check("brakes then reverses", s.speed < 0f && s.reversing, "speed %.2f reversing=${s.reversing}".format(s.speed))

    // turning circle at 12 m/s
    s.reset(City.SIZE / 2 + 3f, City.SIZE / 2 + 3f, 0f)
    s.vx = 0f; s.vz = -12f
    var yaw0 = s.yaw; var turned = 0f
    t = 0f
    while (t < 2f) { s.update(1f / 60f, 1f, 0.35f, 0f, false, 1f, 0f, 0f, 1f); t += 1f / 60f }
    turned = yaw0 - s.yaw
    val r = abs(s.speed) / abs(s.yawRate).coerceAtLeast(1e-3f)
    check("full lock turning radius is car-like", r in 7f..28f, "radius %.1f m at %.1f m/s, yaw rate %.2f".format(r, s.speed, s.yawRate))

    // handbrake drift: slip angle should build and recover
    s.reset(City.lineCoord(5), City.lineCoord(8), 0f)
    s.vz = -22f
    var maxSlip = 0f
    t = 0f
    while (t < 0.5f) { s.update(1f / 60f, 1f, 0.6f, 0f, true, 1f, 0f, 0f, 1f); maxSlip = maxOf(maxSlip, abs(s.slip)); t += 1f / 60f }
    while (t < 2.5f) { s.update(1f / 60f, -0.2f, 0.8f, 0f, false, 1f, 0f, 0f, 1f); maxSlip = maxOf(maxSlip, abs(s.slip)); t += 1f / 60f }
    check("handbrake kicks the rear out", Math.toDegrees(maxSlip.toDouble()) > 15.0, "max slip %.1f°".format(Math.toDegrees(maxSlip.toDouble())))
    while (t < 5f) { s.update(1f / 60f, 0f, 0.5f, 0f, false, 1f, 0f, 0f, 1f); t += 1f / 60f }
    check("drift recovers when straightened", abs(Math.toDegrees(s.slip.toDouble())) < 6.0 && !s.drifting, "slip %.1f° drifting=${s.drifting}".format(Math.toDegrees(s.slip.toDouble())))

    // wall: drive into a block, must not pass through
    s.reset(City.blocks[44].cx, City.blocks[44].z0 - 6f, 3.1416f)   // heading south into block (4,4)
    t = 0f
    while (t < 5f) { s.update(1f / 60f, 0f, 1f, 0f, false, 1f, 0f, 0f, 1f); t += 1f / 60f }
    val inside = City.blocks[44].solids.any { q -> s.x > q[0] + 0.2f && s.x < q[2] - 0.2f && s.z > q[1] + 0.2f && s.z < q[3] - 0.2f }
    check("buildings are solid", !inside, "pos (%.1f, %.1f) contact=%.1f hits=${s.hitSeq}".format(s.x, s.z, s.contact))

    // ---------------- traffic + peds + taxi over 4 simulated minutes
    s.reset(City.lineCoord(4) + 3f, City.lineCoord(4) + 30f, 0f)
    s.taxiEnabled = true; s.taxiReset(); s.fareMul = 1.5f
    var offers = 0; var lastState = -1
    var movingSamples = 0; var samples = 0; var maxActive = 0; var nan = false
    val stuckT = FloatArray(s.cars.size)
    var longStuck = 0
    t = 0f
    val dt = 1f / 30f
    var accepted = false
    while (t < 240f) {
        s.update(dt, 0f, 0f, 1f, false, 1f, 1f, 1f, 1f)
        if (s.taxiState == CitySim.TAXI_OFFER && !accepted) { offers++; s.acceptOffer(); accepted = true }
        var active = 0
        for ((k, c) in s.cars.withIndex()) {
            if (!c.active) { stuckT[k] = 0f; continue }
            active++
            if (c.x.isNaN() || c.z.isNaN()) nan = true
            samples++; if (c.speed > 2f) movingSamples++
            stuckT[k] = if (c.speed < 0.3f) stuckT[k] + dt else 0f
            if (stuckT[k] > 45f) { longStuck++; stuckT[k] = -1e9f }
        }
        maxActive = maxOf(maxActive, active)
        lastState = s.taxiState
        t += dt
    }
    val pedCount = s.peds.count { it.active }
    check("traffic spawns around the player", maxActive >= 20, "max active $maxActive")
    check("traffic keeps moving", movingSamples.toFloat() / samples > 0.45f, "%.0f%% of samples moving".format(100f * movingSamples / samples))
    check("no gridlock", longStuck <= 2, "$longStuck cars stopped > 45 s")
    check("no NaN positions", !nan, "")
    check("pedestrians spawn", pedCount >= 10, "$pedCount active")
    check("taxi offers arrive", offers >= 1, "offers=$offers state=$lastState pickup route ${s.routeLen} nodes, ${"%.0f".format(s.routeDist)} m")
    if (failures == 0) println("ALL PASSED") else { println("$failures FAILED"); System.exit(1) }
}
