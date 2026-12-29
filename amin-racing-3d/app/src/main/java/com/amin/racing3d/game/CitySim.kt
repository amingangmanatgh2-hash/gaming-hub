package com.amin.racing3d.game

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v2.1 open-world simulation for [City]: the player's car with free 2-D handling (steering,
 * reverse, handbrake drifts, collisions), the walking character, city traffic that follows
 * lanes, obeys signals and turns at junctions, pedestrians on the sidewalks and the Taxi job
 * loop. GL-free; World drives it and publishes the HUD values, the renderer reads the state.
 */
class CitySim {
    // ------------------------------------------------------------------ player car
    var x = 0f; var z = 0f
    /** heading: 0 = north (-z); forward = (-sin yaw, -cos yaw) like every model in the game */
    var yaw = 0f
    var vx = 0f; var vz = 0f
    var yawRate = 0f
    /** signed forward speed m/s */
    var speed = 0f; private set
    /** body slip angle (rad, + = sliding to the right) */
    var slip = 0f; private set
    var drifting = false; private set
    var steerVis = 0f; private set
    var wheelSpin = 0f; private set
    var contact = 0f; private set
    /** last impact speed (m/s) and a counter that increases on every hard hit */
    var lastImpact = 0f; private set
    var hitSeq = 0; private set
    var reversing = false; private set
    var braking = false; private set
    var odometer = 0f; private set

    // tuning from the car spec (set by World on start)
    var maxV = 50f; var accel = 9f; var brakeDec = 14f; var handling = 1f; var driftK = 1f
    var carLen = 4.4f; var carWid = 1.9f
    var grip = 1f

    // ------------------------------------------------------------------ walking character
    var onFoot = false; private set
    var footX = 0f; var footZ = 0f; var footYaw = 0f
    var footSpeed = 0f; private set
    var footPhase = 0f; private set
    var running = false; private set
    private var gasHeld = 0f

    var time = 0f; private set
    private val rng = java.util.Random(77)
    private val tmp = FloatArray(5)

    fun reset(px: Float, pz: Float, pyaw: Float) {
        x = px; z = pz; yaw = pyaw; vx = 0f; vz = 0f; yawRate = 0f; speed = 0f; slip = 0f
        drifting = false; onFoot = false; contact = 0f; odometer = 0f; reversing = false
        for (c in cars) c.active = false
        for (p in peds) p.active = false
        for (g in goons) g.active = false
        hp = 100f; attackKind = 0; attackT = 0f; downT = 0f; hurtT = 0f; goonTimer = 9f; koCount = 0
        taxiReset()
        runOn = false; runCount = 0; runIndex = 0
        time = 0f
    }

    /** debug/demo builds: put the car at (px, pz) heading [pyaw], already rolling at [v] m/s */
    fun debugPlace(px: Float, pz: Float, pyaw: Float, v: Float) {
        if (onFoot) return
        x = px; z = pz; yaw = pyaw; yawRate = 0f; slip = 0f; drifting = false
        vx = -sin(pyaw) * v; vz = -cos(pyaw) * v; speed = v
    }

    // ------------------------------------------------------------------ main step
    /**
     * steer -1..1 (+ = right), throttle/brake 0..1 (already ramped by World), hand = handbrake,
     * boost = nitro multiplier on acceleration (1 = none), trafficScale / pedScale from the preset.
     */
    fun update(dt: Float, steer: Float, throttle: Float, brake: Float, hand: Boolean, boost: Float,
               trafficScale: Float, pedScale: Float, wetGrip: Float) {
        time += dt
        if (onFoot) {
            updateFoot(dt, steer, throttle > 0.05f, brake > 0.05f)
            coast(dt)
        } else {
            drive(dt, steer, throttle, brake, hand, boost, wetGrip)
        }
        updateTraffic(dt, trafficScale)
        updatePeds(dt, pedScale)
        updateTaxi(dt)
        updateRun(dt)
        updateFight(dt)
    }

    private fun coast(dt: Float) {
        // parked car: settle
        vx *= max(0f, 1f - 3f * dt); vz *= max(0f, 1f - 3f * dt); yawRate = 0f; speed = 0f; slip = 0f; drifting = false
    }

    private fun drive(dt: Float, steer: Float, throttle: Float, brake: Float, hand: Boolean, boost: Float, wetGrip: Float) {
        val fx = -sin(yaw); val fz = -cos(yaw)
        val rx = cos(yaw); val rz = -sin(yaw)
        var vF = vx * fx + vz * fz
        var vR = vx * rx + vz * rz
        val av = abs(vF)
        // ---- longitudinal
        braking = false
        if (brake > 0.05f && vF > 0.6f) {
            vF = max(0f, vF - brakeDec * brake * dt); braking = true; reversing = false
        } else if (brake > 0.05f && vF <= 0.6f) {
            // hold brake at a standstill → reverse gear
            reversing = true
            vF = max(-9f, vF - 5.5f * brake * dt)
        } else if (throttle > 0.02f) {
            if (vF < -0.3f) { vF = min(0f, vF + brakeDec * 0.8f * dt); braking = true }
            else {
                reversing = false
                val f = 1f - (vF / (maxV * boost)) * (vF / (maxV * boost))
                vF += accel * throttle * boost * max(0.05f, f) * dt
            }
        } else {
            vF -= sign(vF) * min(abs(vF), (1.6f + av * 0.022f) * dt)
        }
        if (hand && av > 0.5f) vF -= sign(vF) * min(abs(vF), 2.4f * dt)

        // ---- drift state: handbrake + steer at speed kicks the rear out; power oversteer keeps it
        val wantSlide = hand && av > 9f && abs(steer) > 0.2f
        if (wantSlide) drifting = true
        else if (drifting && (av < 6f || (abs(slip) < 0.07f && !hand) || throttle < 0.05f && abs(slip) < 0.15f)) drifting = false

        // ---- lateral grip
        val g = grip * wetGrip * (if (drifting) 1.05f / driftK.coerceIn(0.6f, 1.5f) else 8.5f)
        vR -= vR * min(1f, g * dt)

        // ---- yaw: bicycle-like turn rate, more rotation (and counter-steer authority) in a drift
        val turn = av / (5.5f + av * 1.15f) * (0.85f + 0.3f * handling)
        var target = steer * turn * 1.55f * sign(vF + 0.001f)
        if (drifting) target = steer * 1.35f * driftK.coerceIn(0.7f, 1.4f) + (if (wantSlide) steer * 0.5f else 0f)
        yawRate += (target - yawRate) * min(1f, (if (drifting) 3.2f else 7f) * dt)
        yaw -= yawRate * dt
        if (yaw > Math.PI) yaw -= (2 * Math.PI).toFloat()
        if (yaw < -Math.PI) yaw += (2 * Math.PI).toFloat()

        // velocity stays in the world frame while the body rotates → slip when grip is low
        vx = fx * vF + rx * vR
        vz = fz * vF + rz * vR
        val nfx = -sin(yaw); val nfz = -cos(yaw); val nrx = cos(yaw); val nrz = -sin(yaw)
        val nF = vx * nfx + vz * nfz; val nR = vx * nrx + vz * nrz
        speed = nF
        slip = if (abs(nF) > 2f) atan2(nR, abs(nF)) else 0f
        steerVis += (steer * 0.5f - steerVis) * min(1f, 10f * dt)
        wheelSpin += nF * dt / 0.34f

        val ox = x; val oz = z
        x += vx * dt; z += vz * dt
        collideCar(dt)
        odometer += sqrt((x - ox) * (x - ox) + (z - oz) * (z - oz))
    }

    // ---- local multiplayer: the other players' cars (written by World before update())
    val remoteX = FloatArray(4); val remoteZ = FloatArray(4); val remoteYaw = FloatArray(4); val remoteLen = FloatArray(4)
    var remoteCount = 0
    /** players bump into each other (off in time trial / when the host disables it) */
    var remoteSolid = false

