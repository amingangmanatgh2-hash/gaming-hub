import com.amin.racing3d.game.*
import com.amin.racing3d.input.InputState

/**
 * Headless crash test of the whole race simulation (World) on the JVM.
 * Drives EVERY car through every mode in three environments at upgrade level 0 and 5 for
 * 150 s with gas, periodic nitro and steering, then every car as the story rival.
 * Found the v2.3.2 "Jamshid crash" (every mythic car crashed on nitro/backfire).
 * usage: run.sh [carIds,comma-separated]
 */
fun main(args: Array<String>) {
    val cars = if (args.isNotEmpty()) args[0].split(",").map { it.toInt() } else (0 until GameData.cars.size).toList()
    var fails = 0; var runs = 0
    fun drive(car: Int, cfg: RaceConfig, upg: Int, label: String) {
        runs++
        val inp = InputState(); val w = World(inp)
        w.configureCar(car, 0, IntArray(GameData.NUM_UPG) { upg })
        try {
            w.startRace(cfg)
            inp.gas = true
            var t = 0f; var maxK = 0f
            while (t < 150f) {
                inp.nitro = (t % 6f) < 3f
                inp.left = (t % 9f) in 4f..4.6f; inp.right = (t % 11f) in 7f..7.5f
                inp.brake = (t % 13f) in 10f..10.4f
                w.update(1f / 60f); t += 1f / 60f
                maxK = maxOf(maxK, w.topSpeedKmh)
            }
            if (label.isNotEmpty()) println("ok $label top=${maxK.toInt()} km/h")
        } catch (e: Throwable) {
            fails++
            println("FAIL car=$car mode=${cfg.mode} env=${cfg.env} upg=$upg rival=${cfg.rivalCar}: $e")
            e.stackTrace.take(8).forEach { println("    at $it") }
        }
    }
    for (car in cars) for (mode in 0 until GameData.NUM_MODES) for (env in listOf(0, 2, 6)) for (upg in listOf(0, 5))
        drive(car, GameData.defaultConfig(mode, env, 0, 0), upg, if (upg == 5 && env == 0 && mode == 0) "car=$car" else "")
    // every car as the rival of a street race (story missions pick rival cars)
    for (car in cars) {
        val d = GameData.defaultConfig(GameData.MODE_STREET, 0, 2, 1)
        drive(0, RaceConfig(d.mode, d.env, d.tod, d.weather, 3000f, d.gold, d.silver, d.bronze, d.timeLimit, 3, 1.1f, car), 3, "")
    }
    // speed-trap calibration: full throttle, no steering, no traffic, 100 s
    for (car in cars) for (upg in listOf(0, 5)) {
        val inp = InputState(); val w = World(inp)
        w.configureCar(car, 0, IntArray(GameData.NUM_UPG) { upg })
        w.startRace(GameData.defaultConfig(GameData.MODE_SPEED_TRAP, 0, 0, 0))
        inp.gas = true; var t = 0f
        while (t < 110f && w.isRacing) { inp.nitro = (t % 6f) < 3f; for (tc in w.traffic) tc.active = false; w.update(1f / 60f); t += 1f / 60f }
        println("trap t=${t.toInt()} car=$car upg=$upg cams=${w.trapCount} best=${w.trapBestKmh} score=${w.score.toInt()} medal=${w.medal}")
        if (w.isRacing || w.trapCount < 5) { fails++; println("FAIL speed trap did not end or too few cameras") }
    }
    // coin-rush calibration: no traffic, steers toward the nearest coin ahead (a careful player)
    for (car in cars) for (upg in listOf(0, 5)) {
        val inp = InputState(); val w = World(inp)
        w.configureCar(car, 0, IntArray(GameData.NUM_UPG) { upg })
        w.startRace(GameData.defaultConfig(GameData.MODE_COIN_RUSH, 0, 0, 0))
        inp.gas = true; var t = 0f
        while (t < 400f && w.isRacing) {
            for (tc in w.traffic) tc.active = false
            var bx = w.px; var bs = Float.MAX_VALUE
            for (c in w.coins) if (c.active && c.s > w.ps + 1f && c.s < bs) { bs = c.s; bx = c.x }
            inp.left = bx < w.px - 0.35f; inp.right = bx > w.px + 0.35f
            w.update(1f / 60f); t += 1f / 60f
        }
        println("coinrush t=${t.toInt()} car=$car upg=$upg coins=${w.coinsCollected} medal=${w.medal} earned=${w.coinsEarned()}")
        if (w.isRacing) { fails++; println("FAIL coin rush never ends") }
    }
    // City Run (World level): the clock is set from the course, standing still runs out of time = fail,
    // and a story mission always gets the same course
    run {
        val inp = InputState(); val w = World(inp)
        w.configureCar(0, 0, IntArray(GameData.NUM_UPG) { 0 })
        w.startRace(GameData.defaultConfig(GameData.MODE_CITY_RUN, 0, 0, 0))
        val limit = w.cityRunLimit
        val okStart = w.city.runOn && w.city.runCount == 5 && limit > 60f && w.timeLeft == limit
        var t = 0f
        while (t < limit + 5f && w.isRacing) { w.update(1f / 60f); t += 1f / 60f }
        println("cityrun: limit=${limit.toInt()} s length=${w.city.runLength.toInt()} m, idle → over=${!w.isRacing} success=${w.success} medal=${w.medal}")
        if (!okStart || w.isRacing || w.success || w.medal != 0) { fails++; println("FAIL city run start/timeout") }
        val m0 = com.amin.racing3d.game.StoryData.missions[0].config
        val a = World(InputState()); a.configureCar(0, 0, IntArray(GameData.NUM_UPG)); a.startRace(m0)
        val b = World(InputState()); b.configureCar(0, 0, IntArray(GameData.NUM_UPG)); b.startRace(m0)
        val same = (0 until a.city.runCount * 5).all { a.city.runPts[it] == b.city.runPts[it] } && a.city.runCount == 4
        println("cityrun: story mission 0 course repeatable=$same (${a.city.runCount} checkpoints, ${a.city.runLength.toInt()} m)")
        if (!same) { fails++; println("FAIL story city course not repeatable") }
    }
    println("runs=$runs fails=$fails")
    if (fails > 0) System.exit(1)
}
