package com.amin.racing3d.game

import com.amin.racing3d.R

/** Playable car definition. Speeds are in km/h, accelerations in m/s². */
class CarSpec(
    val id: Int,
    val nameRes: Int,
    val price: Int,
    val topSpeed: Float,
    val accel: Float,
    val handling: Float,
    val brake: Float,
    val nitroPower: Float,
    val length: Float,
    val width: Float,
    val wheelRadius: Float,
    val upgradeCostFactor: Float,
    val paints: IntArray,
    /** vehicle class label (hypercar, classic, sedan, …) */
    val catRes: Int = 0,
    /** kerb weight in kg: weight transfer, suspension stiffness, contact behaviour */
    val massKg: Int = 1500,
    /** tyre grip multiplier (lateral response, braking on low-grip surfaces) */
    val grip: Float = 1f,
    /** how easily the rear steps out (drift angle gain) */
    val drift: Float = 1f,
    /** off-road capable: loses less grip on snow / wet surfaces */
    val allTerrain: Boolean = false,
    /** 1..15 for the mythic cars (gift codes only), 0 for regular cars */
    val mythicLevel: Int = 0
)

class TrafficSpec(
    val id: Int,
    val length: Float,
    val width: Float,
    val height: Float,
    val wheelRadius: Float,
    val minSpeed: Float,
    val maxSpeed: Float,
    val weight: Int
)

/** Everything that defines one run: mode, place, time of day, weather and the mode objective. */
class RaceConfig(
    val mode: Int,
    val env: Int,
    val tod: Int,
    val weather: Int,
    /** finish distance (m) for street / time trial, required escapes for police, 0 = none */
    val goal: Float = 0f,
    /** medal thresholds: seconds for time trial (lower is better), points / counts otherwise */
    val gold: Float = 0f,
    val silver: Float = 0f,
    val bronze: Float = 0f,
    /** time limit in seconds (drift, traffic challenge), 0 = none */
    val timeLimit: Float = 0f,
    val rivals: Int = 3,
    val rivalSkill: Float = 1f,
    /** car of the lead rival (story), -1 = random */
    val rivalCar: Int = -1,
    /** story mission index, -1 for quick play */
    val missionId: Int = -1
)

class EnvSpec(
    val id: Int,
    val nameRes: Int,
    val price: Int,
    val grip: Float,
    val fogMul: Float
)

object GameData {
    const val CAR_SPORTS = 0
    const val CAR_MUSCLE = 1
    const val CAR_SUV = 2
    const val CAR_SUPER = 3
    const val CAR_CLASSIC = 4
    const val CAR_SEDAN = 5
    const val CAR_PICKUP = 6
    const val CAR_OFFROAD = 7
    const val CAR_POLICE = 8
    const val CAR_RACE = 9
    const val CAR_HATCH = 10
    const val CAR_EV = 11
    const val CAR_TAXI = 12
    const val CAR_DRIFT = 13
    /** regular (buyable) cars are ids 0 until NUM_REGULAR; mythic level N is car id MYTHIC_BASE + N - 1 */
    const val NUM_REGULAR = 14
    const val MYTHIC_BASE = 14
    const val NUM_MYTHIC = 15
    fun mythicCarId(level: Int) = MYTHIC_BASE + level.coerceIn(1, NUM_MYTHIC) - 1
    fun isMythic(car: Int) = car >= MYTHIC_BASE && car < MYTHIC_BASE + NUM_MYTHIC
    // build 7: Iranian street cars, appended after the mythic block so every old save id stays valid
    const val CAR_IR_206 = 29
    const val CAR_IR_PRIDE = 30
    const val CAR_IR_PEYKAN = 31
    const val CAR_IR_SAMAND = 32
    const val CAR_IR_PARS = 33
    const val CAR_IR_ZAMYAD = 34
    const val IRANIAN_BASE = 29
    const val NUM_IRANIAN = 6
    fun isIranian(car: Int) = car >= IRANIAN_BASE && car < IRANIAN_BASE + NUM_IRANIAN
    /** cars sold in the dealership (regular + Iranian), in garage order */
    val BUYABLE: IntArray = IntArray(NUM_REGULAR + NUM_IRANIAN) { if (it < NUM_IRANIAN) IRANIAN_BASE + it else it - NUM_IRANIAN }
    fun isBuyable(car: Int) = car in 0 until NUM_REGULAR || isIranian(car)
    /** mythic levels whose model has a factory wing (keep in sync with render/MythicModels) */
    private val MYTHIC_WING = booleanArrayOf(true, false, true, false, true, false, true, true, false, true, false, false, true, true, true)

    const val TR_SEDAN = 0
    const val TR_TAXI = 1
    const val TR_VAN = 2
    const val TR_TRUCK = 3
    const val TR_BUS = 4