    private fun collideCar(dt: Float) {
        contact = max(0f, contact - dt * 4f)
        val fx = -sin(yaw); val fz = -cos(yaw)
        val r = carWid * 0.55f
        for (k in 0..1) {
            val off = (if (k == 0) 1f else -1f) * carLen * 0.27f
            City.collide(x + fx * off, z + fz * off, r, tmp)
            if (tmp[2] > 0f) resolve(tmp[0], tmp[1])
        }
        // other players: circle against circle, each side resolves half (both phones do the same)
        if (remoteSolid) for (q in 0 until remoteCount) {
            val dx0 = x - remoteX[q]; val dz0 = z - remoteZ[q]
            if (dx0 * dx0 + dz0 * dz0 > 49f) continue
            val rfx = -sin(remoteYaw[q]); val rfz = -cos(remoteYaw[q])
            for (k in 0..1) for (m in 0..1) {
                val o1 = (if (k == 0) 1f else -1f) * carLen * 0.27f
                val o2 = (if (m == 0) 1f else -1f) * remoteLen[q] * 0.27f
                val ex = x + fx * o1 - (remoteX[q] + rfx * o2); val ez = z + fz * o1 - (remoteZ[q] + rfz * o2)
                val dd = ex * ex + ez * ez
                val rr = r * 2f
                if (dd < rr * rr && dd > 1e-5f) {
                    val d = sqrt(dd); val push = (rr - d)
                    resolve(ex / d * push * 0.5f, ez / d * push * 0.5f)
                }
            }
        }
        // traffic cars: circle against circle
        for (c in cars) {
            if (!c.active) continue
            val dx = x - c.x; val dz = z - c.z
            val d2 = dx * dx + dz * dz
            if (d2 > 36f) continue
            for (k in 0..1) for (m in 0..1) {
                val o1 = (if (k == 0) 1f else -1f) * carLen * 0.27f
                val o2 = (if (m == 0) 1f else -1f) * c.len * 0.27f
                val ax = x + fx * o1; val az = z + fz * o1
                val bx = c.x + c.fx * o2; val bz = c.z + c.fz * o2
                val ex = ax - bx; val ez = az - bz
                val dd = ex * ex + ez * ez
                val rr = r + 1.0f
                if (dd < rr * rr && dd > 1e-5f) {
                    val d = sqrt(dd); val push = (rr - d)
                    resolve(ex / d * push * 0.7f, ez / d * push * 0.7f)
                    c.bump = 1.5f; c.speed *= 0.5f
                }
            }
        }
    }

    private fun resolve(px: Float, pz: Float) {
        val len = sqrt(px * px + pz * pz)
        if (len < 1e-5f) return
        x += px; z += pz
        val nx = px / len; val nz = pz / len
        val vn = vx * nx + vz * nz
        if (vn < 0f) {
            vx -= nx * vn * 1.25f; vz -= nz * vn * 1.25f
            // tangential friction while scraping
            vx *= 0.985f; vz *= 0.985f
            val impact = -vn
            if (impact > 5f) { lastImpact = impact; hitSeq++ }
            yawRate += (if ((nx * -sin(yaw) + nz * -cos(yaw)) > 0f) 1f else -1f) * min(1.2f, impact * 0.05f)
        }
        contact = 1f
    }

    // ------------------------------------------------------------------ on foot
    fun canExit() = !onFoot && abs(speed) < 1.5f && taxiState != TAXI_BOARDING
    fun nearCar() = onFoot && (footX - x) * (footX - x) + (footZ - z) * (footZ - z) < 3.4f * 3.4f

    fun exitCar() {
        if (!canExit()) return
        onFoot = true
        // step out on the driver's side (left), then make sure the spot is free
        val lx = -cos(yaw); val lz = sin(yaw)
        footX = x + lx * (carWid * 0.5f + 0.7f); footZ = z + lz * (carWid * 0.5f + 0.7f)
        footYaw = yaw
        City.collide(footX, footZ, 0.35f, tmp)
        footX += tmp[0]; footZ += tmp[1]
        vx = 0f; vz = 0f; speed = 0f
    }

    fun enterCar() { if (nearCar()) { onFoot = false; footSpeed = 0f } }

    private fun updateFoot(dt: Float, steer: Float, fwd: Boolean, back: Boolean) {
        if (downT <= 0f) footYaw -= steer * 2.7f * dt
        gasHeld = if (fwd) gasHeld + dt else 0f
        running = fwd && gasHeld > 0.9f
        var target = when { fwd -> if (running) 4.8f else 1.7f; back -> -1.1f; else -> 0f }
        if (downT > 0f) { target = 0f; running = false } else if (attackT > 0f) target *= 0.25f
        footSpeed += (target - footSpeed) * min(1f, 6f * dt)
        val fx = -sin(footYaw); val fz = -cos(footYaw)
        footX += fx * footSpeed * dt; footZ += fz * footSpeed * dt
        City.collide(footX, footZ, 0.35f, tmp)
        footX += tmp[0]; footZ += tmp[1]
        // the parked car is solid too
        val dx = footX - x; val dz = footZ - z
        val d = sqrt(dx * dx + dz * dz)
        val rr = carWid * 0.62f
        if (d < rr && d > 1e-4f) { footX = x + dx / d * rr; footZ = z + dz / d * rr }
        footPhase += abs(footSpeed) * dt * (if (running) 1.6f else 2.2f)
    }

    // ------------------------------------------------------------------ street fights (on foot)
    /** Night Crown thugs pick fights with the player when walking in the open city (free roam / taxi) */
    var fightEnabled = false
    var hp = 100f; private set
    /** 0 none, 1 punch (right), 2 kick, 3 punch (left, combo) */
    var attackKind = 0; private set
    var attackT = 0f; private set
    var attackDur = 1f; private set
    private var attackHit = false
    var hurtT = 0f; private set
    /** player knocked down (seconds left) */
    var downT = 0f; private set
    private var sinceHurt = 9f
    private var chain = 0
    private var lastPunch = -9f
    private var goonTimer = 9f
    var koCount = 0; private set
    /** events for World (sound, coins, camera shake, subtitles) */
    var koSeq = 0; private set
    var punchSeq = 0; private set    // the player landed a hit
    var hurtSeq = 0; private set     // the player was hit
    var alertSeq = 0; private set    // thugs arrived
    var lastHitHeavy = false; private set

    class Goon {
        var active = false
        var x = 0f; var z = 0f; var yaw = 0f
        var hp = 60f; var maxHp = 60f
        var state = 0; var t = 0f
        var phase = 0f; var speed = 0f
        var hurt = 0f; var fall = 0f; var fade = 1f
        var windup = 0f; var strike = 0f
        var look = 0; var boss = false
        // anti-stuck: best distance so far, time without progress, sidestep timer / side
        var bestD = 1e9f; var noProg = 0f; var detour = 0f; var detourSide = 1f
    }
    val goons = Array(3) { Goon() }

    /** soft lock-on: turn to the nearest thug within reach (touch controls cannot aim precisely) */
    private fun autoAim() {
        var bd = 2.8f * 2.8f; var yaw = footYaw; val fx = -sin(footYaw); val fz = -cos(footYaw)
        for (g in goons) if (g.active && g.state != G_DOWN && g.state != G_FLEE) {
            val dx = g.x - footX; val dz = g.z - footZ; val d2 = dx * dx + dz * dz
            if (d2 >= bd || d2 < 1e-4f) continue
            // anything not clearly behind the player (≈ ±115°)
            if ((dx * fx + dz * fz) / sqrt(d2) < -0.42f) continue
            bd = d2; yaw = atan2(-dx, -dz)
        }
        footYaw = yaw
    }

    fun punch() {
        if (!onFoot || downT > 0f || attackT > 0f) return
        autoAim()
        chain = if (time - lastPunch < 0.65f) (chain + 1) % 3 else 0
        lastPunch = time
        attackKind = if (chain == 1) 3 else 1
        attackDur = if (chain == 2) 0.42f else 0.30f
        attackT = attackDur; attackHit = false
    }

    fun kick() {
        if (!onFoot || downT > 0f || attackT > 0f) return
        autoAim()
        attackKind = 2; attackDur = 0.55f; attackT = attackDur; attackHit = false; chain = 0
    }

    /** 0..1 how far the active limb is extended (for the renderer) */
    fun attackExtend(): Float {
        if (attackT <= 0f) return 0f
        val k = 1f - attackT / attackDur
        val peak = if (attackKind == 2) 0.45f else 0.38f
        return if (k < peak) k / peak else (1f - (k - peak) / (1f - peak)).coerceAtLeast(0f)
    }

