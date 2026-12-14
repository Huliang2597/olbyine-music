// Copyright (c) 2026 chthollyphile (folia-major, AGPL-3.0) — Kotlin port for olbyine, AGPL-3.0.
// 町景场景里会动的小东西：路过的车（actors/traffic.ts + schedules.ts）、门口的旗（actors/nobori.ts）、
// 路灯的光柱（fx/lightCones.ts）、井盖和屋顶空调冒的白气（fx/steam.ts）。
// 车身的圆角盒子换成直角盒子；车轮是素圆柱，转不转看不出来，所以不转。
package com.olbyine.music.ui.lyricfx

import android.opengl.GLES30
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

// ---------------------------------------------------------------------------------------------
// 车

internal class MachiLane(val fromX: Float, val fromZ: Float, val toX: Float, val toZ: Float) {
    val length get() = hypot(toX - fromX, toZ - fromZ)
}

internal class MachiCarPass(val lane: Int, val distance: Float, val colorIndex: Int)

internal val MACHI_CAR_COLORS = listOf("#e8eaee", "#aeb5bf", "#25292f", "#22385f", "#b8322e", "#f0c23a").map(MachiColor::hex)
internal const val MACHI_TAXI_INDEX = 5
private const val MACHI_CAR_SPEED = 6.5f
private const val CAR_WINDOW = 9.5f

private fun machiHash01(seed: Int, index: Int, salt: Int): Float {
    val a = (seed + (index + 1) * 97) xor salt
    val m = ((a.toLong() and 0xffffffffL) * 2654435761L) and 0xffffffffL
    return (m / 4294967296.0).toFloat()
}

/** schedules.ts 的 resolveMachiCar：每 9.5 秒一个窗口，按概率来一辆，走完一条车道。 */
internal fun machiCarPass(time: Float, seed: String, lanes: List<MachiLane>, chance: Float): MachiCarPass? {
    if (lanes.isEmpty()) return null
    val key = fxHash("car:$seed")
    val window = kotlin.math.floor(time / CAR_WINDOW).toInt()
    for (index in intArrayOf(window, window - 1)) {
        if (machiHash01(key, index, 0x11) > chance) continue
        val start = index * CAR_WINDOW + machiHash01(key, index, 0x22) * (CAR_WINDOW * .5f)
        val local = time - start
        val lane = (machiHash01(key, index, 0x33) * lanes.size).toInt().coerceIn(0, lanes.size - 1)
        if (local < 0 || local > lanes[lane].length / MACHI_CAR_SPEED) continue
        return MachiCarPass(lane, local * MACHI_CAR_SPEED, (machiHash01(key, index, 0x44) * 1000).toInt())
    }
    return null
}

/** 车（本地坐标，车头朝 +x）：车身、车厢、车顶、前灯、尾灯、四个轮子。出租车顶灯另画。 */
internal fun buildMachiCar(geo: MachiGeo, slots: MachiSlots, taxiLamp: MachiGeo) {
    val body = slots.slot("car:body", "white")
    val glass = slots.slot("car:glass", "rubber")
    val rubber = slots.toon("rubber")
    val head = slots.glow("carHead", "streetLight", 3.2f)
    val tail = slots.glow("carTail", "stopRed", 2.6f)
    geo.box(body, 3.3f, .56f, 1.46f, 0f, .5f, 0f)
    geo.box(glass, 1.92f, .5f, 1.32f, -.22f, 1.02f, 0f)
    geo.box(body, 1.78f, .08f, 1.36f, -.22f, 1.3f, 0f)
    for (side in intArrayOf(-1, 1)) {
        geo.box(head, .06f, .13f, .32f, 1.64f, .6f, side * .48f)
        geo.box(tail, .06f, .12f, .26f, -1.64f, .64f, side * .52f)
    }
    for (w in listOf(floatArrayOf(1.05f, .66f), floatArrayOf(1.05f, -.66f), floatArrayOf(-1.05f, .66f), floatArrayOf(-1.05f, -.66f))) {
        geo.group(w[0], .27f, w[1], rx = (PI / 2).toFloat()) { geo.cylinder(rubber, .27f, .27f, .2f, 14) }
    }
    taxiLamp.box(slots.glow("taxiLamp", "white", 1f), .36f, .14f, .2f, -.2f, 1.41f, 0f)
}