    const val ENV_CITY = 0
    const val ENV_DESERT = 1
    const val ENV_SNOW = 2
    const val ENV_FOREST = 3
    const val ENV_COAST = 4
    const val ENV_INDUSTRIAL = 5
    const val ENV_MOUNTAIN = 6

    const val MODE_ENDLESS = 0
    const val MODE_TWO_WAY = 1
    const val MODE_TIME_ATTACK = 2
    const val MODE_STREET = 3
    const val MODE_DRIFT = 4
    const val MODE_TIME_TRIAL = 5
    const val MODE_POLICE = 6
    const val MODE_CHALLENGE = 7
    const val MODE_FREE = 8
    /** v2.1: taxi career in the open city (its own activity, separate from Free Roam) */
    const val MODE_TAXI = 9
    /** build 7: speed cameras on the highway score the speed you pass them at */
    const val MODE_SPEED_TRAP = 10
    /** build 7: dense coin rows; every coin buys time on a clock that keeps speeding up */
    const val MODE_COIN_RUSH = 11
    /** build 8: checkpoints across the open city against the clock (also the city story missions) */
    const val MODE_CITY_RUN = 12
    const val NUM_MODES = 13
    /** Free Roam and Taxi take place in the open-world city */
    fun isOpenWorld(mode: Int) = mode == MODE_FREE || mode == MODE_TAXI || mode == MODE_CITY_RUN