    private fun updateFight(dt: Float) {
        if (hurtT > 0f) hurtT = max(0f, hurtT - dt)
        sinceHurt += dt
        if (downT > 0f) { downT = max(0f, downT - dt); if (downT == 0f) hp = 55f }
        else if (sinceHurt > 4f && hp < 100f) hp = min(100f, hp + 7f * dt)
        if (attackT > 0f) {
            attackT = max(0f, attackT - dt)
            val k = 1f - attackT / attackDur
            if (!attackHit && k >= (if (attackKind == 2) 0.42f else 0.36f)) { attackHit = true; resolveAttack() }
            if (attackT == 0f) attackKind = 0
        }
        val px = footX; val pz = footZ
        var alive = 0
        for (g in goons) {
            if (!g.active) continue
            alive++
            val dx = px - g.x; val dz = pz - g.z
            val d = sqrt(dx * dx + dz * dz).coerceAtLeast(0.01f)
            g.hurt = max(0f, g.hurt - dt * 3f)
            g.strike = max(0f, g.strike - dt * 3.5f)
            g.t -= dt
            val flee = !onFoot || downT > 0f
            if (g.state != G_DOWN && flee && g.state != G_FLEE) { g.state = G_FLEE; g.t = 6f }
            when (g.state) {
                G_APPROACH -> {
                    g.yaw = atan2(-dx, -dz)
                    if (d < g.bestD - 0.25f || d < 2f) { g.bestD = d; g.noProg = 0f } else g.noProg += dt
                    if (g.noProg > 1.2f && g.detour <= 0f) {
                        // blocked by a building corner: walk along it for a moment, alternate sides
                        g.detour = 1.4f; g.detourSide = -g.detourSide; g.noProg = 0f; g.bestD = d
                    }
                    if (g.detour > 0f) { g.detour -= dt; g.yaw += g.detourSide * 1.45f }
                    val want = if (d > 1.05f) (if (d > 4f) 3.1f else 1.6f) else 0f
                    g.speed += (want - g.speed) * min(1f, 5f * dt)
                    if (d <= 1.15f && g.t <= 0f) { g.state = G_WINDUP; g.t = if (g.boss) 0.38f else 0.5f; g.speed = 0f }
                }
                G_WINDUP -> {
                    g.yaw = atan2(-dx, -dz); g.windup = min(1f, g.windup + dt * 2.6f)
                    if (g.t <= 0f) {
                        g.windup = 0f; g.strike = 1f; g.state = G_RECOVER; g.t = if (g.boss) 0.6f else 0.85f
                        if (d < 1.55f && downT <= 0f) {
                            val dmg = if (g.boss) 16f else 10f + rng.nextFloat() * 4f
                            hp -= dmg; hurtT = 0.35f; sinceHurt = 0f; hurtSeq++
                            footX += dx / d * 0.35f; footZ += dz / d * 0.35f
                            if (hp <= 0f) { hp = 0f; downT = 3.2f; attackT = 0f; attackKind = 0 }
                        }
                    }
                }
                G_RECOVER -> { g.speed = 0f; if (g.t <= 0f) { g.state = G_APPROACH; g.t = 0.2f + rng.nextFloat() * 0.5f } }
                G_STUN -> { g.speed *= max(0f, 1f - 6f * dt); if (g.t <= 0f) { g.state = G_APPROACH; g.t = 0.4f } }
                G_DOWN -> { g.speed = 0f; g.fall = min(1f, g.fall + dt * 4f); if (g.t < 1f) g.fade = max(0f, g.t); if (g.t <= 0f) g.active = false }
                G_FLEE -> {
                    g.yaw = atan2(dx, dz); g.speed += (3.4f - g.speed) * min(1f, 4f * dt)
                    if (g.t <= 0f || d > 45f) g.active = false
                }
            }
            if (g.state == G_STUN) { g.x -= dx / d * g.speed * dt; g.z -= dz / d * g.speed * dt }
            else if (g.speed > 0.01f) { g.x += -sin(g.yaw) * g.speed * dt; g.z += -cos(g.yaw) * g.speed * dt; g.phase += g.speed * dt * 2.2f }
            City.collide(g.x, g.z, 0.35f, tmp); g.x += tmp[0]; g.z += tmp[1]
            // goons do not stand inside each other
            for (o in goons) if (o !== g && o.active && o.state != G_DOWN) {
                val ox = g.x - o.x; val oz = g.z - o.z; val od = sqrt(ox * ox + oz * oz)
                if (od < 0.7f && od > 1e-3f) { g.x += ox / od * (0.7f - od) * 0.5f; g.z += oz / od * (0.7f - od) * 0.5f }
            }
        }
        if (fightEnabled && onFoot && downT <= 0f) {
            if (alive == 0) {
                goonTimer -= dt
                if (goonTimer <= 0f) spawnGoons()
            }
        } else if (alive == 0) goonTimer = max(goonTimer, 6f)
    }

    private fun resolveAttack() {
        val fx = -sin(footYaw); val fz = -cos(footYaw)
        val kick = attackKind == 2
        val range = if (kick) 1.8f else 1.4f
        var landed = false
        for (g in goons) {
            if (!g.active || g.state == G_DOWN || g.state == G_FLEE) continue
            val dx = g.x - footX; val dz = g.z - footZ
            val d = sqrt(dx * dx + dz * dz)
            if (d > range || d < 1e-3f) continue
            if ((dx * fx + dz * fz) / d < 0.45f) continue
            val dmg = if (kick) 26f else if (chain == 2) 20f else 12f
            g.hp -= dmg; g.hurt = 1f; landed = true
            g.windup = 0f
            if (g.hp <= 0f) {
                g.hp = 0f; g.state = G_DOWN; g.t = 4.5f; g.fall = 0f; g.fade = 1f
                koCount++; koSeq++
            } else {
                g.state = G_STUN; g.t = if (kick || chain == 2) 0.7f else 0.35f
                g.speed = if (kick) 4.5f else 2.2f
            }
        }
        // people on the street just stumble out of the way
        for (p in peds) {
            if (!p.active) continue
            val dx = p.x - footX; val dz = p.z - footZ
            val d2 = dx * dx + dz * dz
            if (d2 < range * range && d2 > 1e-4f) {
                val d = sqrt(d2); p.dodgeX = dx / d * 1.8f; p.dodgeZ = dz / d * 1.8f; p.dodge = 1f; p.idle = 1.5f
            }
        }
        if (landed) { punchSeq++; lastHitHeavy = kick || chain == 2 }
    }

    fun debugGoons() { if (goons.none { it.active }) { goonTimer = 0f } }
    fun faceNearestGoon() {
        var bd = 1e9f
        for (g in goons) if (g.active && g.state != G_DOWN) {
            val dx = g.x - footX; val dz = g.z - footZ; val d = dx * dx + dz * dz
            if (d < bd) { bd = d; footYaw = atan2(-dx, -dz) }
        }
    }

    private var spawnX = 0f; private var spawnZ = 0f

    /** clear walk from (x0,z0) to (x1,z1): no building in between (sampled every 0.8 m) */
    private fun clearPath(x0: Float, z0: Float, x1: Float, z1: Float): Boolean {
        val dx = x1 - x0; val dz = z1 - z0; val len = sqrt(dx * dx + dz * dz)
        val n = (len / 0.8f).toInt().coerceAtLeast(1)
        for (i in 1 until n) {
            val f = i / n.toFloat()
            City.collide(x0 + dx * f, z0 + dz * f, 0.3f, tmp)
            if (tmp[0] * tmp[0] + tmp[1] * tmp[1] > 0.01f) return false
        }
        return true
    }

    /**
     * Where a thug appears: on open ground with a straight walk to the player, preferably in front of
     * them (so the fight is on screen). Falls back to any free spot nearby.
     */
    private fun pickSpawn(k: Int) {
        val fwd = footYaw + 3.1416f   // footYaw points the model; the player walks along -sin/-cos
        var fx = Float.NaN; var fz = 0f
        for (tryN in 0 until 24) {
            val spread = if (tryN < 10) 0.8f else if (tryN < 18) 1.9f else 3.1416f
            val a = fwd + (rng.nextFloat() * 2f - 1f) * spread + k * 0.35f
            val r = 9f + rng.nextFloat() * 6f
            val x = footX + sin(a) * r; val z = footZ + cos(a) * r
            City.collide(x, z, 0.35f, tmp)
            if (tmp[2] > 0f) continue
            if (fx.isNaN()) { fx = x; fz = z }
            if (clearPath(x, z, footX, footZ)) { spawnX = x; spawnZ = z; return }
        }
        if (fx.isNaN()) { val a = rng.nextFloat() * 6.283f; fx = footX + sin(a) * 12f; fz = footZ + cos(a) * 12f }
        spawnX = fx; spawnZ = fz
    }