// ---------------------------------------------------------------------------------------------
// 旗

internal object MachiFlag {
    const val WIDTH = .46f
    const val HEIGHT = 1.5f
    const val BOTTOM = .62f
    const val SEG_X = 10
    const val SEG_Y = 4
}

internal class MachiFlagSpot(val x: Float, val y: Float, val z: Float, val rotY: Float)

/** 旗杆、横杆、底座（静态，写进一条单独的实体流）。 */
internal fun buildMachiFlagPoles(geo: MachiGeo, slots: MachiSlots, spots: List<MachiFlagSpot>) {
    val white = slots.toon("white")
    val metal = slots.toon("darkMetal")
    val poleH = MachiFlag.BOTTOM + MachiFlag.HEIGHT + .12f
    for (s in spots) geo.group(s.x, s.y, s.z, ry = s.rotY) {
        geo.group(0f, poleH / 2, 0f) { geo.cylinder(white, .018f, .022f, poleH, 6) }
        geo.group(MachiFlag.WIDTH / 2, MachiFlag.BOTTOM + MachiFlag.HEIGHT + .01f, 0f, rz = (PI / 2).toFloat()) {
            geo.cylinder(white, .012f, .012f, MachiFlag.WIDTH + .04f, 5)
        }
        geo.group(0f, .06f, 0f) { geo.cylinder(metal, .14f, .16f, .12f, 10) }
    }
}

/** 一面旗的布：按 nobori.ts 的波动算顶点，写成招牌格式（位置 3、法线 3、uv 2），两个三角一格。 */
internal fun writeMachiFlagCloth(out: FloatArray, offset: Int, s: MachiFlagSpot, phase: Float, time: Float, wind: Float): Int {
    val nx = MachiFlag.SEG_X; val ny = MachiFlag.SEG_Y
    val cy = cos(s.rotY); val sy = sin(s.rotY)
    // three 的 rotation.y：x' = x cos + z sin，z' = -x sin + z cos
    val nWx = sy; val nWz = cy
    fun put(o: Int, i: Int, j: Int): Int {
        val u = i.toFloat() / nx; val v = j.toFloat() / ny
        val px = u * MachiFlag.WIDTH; val py = v * MachiFlag.HEIGHT
        val wave = sin(px * 7f - time * (3.2f + wind * 2f) + phase + py * 1.3f) + .4f * sin(px * 13f - time * 5.1f + phase * 1.7f)
        val lz = wave * u * (.035f + .05f * wind)
        val lx = px - kotlin.math.abs(wave) * u * .012f
        val ly = py + MachiFlag.BOTTOM
        out[o] = s.x + lx * cy + lz * sy
        out[o + 1] = s.y + ly
        out[o + 2] = s.z - lx * sy + lz * cy
        out[o + 3] = nWx; out[o + 4] = 0f; out[o + 5] = nWz
        out[o + 6] = u; out[o + 7] = v
        return o + 8
    }
    var o = offset
    for (j in 0 until ny) for (i in 0 until nx) {
        o = put(o, i, j); o = put(o, i + 1, j); o = put(o, i + 1, j + 1)
        o = put(o, i, j); o = put(o, i + 1, j + 1); o = put(o, i, j + 1)
    }
    return o
}

internal const val MACHI_FLAG_VERTS = MachiFlag.SEG_X * MachiFlag.SEG_Y * 6

// ---------------------------------------------------------------------------------------------
// 光柱、白气

internal class MachiCone(val apex: FloatArray, val target: FloatArray, val radius: Float, val gain: Float)