    const val W_CLEAR = 0
    const val W_LIGHT_RAIN = 1
    const val W_HEAVY_RAIN = 2
    const val W_SNOW = 3
    const val W_FOG = 4
    const val W_STORM = 5
    /** per weather: rain intensity, snowfall, target road wetness, cloud cover, fog multiplier */
    val W_RAIN = floatArrayOf(0f, 0.4f, 1f, 0f, 0f, 1f)
    val W_SNOWFALL = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f)
    val W_WET = floatArrayOf(0f, 0.75f, 1f, 0.3f, 0.15f, 1f)
    val W_CLOUD = floatArrayOf(0f, 0.55f, 0.85f, 0.6f, 0.45f, 1f)
    val W_FOGMUL = floatArrayOf(1f, 1.6f, 2.5f, 2.1f, 4.4f, 2.9f)

    const val TOD_DAY = 0
    const val TOD_SUNSET = 1
    const val TOD_NIGHT = 2
    const val TOD_CYCLE = 3

    const val UPG_SPEED = 0
    const val UPG_HANDLING = 1
    const val UPG_BRAKES = 2
    const val UPG_NITRO = 3
    // v1.0.0 build 4: four more categories (new save keys upg_<car>_4..7; old 0..3 are unchanged)
    const val UPG_ENGINE = 4
    const val UPG_ACCEL = 5
    const val UPG_SUSPENSION = 6
    const val UPG_TIRES = 7
    const val NUM_UPG = 8
    const val MAX_UPGRADE = 5
    /** order shown in the upgrade shop */
    val UPG_ORDER = intArrayOf(UPG_ENGINE, UPG_ACCEL, UPG_SPEED, UPG_HANDLING, UPG_BRAKES, UPG_SUSPENSION, UPG_TIRES, UPG_NITRO)
    /** gift-code category keys (server) -> upgrade type */
    val UPG_KEYS = mapOf("engine" to UPG_ENGINE, "acceleration" to UPG_ACCEL, "top_speed" to UPG_SPEED, "handling" to UPG_HANDLING,
        "braking" to UPG_BRAKES, "suspension" to UPG_SUSPENSION, "tires" to UPG_TIRES, "nitro" to UPG_NITRO)

    const val LANE_WIDTH = 3.6f
    const val ROAD_HALF = 7.2f          // four lanes
    const val SHOULDER = 1.1f            // drivable shoulder beyond the edge line
    val LANE_X = floatArrayOf(-5.4f, -1.8f, 1.8f, 5.4f)

    val PAINT_PALETTE = intArrayOf(
        0xFF00B8FF.toInt(), 0xFFFF2D55.toInt(), 0xFFFFC21A.toInt(), 0xFF2BE07A.toInt(),
        0xFFFF7A1A.toInt(), 0xFF9B5CFF.toInt(), 0xFFF2F2F2.toInt(), 0xFF1C1E24.toInt(),
        0xFFFF4FD8.toInt(), 0xFF6E7B8B.toInt()
    )

    // v2.1 economy: price follows the performance index (GameData.performanceIndex) with a premium
    // for 4×4 utility (snow / gravel grip) and the taxi's fare bonus. Every price is unique.
    val cars = arrayOf(
        CarSpec(CAR_SPORTS, R.string.car_sports, 0, 228f, 7.6f, 8.6f, 13f, 1.25f, 4.4f, 1.9f, 0.34f, 1.0f, PAINT_PALETTE,
            R.string.cat_sports, 1350, 1.0f, 1.1f),
        CarSpec(CAR_MUSCLE, R.string.car_muscle, 9000, 246f, 8.8f, 7.6f, 12f, 1.30f, 4.9f, 2.0f, 0.36f, 1.4f, PAINT_PALETTE,
            R.string.cat_muscle, 1650, 0.92f, 1.45f),
        CarSpec(CAR_SUV, R.string.car_suv, 13500, 214f, 7.2f, 7.2f, 14f, 1.28f, 4.8f, 2.05f, 0.42f, 1.7f, PAINT_PALETTE,
            R.string.cat_suv, 2050, 0.93f, 0.8f, true),
        CarSpec(CAR_SUPER, R.string.car_super, 44000, 292f, 10.4f, 10.2f, 16f, 1.36f, 4.6f, 2.02f, 0.36f, 2.2f, PAINT_PALETTE,
            R.string.cat_hyper, 1420, 1.1f, 1.0f),
        CarSpec(CAR_CLASSIC, R.string.car_classic, 6000, 205f, 6.6f, 6.8f, 10.5f, 1.22f, 4.7f, 1.86f, 0.35f, 1.2f, PAINT_PALETTE,
            R.string.cat_classic, 1240, 0.86f, 1.35f),
        CarSpec(CAR_SEDAN, R.string.car_sedan, 12000, 238f, 8.0f, 8.0f, 13.5f, 1.27f, 4.8f, 1.9f, 0.35f, 1.3f, PAINT_PALETTE,
            R.string.cat_sedan, 1680, 1.0f, 0.95f),
        CarSpec(CAR_PICKUP, R.string.car_pickup, 7500, 198f, 6.8f, 6.2f, 11.5f, 1.25f, 5.5f, 2.06f, 0.45f, 1.5f, PAINT_PALETTE,
            R.string.cat_pickup, 2350, 0.9f, 0.85f, true),
        CarSpec(CAR_OFFROAD, R.string.car_offroad, 10500, 186f, 6.4f, 6.0f, 11f, 1.24f, 4.3f, 2.0f, 0.48f, 1.5f, PAINT_PALETTE,
            R.string.cat_offroad, 2100, 0.96f, 0.7f, true),
        CarSpec(CAR_POLICE, R.string.car_police, 30000, 262f, 9.4f, 8.8f, 15f, 1.32f, 4.9f, 1.92f, 0.36f, 1.9f, PAINT_PALETTE,
            R.string.cat_police, 1800, 1.02f, 1.0f),
        CarSpec(CAR_RACE, R.string.car_race, 60000, 305f, 11.0f, 11.0f, 18f, 1.38f, 4.7f, 2.08f, 0.37f, 2.5f, PAINT_PALETTE,
            R.string.cat_race, 1250, 1.16f, 0.85f),
        // rally hot hatch: light, tight, gravel-capable grip, playful rear
        CarSpec(CAR_HATCH, R.string.car_hatch, 11000, 222f, 8.4f, 9.0f, 13.5f, 1.27f, 4.1f, 1.84f, 0.34f, 1.25f, PAINT_PALETTE,
            R.string.cat_rally, 1180, 1.04f, 1.15f, true),
        // electric GT: instant torque (highest launch accel), heavy battery, planted
        CarSpec(CAR_EV, R.string.car_ev, 38000, 268f, 10.9f, 9.4f, 15.5f, 1.30f, 4.85f, 1.98f, 0.37f, 2.0f, PAINT_PALETTE,
            R.string.cat_electric, 2080, 1.05f, 0.75f),
        // taxi: cheap, soft and steady; earns more on taxi fares
        CarSpec(CAR_TAXI, R.string.car_taxi, 5000, 200f, 6.9f, 7.4f, 12.5f, 1.22f, 4.7f, 1.86f, 0.33f, 1.1f, PAINT_PALETTE,
            R.string.cat_taxi, 1500, 0.95f, 0.9f),
        // drift coupe: high-revving rotary, light rear, the loosest tail in the garage
        CarSpec(CAR_DRIFT, R.string.car_drift, 24000, 252f, 9.0f, 9.6f, 14f, 1.32f, 4.45f, 1.94f, 0.34f, 1.7f, PAINT_PALETTE,
            R.string.cat_jdm, 1290, 0.97f, 1.75f),
        // ---- mythic cars (v1.0.0 build 4): gift codes only, level 1..15, each its own model and tuning
        //  id   name                          top    acc    hand   brk    nitro  len    wid    wheel  upg    mass  grip   drift  4x4
        CarSpec(14, R.string.car_mythic_1, 0, 300f, 10.8f, 10.0f, 16.5f, 1.38f, 4.62f, 2.04f, 0.36f, 2.6f, PAINT_PALETTE, R.string.cat_mythic, 1380, 1.10f, 1.00f, false, 1),
        CarSpec(15, R.string.car_mythic_2, 0, 304f, 10.6f, 9.6f, 16.8f, 1.38f, 4.95f, 2.02f, 0.37f, 2.7f, PAINT_PALETTE, R.string.cat_mythic, 1560, 1.08f, 1.20f, false, 2),
        CarSpec(16, R.string.car_mythic_3, 0, 312f, 11.2f, 10.2f, 17.0f, 1.39f, 5.05f, 2.08f, 0.37f, 2.8f, PAINT_PALETTE, R.string.cat_mythic, 1400, 1.12f, 0.90f, false, 3),
        CarSpec(17, R.string.car_mythic_4, 0, 298f, 11.4f, 11.2f, 17.2f, 1.37f, 4.30f, 1.96f, 0.35f, 2.9f, PAINT_PALETTE, R.string.cat_mythic, 1150, 1.14f, 1.30f, false, 4),
        CarSpec(18, R.string.car_mythic_5, 0, 318f, 11.6f, 10.6f, 17.4f, 1.40f, 4.75f, 2.06f, 0.36f, 3.0f, PAINT_PALETTE, R.string.cat_mythic, 1320, 1.13f, 0.95f, false, 5),
        CarSpec(19, R.string.car_mythic_6, 0, 290f, 12.0f, 9.4f, 17.0f, 1.39f, 4.70f, 2.12f, 0.46f, 3.1f, PAINT_PALETTE, R.string.cat_mythic, 1900, 1.08f, 0.85f, true, 6),
        CarSpec(20, R.string.car_mythic_7, 0, 322f, 11.8f, 10.8f, 17.6f, 1.41f, 4.70f, 2.06f, 0.36f, 3.2f, PAINT_PALETTE, R.string.cat_mythic, 1340, 1.15f, 1.15f, false, 7),
        CarSpec(21, R.string.car_mythic_8, 0, 326f, 12.0f, 11.0f, 18.0f, 1.41f, 4.80f, 2.16f, 0.37f, 3.3f, PAINT_PALETTE, R.string.cat_mythic, 1360, 1.17f, 1.05f, false, 8),
        CarSpec(22, R.string.car_mythic_9, 0, 330f, 12.2f, 10.6f, 18.0f, 1.42f, 5.20f, 2.06f, 0.37f, 3.4f, PAINT_PALETTE, R.string.cat_mythic, 1420, 1.16f, 1.25f, false, 9),
        CarSpec(23, R.string.car_mythic_10, 0, 334f, 12.4f, 11.4f, 18.4f, 1.42f, 4.70f, 2.08f, 0.36f, 3.5f, PAINT_PALETTE, R.string.cat_mythic, 1300, 1.18f, 1.00f, false, 10),
        CarSpec(24, R.string.car_mythic_11, 0, 328f, 13.0f, 10.2f, 18.0f, 1.44f, 5.00f, 2.12f, 0.38f, 3.6f, PAINT_PALETTE, R.string.cat_mythic, 1650, 1.12f, 1.55f, false, 11),
        CarSpec(25, R.string.car_mythic_12, 0, 338f, 13.6f, 11.4f, 18.8f, 1.40f, 4.90f, 2.08f, 0.37f, 3.7f, PAINT_PALETTE, R.string.cat_mythic, 1900, 1.19f, 0.90f, false, 12),
        CarSpec(26, R.string.car_mythic_13, 0, 344f, 13.2f, 12.0f, 19.2f, 1.43f, 5.10f, 2.04f, 0.36f, 3.8f, PAINT_PALETTE, R.string.cat_mythic, 1100, 1.22f, 0.95f, false, 13),
        CarSpec(27, R.string.car_mythic_14, 0, 348f, 13.6f, 12.2f, 19.4f, 1.44f, 4.90f, 2.14f, 0.37f, 3.9f, PAINT_PALETTE, R.string.cat_mythic, 1250, 1.23f, 1.10f, false, 14),
        CarSpec(28, R.string.car_mythic_15, 0, 352f, 14.0f, 12.6f, 20.0f, 1.45f, 5.00f, 2.12f, 0.37f, 4.0f, PAINT_PALETTE, R.string.cat_mythic, 1280, 1.25f, 1.20f, false, 15),
        // ---- Iranian street cars (build 7): cheap, light, honest — the cars of every Iranian street
        //  id             name                  price  top    acc   hand  brk    nitro  len    wid    wheel  upg   mass  grip   drift  4x4
        CarSpec(CAR_IR_206, R.string.car_ir_206, 4000, 196f, 6.8f, 8.8f, 11.5f, 1.22f, 3.84f, 1.68f, 0.30f, 0.9f, PAINT_PALETTE, R.string.cat_iranian, 1050, 1.0f, 1.1f),
        CarSpec(CAR_IR_PRIDE, R.string.car_ir_pride, 2500, 168f, 5.8f, 7.8f, 10.5f, 1.20f, 3.94f, 1.60f, 0.28f, 0.8f, PAINT_PALETTE, R.string.cat_iranian, 900, 0.9f, 1.25f),
        CarSpec(CAR_IR_PEYKAN, R.string.car_ir_peykan, 3000, 162f, 5.3f, 6.4f, 9.5f, 1.20f, 4.32f, 1.63f, 0.30f, 0.85f, PAINT_PALETTE, R.string.cat_iranian, 1030, 0.86f, 1.5f),
        CarSpec(CAR_IR_SAMAND, R.string.car_ir_samand, 5500, 188f, 6.4f, 7.3f, 11.5f, 1.22f, 4.50f, 1.74f, 0.32f, 1.0f, PAINT_PALETTE, R.string.cat_iranian, 1250, 0.95f, 0.95f),
        CarSpec(CAR_IR_PARS, R.string.car_ir_pars, 6500, 198f, 6.9f, 7.9f, 12f, 1.24f, 4.42f, 1.72f, 0.32f, 1.0f, PAINT_PALETTE, R.string.cat_iranian, 1200, 0.98f, 1.05f),
        CarSpec(CAR_IR_ZAMYAD, R.string.car_ir_zamyad, 3500, 150f, 4.8f, 5.8f, 9.0f, 1.18f, 4.72f, 1.70f, 0.36f, 0.8f, PAINT_PALETTE, R.string.cat_iranian, 1300, 0.86f, 0.9f, true)
    )

    val traffic = arrayOf(
        TrafficSpec(TR_SEDAN, 4.5f, 1.85f, 1.45f, 0.32f, 72f, 108f, 34),
        TrafficSpec(TR_TAXI, 4.6f, 1.85f, 1.55f, 0.32f, 70f, 104f, 18),
        TrafficSpec(TR_VAN, 5.2f, 2.0f, 2.25f, 0.36f, 66f, 96f, 18),
        TrafficSpec(TR_TRUCK, 9.6f, 2.5f, 3.5f, 0.5f, 58f, 84f, 16),
        TrafficSpec(TR_BUS, 11.6f, 2.55f, 3.2f, 0.5f, 58f, 80f, 14)
    )
    val trafficWeightTotal = traffic.sumOf { it.weight }

    val envs = arrayOf(
        EnvSpec(ENV_CITY, R.string.env_city, 0, 1.0f, 1.0f),
        EnvSpec(ENV_DESERT, R.string.env_desert, 4000, 0.95f, 1.15f),
        EnvSpec(ENV_SNOW, R.string.env_snow, 8000, 0.72f, 1.6f),
        EnvSpec(ENV_FOREST, R.string.env_forest, 12000, 0.92f, 1.3f),
        EnvSpec(ENV_COAST, R.string.env_coast, 6000, 1.0f, 1.1f),
        EnvSpec(ENV_INDUSTRIAL, R.string.env_industrial, 10000, 0.97f, 1.35f),
        EnvSpec(ENV_MOUNTAIN, R.string.env_mountain, 14000, 0.9f, 1.2f)
    )

    val modeNames = intArrayOf(R.string.mode_endless, R.string.mode_twoway, R.string.mode_time, R.string.mode_street,
        R.string.mode_drift, R.string.mode_trial, R.string.mode_police, R.string.mode_challenge, R.string.mode_free, R.string.mode_taxi, R.string.mode_speedtrap, R.string.mode_coinrush, R.string.mode_cityrun)
    val modeDescs = intArrayOf(R.string.mode_endless_desc, R.string.mode_twoway_desc, R.string.mode_time_desc, R.string.mode_street_desc,
        R.string.mode_drift_desc, R.string.mode_trial_desc, R.string.mode_police_desc, R.string.mode_challenge_desc, R.string.mode_free_desc, R.string.mode_taxi_desc, R.string.mode_speedtrap_desc, R.string.mode_coinrush_desc, R.string.mode_cityrun_desc)
    val weatherNames = intArrayOf(R.string.w_clear, R.string.w_light_rain, R.string.w_heavy_rain, R.string.w_snow, R.string.w_fog, R.string.w_storm)

    /** Quick-play objective for each mode (story missions define their own). */
    // ------------------------------------------------------------------ Garage 2.0 customization
    const val CUS_FINISH = 0
    const val CUS_RIM = 1
    const val CUS_RIM_COLOR = 2
    const val CUS_CALIPER = 3
    const val CUS_SPOILER = 4
    const val CUS_TINT = 5
    const val CUS_NEON = 6
    const val CUS_FLAME = 7
    const val CUS_INTERIOR = 8
    const val NUM_CUS = 9

    /** One purchasable option. [rgb] = colour (0xRRGGBB) or a parameter for the renderer. */
    class CustomOption(val fa: String, val en: String, val price: Int, val rgb: Int = 0xFFFFFF)

    val customCategories = arrayOf(
        arrayOf("پرداخت رنگ", "Paint finish"), arrayOf("رینگ", "Rims"), arrayOf("رنگ رینگ", "Rim colour"),
        arrayOf("کالیپر ترمز", "Brake calipers"), arrayOf("اسپویلر", "Spoiler"), arrayOf("دودی شیشه", "Window tint"),
        arrayOf("نئون زیر ماشین", "Underglow neon"), arrayOf("شعلهٔ اگزوز", "Exhaust flame"), arrayOf("رنگ داخلی", "Interior")
    )

    val customOptions: Array<Array<CustomOption>> = arrayOf(
        arrayOf(CustomOption("براق", "Gloss", 0), CustomOption("متالیک", "Metallic", 1500),
            CustomOption("مات", "Matte", 2000), CustomOption("کروم", "Chrome", 4500)),
        arrayOf(CustomOption("اسپرت ۱۰ پره", "Sport 10-spoke", 0), CustomOption("توربین", "Turbine", 1200),
            CustomOption("کاسه‌ای کلاسیک", "Deep dish", 1500)),
        arrayOf(CustomOption("نقره‌ای", "Silver", 0, 0xFFFFFF), CustomOption("مشکی", "Black", 400, 0x26272B),
            CustomOption("طلایی", "Gold", 700, 0xFFC64D), CustomOption("برنز", "Bronze", 500, 0xB8743F),
            CustomOption("فیروزه‌ای", "Cyan", 600, 0x33E0FF), CustomOption("قرمز", "Red", 500, 0xE5222E)),
        arrayOf(CustomOption("قرمز", "Red", 0, 0xD91420), CustomOption("زرد", "Yellow", 300, 0xFFC800),
            CustomOption("آبی", "Blue", 300, 0x1E5BFF), CustomOption("سبز", "Green", 300, 0x18C24A),
            CustomOption("مشکی", "Black", 300, 0x1A1A1C), CustomOption("طلایی", "Gold", 500, 0xE0A632)),
        arrayOf(CustomOption("کارخانه", "Stock", 0), CustomOption("داک‌تیل", "Ducktail", 1500),
            CustomOption("بال GT", "GT wing", 2500), CustomOption("بال GT کربنی", "Carbon GT wing", 3500)),
        arrayOf(CustomOption("بدون دودی", "None", 0), CustomOption("روشن", "Light", 500),
            CustomOption("تیره", "Dark", 800), CustomOption("لیموزینی", "Limo", 1200)),
        arrayOf(CustomOption("خاموش", "Off", 0), CustomOption("فیروزه‌ای", "Cyan", 2000, 0x00E5FF),
            CustomOption("صورتی", "Pink", 2000, 0xFF2D95), CustomOption("سبز", "Green", 2000, 0x39FF88),
            CustomOption("بنفش", "Purple", 2000, 0x9B5CFF), CustomOption("طلایی", "Gold", 2000, 0xFFC23D)),
        arrayOf(CustomOption("آبی نیترو", "Nitro blue", 0, 0x7FB8FF), CustomOption("نارنجی", "Orange", 1200, 0xFF8A1F),
            CustomOption("سبز", "Green", 1200, 0x49FF6A), CustomOption("بنفش", "Purple", 1200, 0xC05CFF),
            CustomOption("قرمز", "Red", 1200, 0xFF2B2B)),
        arrayOf(CustomOption("مشکی", "Black", 0, 0x23262D), CustomOption("چرم قرمز", "Red leather", 800, 0x8A1C22),
            CustomOption("کرم", "Tan", 800, 0x9C7350), CustomOption("سفید", "White", 800, 0xC9C6C0),
            CustomOption("آبی", "Blue", 800, 0x23407A))
    )

    /** cars with a factory rear wing: aftermarket spoilers would clash with it */
    fun hasFactoryWing(car: Int) = car == CAR_SPORTS || car == CAR_SUPER || car == CAR_RACE || car == CAR_HATCH || car == CAR_DRIFT ||
        (isMythic(car) && MYTHIC_WING.getOrElse(car - MYTHIC_BASE) { false })
    /** electric drivetrain: motor whine instead of combustion, no backfire */
    fun isElectric(car: Int) = car == CAR_EV || car == mythicCarId(12)

    /** window tint level packed into the instance alpha (0..0.2) */
    val TINT_LEVELS = floatArrayOf(0f, 0.07f, 0.13f, 0.2f)

    fun defaultConfig(mode: Int, env: Int, tod: Int, weather: Int): RaceConfig = when (mode) {
        MODE_STREET -> RaceConfig(mode, env, tod, weather, goal = 3000f, rivals = 3, rivalSkill = 1f)
        // v2.1 drift scoring – targets from tools/drift-sim (90 s: beginner ≈ 170k, good ≈ 560k, expert ≈ 1.1M
        // of flawless simulated driving; real play with crashes and straights scores well below that)
        MODE_DRIFT -> RaceConfig(mode, env, tod, weather, gold = 400000f, silver = 180000f, bronze = 60000f, timeLimit = 90f)
        MODE_TIME_TRIAL -> RaceConfig(mode, env, tod, weather, goal = 2500f, gold = 54f, silver = 62f, bronze = 74f)
        MODE_POLICE -> RaceConfig(mode, env, tod, weather)
        MODE_CHALLENGE -> RaceConfig(mode, env, tod, weather, gold = 30f, silver = 22f, bronze = 15f, timeLimit = 75f)
        // world-sim (no traffic, flat out): stock cars 9k-24k, fully upgraded 19k-79k — gold needs upgrades + clean dodging
        MODE_SPEED_TRAP -> RaceConfig(mode, env, tod, weather, gold = 32000f, silver = 18000f, bronze = 8000f, timeLimit = 100f)
        // world-sim perfect line, no traffic: stock 77-189 coins, upgraded 140-453 (the clock speeds up, so runs end)
        // City Run: goal = checkpoints, timeLimit = seconds allowed per km of course (+15 s), medals =
        // share of the limit still left at the finish. tools/cityrun-sim: a route-following bot needs
        // 63-96 s/km (median 70) in traffic, so gold ≈ the bot's pace, bronze = just finish.
        MODE_CITY_RUN -> RaceConfig(mode, env, tod, weather, goal = 5f, gold = 0.30f, silver = 0.15f, bronze = 0.001f, timeLimit = 105f)
        MODE_COIN_RUSH -> RaceConfig(mode, env, tod, weather, gold = 160f, silver = 90f, bronze = 40f, timeLimit = 45f)
        else -> RaceConfig(mode, env, tod, weather)
    }
    val todNames = intArrayOf(R.string.tod_day, R.string.tod_sunset, R.string.tod_night, R.string.tod_cycle)
    val upgradeNames = intArrayOf(R.string.stat_speed, R.string.stat_handling, R.string.stat_brakes, R.string.stat_nitro,
        R.string.upg_engine, R.string.upg_accel, R.string.upg_suspension, R.string.upg_tires)
    val upgradeDescs = intArrayOf(R.string.upg_speed_desc, R.string.upg_handling_desc, R.string.upg_brakes_desc, R.string.upg_nitro_desc,
        R.string.upg_engine_desc, R.string.upg_accel_desc, R.string.upg_suspension_desc, R.string.upg_tires_desc)

    fun upgradeCost(car: CarSpec, currentLevel: Int): Int =
        ((1200 + currentLevel * 1300) * car.upgradeCostFactor / 50f).toInt() * 50

    /** Effective stats including upgrades. */
    fun topSpeedKmh(car: CarSpec, lvl: Int, engineLvl: Int = 0) = car.topSpeed * (1f + 0.055f * lvl + 0.025f * engineLvl)
    fun handling(car: CarSpec, lvl: Int, suspLvl: Int = 0) = car.handling * (1f + 0.07f * lvl + 0.03f * suspLvl)
    fun brake(car: CarSpec, lvl: Int, tiresLvl: Int = 0) = car.brake * (1f + 0.09f * lvl + 0.03f * tiresLvl)
    fun accel(car: CarSpec, engineLvl: Int, accelLvl: Int) = car.accel * (1f + 0.04f * engineLvl + 0.06f * accelLvl)
    fun grip(car: CarSpec, tiresLvl: Int, suspLvl: Int) = car.grip * (1f + 0.035f * tiresLvl + 0.015f * suspLvl)
    fun nitroPower(car: CarSpec, lvl: Int) = car.nitroPower + 0.035f * lvl
    fun nitroDrain(lvl: Int) = 0.22f * (1f - 0.08f * lvl)

    /** Normalized (0..1) stat values for garage bars. */
    // ---------------------------------------------------------------- v2.1 shop data
    /**
     * Performance index 100..999 from top speed, launch, handling, braking and grip – the same
     * formulas the physics use, so a higher PI really is a faster car.
     */
    fun performanceIndex(car: CarSpec, lvlSpeed: Int = 0, lvlHandling: Int = 0, lvlBrakes: Int = 0): Int =
        performanceIndex(car, IntArray(NUM_UPG).also { it[UPG_SPEED] = lvlSpeed; it[UPG_HANDLING] = lvlHandling; it[UPG_BRAKES] = lvlBrakes })

    /** all 8 upgrade levels (index = UPG_*); regular cars stay within 100..999, mythic cars may reach class X */
    fun performanceIndex(car: CarSpec, lv: IntArray): Int {
        fun l(i: Int) = lv.getOrElse(i) { 0 }
        val spd = (topSpeedKmh(car, l(UPG_SPEED), l(UPG_ENGINE)) - 180f) / 130f
        val acc = (accel(car, l(UPG_ENGINE), l(UPG_ACCEL)) - 6f) / 5f
        val han = (handling(car, l(UPG_HANDLING), l(UPG_SUSPENSION)) - 6f) / 5f
        val brk = (brake(car, l(UPG_BRAKES), l(UPG_TIRES)) - 10f) / 8f
        val grp = (grip(car, l(UPG_TIRES), l(UPG_SUSPENSION)) - 0.85f) / 0.3f
        val v = 0.32f * spd + 0.28f * acc + 0.22f * han + 0.1f * brk + 0.08f * grp
        return if (car.mythicLevel > 0) (100f + v.coerceIn(0f, 2.5f) * 750f).toInt().coerceIn(100, 1999)
        else (100f + v.coerceIn(0f, 1.2f) * 750f).toInt().coerceIn(100, 999)
    }

    /** PI class letter (D < 300 ≤ C < 450 ≤ B < 600 ≤ A < 750 ≤ S) */
    fun piClass(pi: Int): String = when {
        pi >= 1000 -> "X"
        pi >= 750 -> "S"
        pi >= 600 -> "A"
        pi >= 450 -> "B"
        pi >= 300 -> "C"
        else -> "D"
    }

    /** 0–100 km/h time in seconds, integrated with the game's acceleration model (no nitro). */
    fun zeroTo100(car: CarSpec, lvlSpeed: Int = 0): Float = zeroTo100(car, IntArray(NUM_UPG).also { it[UPG_SPEED] = lvlSpeed })

    fun zeroTo100(car: CarSpec, lv: IntArray): Float {
        val maxV = topSpeedKmh(car, lv.getOrElse(UPG_SPEED) { 0 }, lv.getOrElse(UPG_ENGINE) { 0 }) / 3.6f
        val a = accel(car, lv.getOrElse(UPG_ENGINE) { 0 }, lv.getOrElse(UPG_ACCEL) { 0 })
        var v = 0f; var t = 0f
        val dt = 1f / 120f
        while (v < 27.78f && t < 30f) {
            val f = 1f - (v / maxV) * (v / maxV)
            v += a * kotlin.math.max(f, 0.06f) * dt
            t += dt
        }
        return t
    }

    /** player level needed before a car can be bought (story rewards bypass it) */
    fun carLevelReq(car: CarSpec): Int = when {
        car.price <= 0 -> 1
        car.price < 10000 -> 1
        car.price < 20000 -> 2
        car.price < 35000 -> 4
        car.price < 50000 -> 6
        else -> 8
    }

    /** garage bar with every relevant upgrade category applied (lv index = UPG_*) */
    fun statBar(car: CarSpec, stat: Int, lv: IntArray): Float {
        fun l(i: Int) = lv.getOrElse(i) { 0 }
        return when (stat) {
            0 -> (topSpeedKmh(car, l(UPG_SPEED), l(UPG_ENGINE)) - 180f) / 180f
            1 -> (accel(car, l(UPG_ENGINE), l(UPG_ACCEL)) - 5f) / 7f
            2 -> (handling(car, l(UPG_HANDLING), l(UPG_SUSPENSION)) - 5f) / 9f
            3 -> (brake(car, l(UPG_BRAKES), l(UPG_TIRES)) - 9f) / 14f
            else -> (nitroPower(car, l(UPG_NITRO)) - 1.1f) / 0.5f
        }.coerceIn(0.05f, 1f)
    }

    fun statBar(car: CarSpec, stat: Int, lvl: Int): Float = when (stat) {
        0 -> (topSpeedKmh(car, lvl) - 180f) / 180f
        1 -> (car.accel - 5f) / 7f
        2 -> (handling(car, lvl) - 5f) / 9f
        3 -> (brake(car, lvl) - 9f) / 14f
        else -> (nitroPower(car, lvl) - 1.1f) / 0.5f
    }.coerceIn(0.05f, 1f)
}