    private fun spawnGoons() {
        val n = 1 + (if (koCount >= 3) 1 else 0) + (if (koCount >= 8) 1 else 0)
        var made = 0
        for (k in 0 until n) {
            val g = goons.firstOrNull { !it.active } ?: break
            pickSpawn(k)
            g.x = spawnX; g.z = spawnZ
            City.collide(g.x, g.z, 0.35f, tmp); g.x += tmp[0]; g.z += tmp[1]
            g.bestD = 1e9f; g.noProg = 0f; g.detour = 0f
            g.boss = koCount >= 5 && k == 0 && rng.nextFloat() < 0.35f
            g.maxHp = if (g.boss) 110f else 55f + rng.nextFloat() * 15f
            g.hp = g.maxHp; g.state = G_APPROACH; g.t = 0.6f + k * 0.4f; g.speed = 0f
            g.hurt = 0f; g.fall = 0f; g.fade = 1f; g.windup = 0f; g.strike = 0f
            g.look = rng.nextInt(4); g.active = true; made++
        }
        if (made > 0) {
            alertSeq++
            val fa = com.amin.racing3d.core.Lang.isFa
            val i = rng.nextInt(GOON_LINES_FA.size)
            line = if (fa) GOON_LINES_FA[i] else GOON_LINES_EN[i]
            lineSpeaker = if (fa) "آدم‌های تاج شب" else "Night Crown thugs"
            lineSeq++
        }
        goonTimer = 18f + rng.nextFloat() * 16f
    }

    // ------------------------------------------------------------------ traffic
    class Car {
        var active = false
        var type = 0
        var axis = 0           // 0 = travels along z on N-S line [line], 1 = along x on E-W line
        var line = 0
        var dir = 1            // +1 / -1 along the axis
        var lane = 0
        var s = 0f             // coordinate along the axis
        var speed = 0f
        var x = 0f; var z = 0f; var yaw = 0f
        var fx = 0f; var fz = -1f
        var len = 4.5f
        var r = 1f; var g = 1f; var b = 1f
        var brake = 0f
        var wheel = 0f
        var bump = 0f
        var honk = 0f
        // junction turn (quadratic Bézier)
        var turning = false
        var tT = 0f; var tLen = 1f
        var p0x = 0f; var p0z = 0f; var p1x = 0f; var p1z = 0f; var p2x = 0f; var p2z = 0f
        var nAxis = 0; var nLine = 0; var nDir = 1; var nLane = 0
        var signal = 0         // -1 left, +1 right while turning
        var nextNode = -1      // decided turn for the upcoming junction
        var nextChoice = 0     // 0 straight, -1 left, +1 right
    }

    val cars = Array(56) { Car() }
    var trafficTypes = 5

    private fun laneCoord(axis: Int, line: Int, dir: Int, lane: Int): Float {
        // right-hand traffic: heading +z → west of the line; heading -z → east; +x → south; -x → north
        val off = City.laneOffset(line, lane)
        val base = City.lineCoord(line)
        return if (axis == 0) base - dir * off else base + dir * off
    }

    private fun place(c: Car) {
        if (c.turning) return
        val lc = laneCoord(c.axis, c.line, c.dir, c.lane)
        if (c.axis == 0) { c.x = lc; c.z = c.s; c.fx = 0f; c.fz = c.dir.toFloat() }
        else { c.z = lc; c.x = c.s; c.fx = c.dir.toFloat(); c.fz = 0f }
        c.yaw = atan2(-c.fx, -c.fz)
    }

    /** light state for an approach along [axis] at junction (i, j): 0 green, 1 amber, 2 red */
    fun lightFor(i: Int, j: Int, axis: Int): Int {
        if (!City.hasLights(i, j)) return 0
        val cycle = 26f
        val t = (time + (i * 7 + j * 13) % 26) % cycle
        // 0..11 N-S green, 11..13 N-S amber, 13..24 E-W green, 24..26 E-W amber
        return if (axis == 0) when { t < 11f -> 0; t < 13f -> 1; else -> 2 }
        else when { t < 13f -> 2; t < 24f -> 0; else -> 1 }
    }

    private fun updateTraffic(dt: Float, scale: Float) {
        val want = (30 * scale).toInt().coerceIn(6, cars.size)
        var n = 0
        for (c in cars) if (c.active) n++
        var spawnTries = 2
        while (n < want && spawnTries-- > 0) if (spawnCar()) n++
        val px = if (onFoot) footX else x; val pz = if (onFoot) footZ else z
        for (c in cars) {
            if (!c.active) continue
            val dxp = c.x - px; val dzp = c.z - pz
            if (dxp * dxp + dzp * dzp > 320f * 320f) { c.active = false; continue }
            stepCar(c, dt)
        }
    }

    private fun spawnCar(): Boolean {
        val c = cars.firstOrNull { !it.active } ?: return false
        val px = if (onFoot) footX else x; val pz = if (onFoot) footZ else z
        val axis = rng.nextInt(2)
        val line: Int
        val s: Float
        val ang = rng.nextFloat() * 6.283f
        val dist = 90f + rng.nextFloat() * 170f
        val tx = px + cos(ang) * dist; val tz = pz + sin(ang) * dist
        if (axis == 0) { line = Math.round(tx / City.P).coerceIn(0, City.N); s = tz.coerceIn(5f, City.SIZE - 5f) }
        else { line = Math.round(tz / City.P).coerceIn(0, City.N); s = tx.coerceIn(5f, City.SIZE - 5f) }
        // not inside a junction box
        val rel = s - Math.round(s / City.P) * City.P
        if (abs(rel) < 14f) return false
        val dir = if (rng.nextBoolean()) 1 else -1
        val lane = rng.nextInt(City.lanesPerDir(line))
        // keep a gap to other cars in that lane
        for (o in cars) if (o.active && !o.turning && o.axis == axis && o.line == line && o.dir == dir && o.lane == lane && abs(o.s - s) < 16f) return false
        c.active = true; c.axis = axis; c.line = line; c.dir = dir; c.lane = lane; c.s = s
        c.turning = false; c.nextNode = -1; c.bump = 0f; c.honk = 0f; c.signal = 0
        c.type = rng.nextInt(trafficTypes)
        c.len = when (c.type) { 2 -> 5.2f; 3 -> 8f; 4 -> 11f; else -> 4.6f }
        c.speed = City.speedLimit(line) * 0.7f
        val pal = CAR_TINTS[rng.nextInt(CAR_TINTS.size)]
        c.r = pal[0]; c.g = pal[1]; c.b = pal[2]
        place(c)
        // never pop in right next to the player
        val dx = c.x - px; val dz = c.z - pz
        if (dx * dx + dz * dz < 60f * 60f) { c.active = false; return false }
        return true
    }