/** 开口圆锥（ConeGeometry，20 段），顶点在 apex，底圆在 target：位置 3、法线 3、v 1、增益 1。 */
internal fun buildMachiCones(cones: List<MachiCone>): FloatArray {
    val out = ArrayList<Float>()
    val seg = 20
    for (c in cones) {
        val dx = c.target[0] - c.apex[0]; val dy = c.target[1] - c.apex[1]; val dz = c.target[2] - c.apex[2]
        val h = sqrt(dx * dx + dy * dy + dz * dz)
        val ax = dx / h; val ay = dy / h; val az = dz / h
        // 底面上两条正交轴
        var ux = -az; var uz = ax; var uy = 0f
        var ul = sqrt(ux * ux + uz * uz)
        if (ul < 1e-4f) { ux = 1f; uy = 0f; uz = 0f; ul = 1f }
        ux /= ul; uz /= ul
        val wx = ay * uz - az * uy; val wy = az * ux - ax * uz; val wz = ax * uy - ay * ux
        val slope = c.radius / h
        fun rim(a: Float): FloatArray {
            val ca = cos(a); val sa = sin(a)
            val rx = ux * ca + wx * sa; val ry = uy * ca + wy * sa; val rz = uz * ca + wz * sa
            // 侧面法线：径向往外，朝顶点方向偏 slope
            var nx = rx - ax * slope; var ny = ry - ay * slope; var nz = rz - az * slope
            val nl = sqrt(nx * nx + ny * ny + nz * nz); nx /= nl; ny /= nl; nz /= nl
            return floatArrayOf(c.target[0] + rx * c.radius, c.target[1] + ry * c.radius, c.target[2] + rz * c.radius, nx, ny, nz)
        }
        for (i in 0 until seg) {
            val a0 = i.toFloat() / seg * 2 * PI.toFloat(); val a1 = (i + 1).toFloat() / seg * 2 * PI.toFloat()
            val r0 = rim(a0); val r1 = rim(a1)
            val am = (a0 + a1) / 2
            val tip = rim(am)
            fun v(p: FloatArray, pos: FloatArray?, vv: Float) {
                val q = pos ?: p
                out += q[0]; out += q[1]; out += q[2]; out += p[3]; out += p[4]; out += p[5]; out += vv; out += c.gain
            }
            v(r0, null, 0f); v(r1, null, 0f); v(tip, c.apex, 1f)
        }
    }
    return out.toFloatArray()
}

internal class MachiSteamSource(val x: Float, val y: Float, val z: Float, val puffs: Int, val period: Float, val size: Float)

/** 每一团：出气口 xyz、周期、相位、大小。 */
internal fun buildMachiSteam(sources: List<MachiSteamSource>): FloatArray {
    val out = ArrayList<Float>()
    for (s in sources) for (i in 0 until s.puffs) {
        out += s.x; out += s.y; out += s.z; out += s.period
        out += i.toFloat() / s.puffs; out += s.size * (.8f + .4f * ((i * 7) % 5) / 5f)
    }
    return out.toFloatArray()
}

private const val FX_FINISH = """
vec3 neutralTone(vec3 color) {
    float x = min(color.r, min(color.g, color.b));
    float offset = x < 0.08 ? x - 6.25 * x * x : 0.04;
    color -= offset;
    float peak = max(color.r, max(color.g, color.b));
    if (peak < 0.76) return color;
    float d = 0.24;
    float newPeak = 1.0 - d * d / (peak + d - 0.76);
    color *= newPeak / peak;
    float g = 1.0 - 1.0 / (0.15 * (peak - newPeak) + 1.0);
    return mix(color, vec3(newPeak), g);
}
vec3 toSrgb(vec3 c) {
    c = clamp(c, 0.0, 1.0);
    return mix(pow(c, vec3(0.41666)) * 1.055 - 0.055, c * 12.92, vec3(lessThanEqual(c, vec3(0.0031308))));
}
vec3 finish(vec3 c) { return toSrgb(neutralTone(max(c, 0.0))); }
"""