    private fun stepCar(c: Car, dt: Float) {
        c.bump = max(0f, c.bump - dt)
        c.honk = max(0f, c.honk - dt)
        if (c.turning) {
            // follow the curve at a calm turning speed
            c.speed += (min(7f, City.speedLimit(c.nLine) * 0.55f) - c.speed) * min(1f, 2f * dt)
            if (blockedAhead(c, 7f) < 6f) c.speed = max(0f, c.speed - 12f * dt)
            c.tT += c.speed * dt / c.tLen
            val t = min(1f, c.tT)
            val u = 1f - t
            val nx = u * u * c.p0x + 2 * u * t * c.p1x + t * t * c.p2x
            val nz = u * u * c.p0z + 2 * u * t * c.p1z + t * t * c.p2z
            val dx = nx - c.x; val dz = nz - c.z
            val dl = sqrt(dx * dx + dz * dz)
            if (dl > 1e-4f) { c.fx = dx / dl; c.fz = dz / dl; c.yaw = atan2(-c.fx, -c.fz) }
            c.x = nx; c.z = nz
            c.wheel += c.speed * dt / 0.33f
            if (c.tT >= 1f) {
                c.turning = false; c.axis = c.nAxis; c.line = c.nLine; c.dir = c.nDir; c.lane = c.nLane
                c.s = if (c.axis == 0) c.z else c.x
                c.signal = 0; c.nextNode = -1
                place(c)
            }
            c.brake = if (c.speed < 2f) 1f else 0f
            return
        }
        val limit = City.speedLimit(c.line) * (0.82f + (c.type % 3) * 0.06f)
        var target = limit
        // upcoming junction along the axis
        val nodeIdx = if (c.dir > 0) Math.floor((c.s / City.P).toDouble()).toInt() + 1 else Math.ceil((c.s / City.P).toDouble()).toInt() - 1
        val atEnd = nodeIdx < 0 || nodeIdx > City.N
        val nodeS = nodeIdx * City.P
        val crossHalf = if (atEnd) 0f else City.lineHalf(nodeIdx)
        val toEntry = (nodeS - c.s) * c.dir - crossHalf - 1.2f
        val i = if (c.axis == 0) c.line else nodeIdx
        val j = if (c.axis == 0) nodeIdx else c.line
        if (!atEnd && c.nextNode != nodeIdx) { c.nextNode = nodeIdx; c.nextChoice = chooseTurn(c, i, j) }
        if (!atEnd && toEntry > 0f) {
            val light = lightFor(i, j, c.axis)
            if (light == 2 || (light == 1 && toEntry > 6f)) target = min(target, max(0f, (toEntry - 1f) * 0.9f))
            if (c.nextChoice != 0) { target = min(target, max(6f, toEntry * 0.6f)); c.signal = if (toEntry < 40f) c.nextChoice else 0 }
        }
        // cars ahead and the player
        val gap = blockedAhead(c, 34f)
        if (gap < 34f) target = min(target, max(0f, (gap - 5.5f) * 0.85f))
        val pGap = playerAhead(c)
        if (pGap < 26f) { target = min(target, max(0f, (pGap - 6f) * 0.8f)); if (pGap < 12f && c.speed < 1f) c.honk = 0.6f }
        if (c.bump > 0f) target = 0f
        val acc = if (target > c.speed) 3.2f else 9f
        c.speed += (target - c.speed).coerceIn(-acc * dt, acc * dt * 1f)
        if (c.speed < 0f) c.speed = 0f
        c.brake = if (target < c.speed - 0.5f || c.speed < 0.3f) 1f else 0f
        c.s += c.speed * c.dir * dt
        c.wheel += c.speed * dt / 0.33f
        place(c)
        // entering the junction: start the turn (or keep straight)
        if (!atEnd && toEntry <= 0f && c.nextChoice != 0) startTurn(c, i, j, nodeIdx)
        // reached the ring end of a line (shouldn't happen with chooseTurn, but stay safe)
        if (c.s < -12f || c.s > City.SIZE + 12f) c.active = false
    }

    private fun chooseTurn(c: Car, i: Int, j: Int): Int {
        // options that stay inside the grid
        val canStraight = if (c.axis == 0) (j + c.dir) in 0..City.N else (i + c.dir) in 0..City.N
        // heading +z (south) right turn → heading -x (west); left → +x (east)
        val rightDir = if (c.axis == 0) -c.dir else c.dir
        val canRight = if (c.axis == 0) (i + rightDir) in 0..City.N else (j + rightDir) in 0..City.N
        val canLeft = if (c.axis == 0) (i - rightDir) in 0..City.N else (j - rightDir) in 0..City.N
        val r = rng.nextFloat()
        return when {
            canStraight && r < 0.58f -> 0
            canRight && (r < 0.8f || !canLeft) -> 1
            canLeft -> -1
            canRight -> 1
            else -> 0
        }
    }

    private fun startTurn(c: Car, i: Int, j: Int, nodeIdx: Int) {
        val choice = c.nextChoice
        val nAxis = 1 - c.axis
        val rightDir = if (c.axis == 0) -c.dir else c.dir
        val nDir = if (choice > 0) rightDir else -rightDir
        val nLine = if (c.axis == 0) j else i
        val nLane = if (choice > 0) City.lanesPerDir(nLine) - 1 else 0
        val crossLine = if (c.axis == 0) i else j   // our own line, now crossed by the new axis
        val exitS = City.lineCoord(crossLine) + nDir * (City.lineHalf(crossLine) + 1.2f)
        val laneN = laneCoord(nAxis, nLine, nDir, nLane)
        c.p0x = c.x; c.p0z = c.z
        if (nAxis == 0) { c.p2x = laneN; c.p2z = exitS } else { c.p2x = exitS; c.p2z = laneN }
        // control point: where the two lane lines cross
        if (c.axis == 0) { c.p1x = c.x; c.p1z = c.p2z } else { c.p1x = c.p2x; c.p1z = c.z }
        // approximate the length
        val l1 = sqrt((c.p1x - c.p0x) * (c.p1x - c.p0x) + (c.p1z - c.p0z) * (c.p1z - c.p0z))
        val l2 = sqrt((c.p2x - c.p1x) * (c.p2x - c.p1x) + (c.p2z - c.p1z) * (c.p2z - c.p1z))
        c.tLen = max(2f, (l1 + l2) * 0.85f)
        c.tT = 0f; c.turning = true
        c.nAxis = nAxis; c.nLine = nLine; c.nDir = nDir; c.nLane = nLane
        c.signal = choice
    }

    /** distance to the next car ahead on the same lane (or turning out in front), max [range] */
    private fun blockedAhead(c: Car, range: Float): Float {
        var best = range
        for (o in cars) {
            if (o === c || !o.active) continue
            val dx = o.x - c.x; val dz = o.z - c.z
            val along = dx * c.fx + dz * c.fz
            if (along <= 0f || along > best) continue
            val lat = abs(-dx * c.fz + dz * c.fx)
            if (lat < 1.8f) best = along
        }
        return best
    }

    private fun playerAhead(c: Car): Float {
        val rg = remoteAhead(c)
        val px = if (onFoot) footX else x; val pz = if (onFoot) footZ else z
        val dx = px - c.x; val dz = pz - c.z
        val along = dx * c.fx + dz * c.fz
        if (along <= 0f || along > 30f) {
            // also the parked car when walking
            return rg
        }
        val lat = abs(-dx * c.fz + dz * c.fx)
        val gap = min(rg, if (lat < 2.2f) along else 99f)
        if (onFoot) {
            val ex = x - c.x; val ez = z - c.z
            val a2 = ex * c.fx + ez * c.fz
            if (a2 > 0f && a2 < 30f && abs(-ex * c.fz + ez * c.fx) < 2.2f) return min(gap, a2)
        }
        return gap
    }

    /** traffic also brakes for the other players' cars (local multiplayer) */
    private fun remoteAhead(c: Car): Float {
        var best = 99f
        for (q in 0 until remoteCount) {
            val dx = remoteX[q] - c.x; val dz = remoteZ[q] - c.z
            val along = dx * c.fx + dz * c.fz
            if (along <= 0f || along > 30f) continue
            if (abs(-dx * c.fz + dz * c.fx) < 2.2f) best = min(best, along)
        }
        return best
    }

    // ------------------------------------------------------------------ pedestrians
    class Ped {
        var active = false
        var block = 0
        var u = 0f
        var dir = 1
        var speed = 1.3f
        var phase = 0f
        var x = 0f; var z = 0f; var yaw = 0f
        var shirt = 0; var pants = 0; var skin = 0; var hair = 0
        var idle = 0f
        var dodge = 0f; var dodgeX = 0f; var dodgeZ = 0f
        var scale = 1f
        var talk = 0f
    }
    val peds = Array(44) { Ped() }

    private fun updatePeds(dt: Float, scale: Float) {
        val want = (30 * scale).toInt().coerceIn(4, peds.size)
        var n = 0
        for (p in peds) if (p.active) n++
        if (n < want) spawnPed()
        val px = if (onFoot) footX else x; val pz = if (onFoot) footZ else z
        val carFast = !onFoot && abs(speed) > 3f
        for (p in peds) {
            if (!p.active) continue
            val dx = p.x - px; val dz = p.z - pz
            if (dx * dx + dz * dz > 210f * 210f) { p.active = false; continue }
            val b = City.blocks[p.block]
            val w = (b.x1 - b.x0) - City.SW * 1.1f; val d = (b.z1 - b.z0) - City.SW * 1.1f
            val per = 2f * (w + d)
            if (p.idle > 0f) { p.idle -= dt; p.talk = max(0f, p.talk - dt) }
            else {
                p.u = (p.u + p.dir * p.speed * dt + per) % per
                p.phase += p.speed * dt * 2.1f
                if (rng.nextFloat() < dt * 0.04f) { p.idle = 2f + rng.nextFloat() * 4f; p.talk = if (rng.nextBoolean()) p.idle else 0f }
            }
            val m = City.SW * 0.55f
            val ox = b.x0 + m; val oz = b.z0 + m
            var u = p.u
            var nx: Float; var nz: Float; var hx: Float; var hz: Float
            if (u < w) { nx = ox + u; nz = oz; hx = 1f; hz = 0f }
            else if (u < w + d) { u -= w; nx = ox + w; nz = oz + u; hx = 0f; hz = 1f }
            else if (u < 2 * w + d) { u -= w + d; nx = ox + w - u; nz = oz + d; hx = -1f; hz = 0f }
            else { u -= 2 * w + d; nx = ox; nz = oz + d - u; hx = 0f; hz = -1f }
            if (p.dir < 0) { hx = -hx; hz = -hz }
            // jump clear of a car coming at them (never run over)
            val cx = nx + p.dodgeX * p.dodge; val cz = nz + p.dodgeZ * p.dodge
            val ex = cx - x; val ez = cz - z
            if (carFast && ex * ex + ez * ez < 5.5f * 5.5f && p.dodge < 0.1f) {
                // dodge towards the lot (away from the street)
                val inx = b.cx - nx; val inz = b.cz - nz
                val il = sqrt(inx * inx + inz * inz).coerceAtLeast(0.1f)
                p.dodgeX = inx / il * 2.6f; p.dodgeZ = inz / il * 2.6f; p.dodge = 1f
                p.idle = 1.2f
            }
            if (p.dodge > 0f && p.idle <= 0f) p.dodge = max(0f, p.dodge - dt * 0.5f)
            p.x = nx + p.dodgeX * p.dodge; p.z = nz + p.dodgeZ * p.dodge
            p.yaw = atan2(-hx, -hz)
        }
    }

    private fun spawnPed() {
        val p = peds.firstOrNull { !it.active } ?: return
        val px = if (onFoot) footX else x; val pz = if (onFoot) footZ else z
        val bi = ((px / City.P).toInt() + rng.nextInt(5) - 2).coerceIn(0, City.N - 1)
        val bj = ((pz / City.P).toInt() + rng.nextInt(5) - 2).coerceIn(0, City.N - 1)
        val b = City.blocks[bj * City.N + bi]
        if (b.district == City.D_WATER || b.district == City.D_INDUSTRIAL && rng.nextFloat() < 0.7f) return
        p.active = true; p.block = bj * City.N + bi
        val w = (b.x1 - b.x0) - City.SW * 1.1f; val d = (b.z1 - b.z0) - City.SW * 1.1f
        p.u = rng.nextFloat() * 2f * (w + d)
        p.dir = if (rng.nextBoolean()) 1 else -1
        p.speed = 1.05f + rng.nextFloat() * 0.6f
        p.shirt = rng.nextInt(10); p.pants = rng.nextInt(6); p.skin = rng.nextInt(4); p.hair = rng.nextInt(5)
        p.scale = 0.92f + rng.nextFloat() * 0.14f
        p.idle = 0f; p.dodge = 0f; p.phase = rng.nextFloat() * 6f
        p.x = b.x0; p.z = b.z0
    }

    // ------------------------------------------------------------------ city run (checkpoints)
    /** checkpoint run (City Run mode and the city story missions): kerb road points in order */
    var runOn = false; private set
    val runPts = FloatArray(5 * MAX_RUN)
    var runCount = 0; private set
    var runIndex = 0; private set
    /** Manhattan length of the whole course from the start (sets the time limit) */
    var runLength = 0f; private set
    /** bumps every time a checkpoint is reached */
    var runSeq = 0; private set
    val runDone: Boolean get() = runOn && runIndex >= runCount

    /**
     * Builds a course of [n] checkpoints, each 260..640 m (by road) after the previous one, starting
     * from the car. The same [seed] gives the same course (story missions are repeatable).
     */
    fun startRun(n: Int, seed: Long) {
        val r = java.util.Random(seed)
        runCount = n.coerceIn(1, MAX_RUN); runIndex = 0; runLength = 0f; runOn = true
        var px = x; var pz = z
        val q = FloatArray(5)
        for (i in 0 until runCount) {
            var best = -1f
            for (attempt in 0 until 40) {
                City.kerbPoint(r, q)
                val d = abs(q[3] - px) + abs(q[4] - pz)
                // in range and not doubling back onto an earlier checkpoint
                var nearOld = false
                for (k in 0 until i) if (abs(runPts[k * 5 + 3] - q[3]) + abs(runPts[k * 5 + 4] - q[4]) < 150f) nearOld = true
                if (d in 260f..640f && !nearOld) { System.arraycopy(q, 0, runPts, i * 5, 5); best = d; break }
                if (best < 0f || abs(d - 450f) < abs(best - 450f)) { System.arraycopy(q, 0, runPts, i * 5, 5); best = d }
            }
            runLength += abs(runPts[i * 5 + 3] - px) + abs(runPts[i * 5 + 4] - pz)
            px = runPts[i * 5 + 3]; pz = runPts[i * 5 + 4]
        }
        routeLen = 0; routeT = 0f
    }

    fun runTargetX(): Float = runPts[runIndex.coerceAtMost(runCount - 1) * 5 + 3]
    fun runTargetZ(): Float = runPts[runIndex.coerceAtMost(runCount - 1) * 5 + 4]

    private fun updateRun(dt: Float) {
        if (!runOn || runIndex >= runCount) return
        val tx = runTargetX(); val tz = runTargetZ()
        updateRoute(dt, tx, tz)
        val dx = x - tx; val dz = z - tz
        // drive through: no need to stop, but on foot does not count
        if (!onFoot && dx * dx + dz * dz < RUN_RADIUS * RUN_RADIUS) {
            runIndex++; runSeq++; routeLen = 0; routeT = 0f
        }
    }

    /**
     * Current navigation target for the minimap, the route arrow and the 3D marker:
     * 0 none, 1 taxi pick-up, 2 taxi drop-off, 3 run checkpoint. Writes it into [navX] / [navZ].
     */
    var navX = 0f; private set
    var navZ = 0f; private set
    fun nav(): Int {
        if (runOn && runIndex < runCount) { navX = runTargetX(); navZ = runTargetZ(); return 3 }
        return when (taxiState) {
            TAXI_PICKUP -> { navX = pick[3]; navZ = pick[4]; 1 }
            TAXI_RIDING -> { navX = drop[3]; navZ = drop[4]; 2 }
            else -> 0
        }
    }

    // ------------------------------------------------------------------ taxi jobs
    var taxiEnabled = false
    var taxiState = TAXI_OFF; private set
    var fareMul = 1f
    /** pick-up: passenger spot (x, z, yaw) and the kerb-side stopping point; drop-off point */
    val pick = FloatArray(5)
    val drop = FloatArray(5)
    var paxType = 0; private set
    var paxName = 0; private set
    var paxShirt = 0; private set
    var paxPants = 0; private set
    var paxX = 0f; private set
    var paxZ = 0f; private set
    var paxYaw = 0f; private set
    var paxWalk = 0f; private set
    var paxPhase = 0f; private set
    var paxWave = 0f; private set
    var offerTimer = 0f; private set
    var stateTimer = 0f; private set
    var rideLimit = 60f; private set
    var rideDist = 0f; private set
    var fareEstimate = 0; private set
    var lastFare = 0; private set
    var lastTip = 0; private set
    var lastStars = 0f; private set
    var rating = 5f; private set
    private var rideHits = 0
    private var rideDriftT = 0f
    private var hitSeqAtStart = 0
    private var midLineDone = false
    var rides = 0; private set
    var earned = 0; private set
    var ratingSum = 0f; private set
    /** completed rides before this session (rank / premium jobs) */
    var careerRides = 0
    /** subtitles for the HUD: text + sequence */
    var line = ""; private set
    var lineSeq = 0; private set
    var lineSpeaker = ""; private set
    var payoutSeq = 0; private set
    /** route over junctions for the current target */
    val route = IntArray(48)
    var routeLen = 0; private set
    private var routeT = 0f
    var routeDist = 0f; private set