internal const val MACHI_CONE_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in float aV;
layout(location = 3) in float aGain;
uniform mat4 uViewProj;
out vec3 vWorld;
out vec3 vNormal;
out float vV;
out float vGain;
void main() {
    vWorld = aPos;
    vNormal = aNormal;
    vV = aV;
    vGain = aGain;
    gl_Position = uViewProj * vec4(aPos, 1.0);
}
"""

internal const val MACHI_CONE_FS = """#version 300 es
precision highp float;
uniform vec3 uColor;
uniform float uTime;
uniform float uLevel;
uniform vec3 uCamDir;
in vec3 vWorld;
in vec3 vNormal;
in float vV;
in float vGain;
out vec4 fragColor;
""" + FX_FINISH + """
float cHash(vec2 p) { return fract(sin(dot(p, vec2(41.3, 289.1))) * 43758.5453); }
float cNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(cHash(i), cHash(i + vec2(1.0, 0.0)), u.x), mix(cHash(i + vec2(0.0, 1.0)), cHash(i + vec2(1.0, 1.0)), u.x), u.y);
}
void main() {
    float facing = abs(dot(normalize(vNormal), uCamDir));
    float axial = pow(clamp(vV, 0.0, 1.0), 1.6);
    float haze = 0.7 + 0.6 * cNoise(vec2(vWorld.x * 1.3 + vWorld.z, vWorld.y * 2.0 - uTime * 0.6));
    float alpha = facing * facing * axial * haze * vGain * uLevel;
    fragColor = vec4(finish(uColor * alpha), 1.0);
}
"""

internal const val MACHI_STEAM_VS = """#version 300 es
layout(location = 0) in vec2 aCorner;
layout(location = 1) in vec4 aSource;
layout(location = 2) in vec2 aSeed;
uniform mat4 uViewProj;
uniform float uTime;
uniform vec2 uWind;
uniform vec3 uRight;
uniform vec3 uUp;
out vec2 vUv;
out float vFade;
out float vSeed;
void main() {
    float life = fract(uTime / aSource.w + aSeed.x);
    float rise = life * 1.6;
    vec3 center = aSource.xyz + vec3(uWind.x * life * 1.8 + sin(life * 6.0 + aSeed.x * 20.0) * 0.08, rise, uWind.y * life * 1.8);
    float size = (0.25 + life * 0.9) * aSeed.y;
    vec3 world = center + (uRight * aCorner.x + uUp * aCorner.y) * size;
    vUv = aCorner + 0.5;
    vFade = smoothstep(0.0, 0.15, life) * (1.0 - smoothstep(0.55, 1.0, life));
    vSeed = aSeed.x * 31.0;
    gl_Position = uViewProj * vec4(world, 1.0);
}
"""

internal const val MACHI_STEAM_FS = """#version 300 es
precision highp float;
uniform vec3 uColor;
uniform float uTime;
in vec2 vUv;
in float vFade;
in float vSeed;
out vec4 fragColor;
""" + FX_FINISH + """
float sHash(vec2 p) { return fract(sin(dot(p, vec2(12.7, 61.3))) * 43758.5453); }
float sNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(sHash(i), sHash(i + vec2(1.0, 0.0)), u.x), mix(sHash(i + vec2(0.0, 1.0)), sHash(i + vec2(1.0, 1.0)), u.x), u.y);
}
void main() {
    vec2 c = vUv - 0.5;
    float shape = 1.0 - smoothstep(0.15, 0.5, length(c));
    float puff = sNoise(vUv * 3.0 + vec2(vSeed, uTime * 0.2)) * 0.6 + sNoise(vUv * 6.5 - vec2(uTime * 0.3, vSeed)) * 0.4;
    float alpha = shape * smoothstep(0.25, 0.75, puff) * vFade;
    fragColor = vec4(finish(uColor * alpha), 1.0);
}
"""

/** 光柱与白气的 GL 部分（GL 线程上建、画、放）。 */
internal class MachiGlowFx(cones: FloatArray, steam: FloatArray) {
    private val coneProg = gx.program(MACHI_CONE_VS, MACHI_CONE_FS)
    private val steamProg = gx.program(MACHI_STEAM_VS, MACHI_STEAM_FS)
    private val coneVao = GlKit.gen(gx::glGenVertexArrays)
    private val steamVao = GlKit.gen(gx::glGenVertexArrays)
    private val coneBuf = GlKit.gen(gx::glGenBuffers)
    private val cornerBuf = GlKit.gen(gx::glGenBuffers)
    private val puffBuf = GlKit.gen(gx::glGenBuffers)
    private val coneCount = cones.size / 8
    private val puffCount = steam.size / 6
    private val cu = HashMap<String, Int>()
    private val su = HashMap<String, Int>()
    private fun cl(n: String) = cu.getOrPut(n) { gx.glGetUniformLocation(coneProg, n) }
    private fun sl(n: String) = su.getOrPut(n) { gx.glGetUniformLocation(steamProg, n) }

    init {
        fun upload(buf: Int, data: FloatArray) {
            val fb: FloatBuffer = GlKit.floats(max(1, data.size)).apply { put(data); flip() }
            gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buf)
            gx.glBufferData(GLES30.GL_ARRAY_BUFFER, max(4, data.size * 4), fb, GLES30.GL_STATIC_DRAW)
        }
        gx.glBindVertexArray(coneVao)
        upload(coneBuf, cones)
        gx.glEnableVertexAttribArray(0); gx.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 32, 0)
        gx.glEnableVertexAttribArray(1); gx.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 32, 12)
        gx.glEnableVertexAttribArray(2); gx.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, 32, 24)
        gx.glEnableVertexAttribArray(3); gx.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, 32, 28)
        gx.glBindVertexArray(steamVao)
        upload(cornerBuf, floatArrayOf(-.5f, -.5f, .5f, -.5f, -.5f, .5f, .5f, .5f))
        gx.glEnableVertexAttribArray(0); gx.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        upload(puffBuf, steam)
        gx.glEnableVertexAttribArray(1); gx.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, 24, 0); gx.glVertexAttribDivisor(1, 1)
        gx.glEnableVertexAttribArray(2); gx.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, 24, 16); gx.glVertexAttribDivisor(2, 1)
        gx.glBindVertexArray(0)
        gx.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    /** 加色、不写深度：调用方已经设好混合。 */
    fun draw(viewProj: FloatArray, view: FloatArray, camDir: FloatArray, time: Float, coneColor: FloatArray, coneLevel: Float, steamColor: FloatArray, wind: FloatArray) {
        if (coneCount > 0 && coneLevel > .002f) {
            gx.glUseProgram(coneProg)
            gx.glUniformMatrix4fv(cl("uViewProj"), 1, false, viewProj, 0)
            gx.glUniform3f(cl("uColor"), coneColor[0], coneColor[1], coneColor[2])
            gx.glUniform1f(cl("uTime"), time)
            gx.glUniform1f(cl("uLevel"), .55f * coneLevel)
            gx.glUniform3f(cl("uCamDir"), camDir[0], camDir[1], camDir[2])
            gx.glBindVertexArray(coneVao)
            gx.glDrawArrays(GLES30.GL_TRIANGLES, 0, coneCount)
        }
        if (puffCount > 0) {
            gx.glUseProgram(steamProg)
            gx.glUniformMatrix4fv(sl("uViewProj"), 1, false, viewProj, 0)
            gx.glUniform1f(sl("uTime"), time)
            gx.glUniform2f(sl("uWind"), wind[0], wind[1])
            // 视图矩阵（列主序）的第一、二行就是镜头的右、上
            gx.glUniform3f(sl("uRight"), view[0], view[4], view[8])
            gx.glUniform3f(sl("uUp"), view[1], view[5], view[9])
            gx.glUniform3f(sl("uColor"), steamColor[0], steamColor[1], steamColor[2])
            gx.glBindVertexArray(steamVao)
            gx.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, puffCount)
        }
        gx.glBindVertexArray(0)
    }

    fun release() {
        gx.glDeleteProgram(coneProg); gx.glDeleteProgram(steamProg)
        gx.glDeleteVertexArrays(2, intArrayOf(coneVao, steamVao), 0)
        gx.glDeleteBuffers(3, intArrayOf(coneBuf, cornerBuf, puffBuf), 0)
    }
}

/** 车在车道上的位置与朝向（traffic.ts 的 update）。 */
internal fun machiCarPlacement(pass: MachiCarPass, lanes: List<MachiLane>, roadY: Float, out: FloatArray) {
    val lane = lanes[pass.lane]
    val dx = lane.toX - lane.fromX; val dz = lane.toZ - lane.fromZ
    val t = pass.distance / lane.length
    out[0] = lane.fromX + dx * t; out[1] = roadY; out[2] = lane.fromZ + dz * t
    out[3] = atan2(-dz, dx)
}