    fun taxiReset() {
        taxiState = if (taxiEnabled) TAXI_SEARCH else TAXI_OFF
        stateTimer = 3f; routeLen = 0; rides = 0; earned = 0; ratingSum = 0f
    }

    fun setTaxi(on: Boolean) {
        // a City Run uses the route planner for its checkpoints: no taxi shift on top
        if (on && runOn) return
        taxiEnabled = on
        if (!on) { taxiState = TAXI_OFF; routeLen = 0 }
        else if (taxiState == TAXI_OFF) { taxiState = TAXI_SEARCH; stateTimer = 2.5f }
    }

    /** debug / screenshot builds: 1 = an offer on screen, 2 = heading to the pick-up, 3 = ride in progress */
    fun debugTaxi(stage: Int) {
        setTaxi(true)
        makeOffer()
        if (stage >= 2) acceptOffer()
        if (stage >= 3) { paxX = x; paxZ = z; startRide() }
    }

    fun acceptOffer() { if (taxiState == TAXI_OFFER) { taxiState = TAXI_PICKUP; stateTimer = 0f; say(0); routeT = 0f } }
    fun declineOffer() { if (taxiState == TAXI_OFFER) { taxiState = TAXI_SEARCH; stateTimer = 4f } }

    /** premium tier unlocked by experience: 0 standard, 1 comfort (25 rides), 2 VIP (60 rides) */
    fun tier(): Int = when { careerRides + rides >= 60 -> 2; careerRides + rides >= 25 -> 1; else -> 0 }

    private fun updateTaxi(dt: Float) {
        if (taxiState == TAXI_OFF) return
        stateTimer -= dt
        val cx = x; val cz = z
        when (taxiState) {
            TAXI_SEARCH -> if (stateTimer <= 0f) makeOffer()
            TAXI_OFFER -> { offerTimer -= dt; if (offerTimer <= 0f) { taxiState = TAXI_SEARCH; stateTimer = 3f } }
            TAXI_PICKUP -> {
                paxWave = 0.5f + 0.5f * sin(time * 5f)
                updateRoute(dt, pick[3], pick[4])
                val dx = cx - pick[3]; val dz = cz - pick[4]
                if (!onFoot && dx * dx + dz * dz < 9f * 9f && abs(speed) < 2f) {
                    taxiState = TAXI_BOARDING; stateTimer = 2.4f; paxWave = 0f
                }
            }
            TAXI_BOARDING -> {
                // passenger walks to the rear door
                val tx = x + cos(yaw) * 1.2f; val tz = z - sin(yaw) * 1.2f
                val dx = tx - paxX; val dz = tz - paxZ
                val d = sqrt(dx * dx + dz * dz)
                if (d > 0.3f) { paxX += dx / d * min(d, 1.9f * dt); paxZ += dz / d * min(d, 1.9f * dt); paxYaw = atan2(-dx, -dz); paxWalk = 1f; paxPhase += dt * 4f }
                if (stateTimer <= 0f || d < 0.35f) startRide()
            }
            TAXI_RIDING -> {
                updateRoute(dt, drop[3], drop[4])
                if (lastHitCheck()) { rideHits++; rating = max(1f, rating - 0.6f); say(3) }
                if (drifting) rideDriftT += dt
                if (!midLineDone && routeDist < rideDist * 0.55f) { midLineDone = true; say(1) }
                val dx = cx - drop[3]; val dz = cz - drop[4]
                if (dx * dx + dz * dz < 9f * 9f && abs(speed) < 2f) finishRide()
            }
            TAXI_PAID -> if (stateTimer <= 0f) { taxiState = TAXI_SEARCH; stateTimer = 5f + rng.nextFloat() * 4f }
        }
    }

    private fun lastHitCheck(): Boolean {
        if (hitSeq != hitSeqAtStart) { hitSeqAtStart = hitSeq; return lastImpact > 6f }
        return false
    }

    private fun makeOffer() {
        // a pick-up 120..520 m away by road
        for (attempt in 0 until 12) {
            City.kerbPoint(rng, pick)
            val d = abs(pick[3] - x) + abs(pick[4] - z)
            if (d in 120f..520f) break
        }
        for (attempt in 0 until 16) {
            City.kerbPoint(rng, drop)
            val d = abs(drop[3] - pick[3]) + abs(drop[4] - pick[4])
            if (d in 260f..1300f) break
        }
        val t = tier()
        paxType = if (t == 2 && rng.nextFloat() < 0.35f) PAX_VIP else rng.nextInt(PAX_TYPES - 1)
        paxName = rng.nextInt(16)
        paxShirt = rng.nextInt(10); paxPants = rng.nextInt(6)
        rideDist = abs(drop[3] - pick[3]) + abs(drop[4] - pick[4])
        val tierMul = floatArrayOf(1f, 1.25f, 1.6f)[t] * (if (paxType == PAX_VIP) 1.6f else 1f)
        fareEstimate = ((45f + rideDist * 0.11f) * fareMul * tierMul).toInt()
        paxX = pick[0]; paxZ = pick[1]; paxYaw = pick[2]; paxWalk = 0f
        taxiState = TAXI_OFFER; offerTimer = 18f
    }

    private fun startRide() {
        taxiState = TAXI_RIDING
        rideLimit = rideDist / (if (paxType == PAX_HURRY) 11f else 8.5f) + 28f
        stateTimer = rideLimit
        rideHits = 0; rideDriftT = 0f; hitSeqAtStart = hitSeq; midLineDone = false
        rating = 5f; routeT = 0f
        say(0)
    }

    private fun finishRide() {
        val used = rideLimit - stateTimer
        var stars = 5f - rideHits * 0.6f
        if (stateTimer < 0f) stars -= 1.2f + min(1.5f, -stateTimer / 30f)
        when (paxType) {
            PAX_THRILL -> stars += min(1f, rideDriftT * 0.25f)                // loves a slide
            PAX_ELDER, PAX_VIP -> stars -= min(2f, rideDriftT * 0.5f)        // hates it
            else -> stars -= min(1f, rideDriftT * 0.2f)
        }
        if (paxType == PAX_HURRY && used < rideLimit * 0.7f) stars += 0.5f
        stars = stars.coerceIn(1f, 5f)
        lastStars = stars
        val tierMul = floatArrayOf(1f, 1.25f, 1.6f)[tier()] * (if (paxType == PAX_VIP) 1.6f else 1f)
        lastFare = ((45f + rideDist * 0.11f) * fareMul * tierMul * (if (stateTimer < 0f) 0.75f else 1f)).toInt()
        lastTip = when { stars >= 4.6f -> (lastFare * 0.2f).toInt(); stars >= 4f -> (lastFare * 0.1f).toInt(); else -> 0 }
        if (paxType == PAX_HURRY && used < rideLimit * 0.7f) lastTip += (lastFare * 0.15f).toInt()
        rides++; earned += lastFare + lastTip; ratingSum += stars
        payoutSeq++
        say(2)
        taxiState = TAXI_PAID; stateTimer = 4f; routeLen = 0
        // passenger steps out on the kerb
        paxX = drop[0]; paxZ = drop[1]; paxWalk = 0f
    }

    private fun updateRoute(dt: Float, tx: Float, tz: Float) {
        routeT -= dt
        if (routeT <= 0f || routeLen == 0) {
            routeT = 1f
            // heading-aware start: plan from the junction ahead unless turning back is really shorter
            routeLen = City.route(x, z, tx, tz, route, if (onFoot) Float.NaN else yaw)
            // the nearest junction may be one we just drove through: when the car is already on the
            // street between the first two route junctions, start from the second (no U-turn arrow)
            while (routeLen >= 1) {
                val ax = City.nodeX(route[0]); val az = City.nodeZ(route[0])
                // the last junction is followed by the target itself
                val bx = if (routeLen >= 2) City.nodeX(route[1]) else tx
                val bz = if (routeLen >= 2) City.nodeZ(route[1]) else tz
                if (routeLen == 1 && abs(ax - bx) > 14f && abs(az - bz) > 14f) break
                val between = if (abs(ax - bx) < 1f) abs(x - ax) < 14f && (z - az) * (z - bz) <= 0f
                              else abs(z - az) < 14f && (x - ax) * (x - bx) <= 0f
                if (!between) break
                System.arraycopy(route, 1, route, 0, routeLen - 1); routeLen--
            }
        }
        // remaining distance: to the first junction, along the route, then to the target
        var d = 0f
        if (routeLen > 0) {
            d += abs(City.nodeX(route[0]) - x) + abs(City.nodeZ(route[0]) - z)
            for (k in 1 until routeLen) d += abs(City.nodeX(route[k]) - City.nodeX(route[k - 1])) + abs(City.nodeZ(route[k]) - City.nodeZ(route[k - 1]))
            d += abs(tx - City.nodeX(route[routeLen - 1])) + abs(tz - City.nodeZ(route[routeLen - 1]))
            // when the target is closer than the first junction, go straight there
            val direct = abs(tx - x) + abs(tz - z)
            if (direct < d * 0.6f) d = direct
        } else d = abs(tx - x) + abs(tz - z)
        routeDist = d
    }

    private fun say(kind: Int) {
        val fa = com.amin.racing3d.core.Lang.isFa
        val lines = (if (fa) PAX_LINES_FA else PAX_LINES_EN)[paxType.coerceIn(0, PAX_TYPES - 1)]
        line = lines[kind.coerceIn(0, lines.size - 1)]
        lineSpeaker = (if (fa) PAX_NAMES_FA else PAX_NAMES_EN)[paxName % PAX_NAMES_FA.size]
        lineSeq++
    }

    companion object {
        const val MAX_RUN = 10
        const val RUN_RADIUS = 12f
        const val G_APPROACH = 0
        const val G_WINDUP = 1
        const val G_RECOVER = 2
        const val G_STUN = 3
        const val G_DOWN = 4
        const val G_FLEE = 5
        val GOON_LINES_FA = arrayOf("شاهین سلام رسوند. پیاده شدی؟ اشتباه کردی.", "این‌جا محلهٔ ماست، راننده.", "ماشینت قشنگه… حیف که دیگه مال تو نیست.", "تاج شب هیچ‌وقت فراموش نمی‌کنه.")
        val GOON_LINES_EN = arrayOf("Shahin says hi. Got out of your car? Bad idea.", "This is our block, driver.", "Nice car… shame it won't be yours much longer.", "The Night Crown never forgets.")

        const val TAXI_OFF = 0
        const val TAXI_SEARCH = 1
        const val TAXI_OFFER = 2
        const val TAXI_PICKUP = 3
        const val TAXI_BOARDING = 4
        const val TAXI_RIDING = 5
        const val TAXI_PAID = 6

        const val PAX_OFFICE = 0
        const val PAX_STUDENT = 1
        const val PAX_TOURIST = 2
        const val PAX_ELDER = 3
        const val PAX_HURRY = 4
        const val PAX_THRILL = 5
        const val PAX_CHATTY = 6
        const val PAX_VIP = 7
        const val PAX_TYPES = 8

        val CAR_TINTS = arrayOf(floatArrayOf(0.92f, 0.92f, 0.94f), floatArrayOf(0.12f, 0.13f, 0.15f), floatArrayOf(0.62f, 0.64f, 0.68f),
            floatArrayOf(0.7f, 0.12f, 0.12f), floatArrayOf(0.14f, 0.28f, 0.6f), floatArrayOf(0.85f, 0.7f, 0.25f), floatArrayOf(0.25f, 0.45f, 0.3f),
            floatArrayOf(0.95f, 0.95f, 0.95f), floatArrayOf(0.4f, 0.42f, 0.46f))

        val PAX_NAMES_FA = arrayOf("آرش", "مینا", "کاوه", "ترانه", "بهرام", "سارا", "پیمان", "نگار", "فرهاد", "لاله", "هومن", "شیوا", "رامین", "آیدا", "خانم صدری", "آقای نیک‌نام")
        val PAX_NAMES_EN = arrayOf("Arash", "Mina", "Kaveh", "Taraneh", "Bahram", "Sara", "Peyman", "Negar", "Farhad", "Laleh", "Houman", "Shiva", "Ramin", "Aida", "Mrs. Sadri", "Mr. Niknam")
        val PAX_TYPE_FA = arrayOf("کارمند", "دانشجو", "گردشگر", "سالمند", "عجله دارد", "عاشق هیجان", "پرحرف", "VIP")
        val PAX_TYPE_EN = arrayOf("Office worker", "Student", "Tourist", "Senior", "In a hurry", "Thrill seeker", "Chatty", "VIP")

        // per type: board, half-way, arrival, after a crash
        val PAX_LINES_FA = arrayOf(
            arrayOf("سلام، لطفاً برو همون آدرس. جلسه دارم.", "امروز ترافیک بدتر از همیشه‌ست، نه؟", "مرسی، به‌موقع رسیدم. روز خوبی داشته باشی.", "هی! آروم‌تر، لپ‌تاپم روی پامه!"),
            arrayOf("سلام! با کرایه‌ی دانشجویی حساب می‌کنی؟ شوخی کردم.", "امتحان فردا رو اصلاً نخوندم...", "دمت گرم! همین‌جا پیاده می‌شم.", "وای! قلبم اومد تو دهنم."),
            arrayOf("سلام، اولین بارمه میام گلرخ. شهر قشنگیه!", "اون برج‌ها رو ببین! شب‌ها چراغونی‌ان؟", "ممنون، حتماً به دوستام می‌گم تاکسی‌های اینجا عالی‌ان.", "اوه! اینجا همیشه این‌طوری رانندگی می‌کنن؟"),
            arrayOf("سلام پسرم. یواش برو، عجله‌ای نیست.", "قدیم‌ها اینجا همه‌اش باغ بود...", "خیر ببینی، خدا حفظت کنه.", "ای وای! مواظب باش جوون!"),
            arrayOf("سریع! ده دقیقه دیگه پروازم می‌پره!", "از اون خیابون فرعی برو، زودتره!", "رسیدیم؟ عالیه، بقیه‌اش مال خودت!", "عیب نداره، فقط برو، برو!"),
            arrayOf("شنیدم تو این شهر بهترین دریفت‌کاری. نشونم بده!", "یه سُر دیگه! یالا!", "این بهترین سفر عمرم بود!", "هاها! این هم جزو هیجانش بود."),
            arrayOf("سلام! می‌دونستی پل‌سنگی صد سال پیش ساخته شده؟", "...و بعد پسرعموم گفت بیا کافه باز کنیم، باورت میشه؟", "وای چه زود گذشت! کلی حرف زدیم.", "اوه! خب... داشتم چی می‌گفتم؟"),
            arrayOf("عصر بخیر. لطفاً با دقت رانندگی کنید.", "امیدوارم سرعتتون مناسب باشه.", "رضایت‌بخش بود. انعامتون رو گذاشتم.", "این قابل قبول نیست.")
        )
        val PAX_LINES_EN = arrayOf(
            arrayOf("Hi, to that address please. I have a meeting.", "Traffic's worse than usual today, isn't it?", "Thanks, right on time. Have a good day.", "Hey! Easy, my laptop is on my lap!"),
            arrayOf("Hi! Student discount? Just kidding.", "I haven't studied for tomorrow's exam at all...", "Legend! I'll hop out here.", "Whoa! My heart just jumped."),
            arrayOf("Hello, it's my first time in Golrokh. Pretty city!", "Look at those towers! Are they lit at night?", "Thanks, I'll tell my friends the taxis here are great.", "Oh! Does everyone drive like this here?"),
            arrayOf("Hello dear. Take it slow, no rush.", "This was all orchards when I was young...", "Bless you, take care.", "Oh my! Careful, young one!"),
            arrayOf("Quick! My flight leaves in ten minutes!", "Take that side street, it's faster!", "Are we there? Great, keep the change!", "Never mind, just go, go!"),
            arrayOf("Heard you're the best drifter in town. Show me!", "One more slide! Come on!", "Best ride of my life!", "Haha! That's part of the fun."),
            arrayOf("Hi! Did you know Stonebridge was built a century ago?", "...and then my cousin said let's open a café, can you believe it?", "Wow, that went fast! We talked so much.", "Oh! Well... where was I?"),
            arrayOf("Good evening. Please drive with care.", "I trust your speed is appropriate.", "Satisfactory. I've left you a tip.", "That is not acceptable.")
        )
    }
}
