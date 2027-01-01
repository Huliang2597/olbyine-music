package com.olbyine.music.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asComposeRenderEffect
import io.github.neoruaa.glasmio.glass.render.ShaderPrograms
import kotlin.math.ceil

/**
 * 渐进模糊：竖、横两道高斯，每个像素按自己离边多远决定糊多少。
 * 原来是每一档各模糊一遍再盖渐变蒙版叠起来，顶栏五档就是三十多道全尺寸绘制，每次都要把整块画面读写一遍。
 * 过渡带里每个位置的模糊程度、淡入方式都和原来对齐。
 *
 * 取景图按一半尺寸录：过渡带最浅处的模糊已经超过两个像素，半尺寸装得下留下来的全部细节；
 * 缩放本身带来的那点模糊从核里扣掉。
 *
 * 可变半径的两道高斯参考 AndroidX 的渐进模糊（Apache-2.0）。
 */
@RequiresApi(33)
internal class ProgressiveBlur(val limit: Int) {
    private data class Key(
        val width: Float, val height: Float, val from: Float, val to: Float,
        val strength: Float, val layers: Int, val saturation: Float,
    )

    private val vertical: RuntimeShader = ShaderPrograms.create(source(limit, vertical = true))
    private val horizontal: RuntimeShader = ShaderPrograms.create(source(limit, vertical = false))
    private var key: Key? = null
    private var value: androidx.compose.ui.graphics.RenderEffect? = null

    /** [from] 处完全清晰，到 [to] 处最糊，单位都是原尺寸像素 */
    fun effect(size: Size, from: Float, to: Float, strength: Float, layers: Int, saturation: Float): androidx.compose.ui.graphics.RenderEffect {
        val next = Key(ceil(size.width * Scale), ceil(size.height * Scale), from * Scale, to * Scale,
            kotlin.math.round(strength * 8f) / 8f, layers, saturation)
        value?.let { if (key == next) return it }
        for (shader in arrayOf(vertical, horizontal)) {
            shader.setFloatUniform("ramp", next.from, 1f / (next.to - next.from).let { if (kotlin.math.abs(it) < .5f) .5f else it })
            shader.setFloatUniform("strength", next.strength)
            shader.setFloatUniform("steps", layers.toFloat())
        }
        vertical.setFloatUniform("extent", next.height)
        horizontal.setFloatUniform("extent", next.width)
        horizontal.setFloatUniform("saturation", saturation)
        return RenderEffect.createChainEffect(
            RenderEffect.createRuntimeShaderEffect(horizontal, "content"),
            RenderEffect.createRuntimeShaderEffect(vertical, "content"),
        ).asComposeRenderEffect().also { key = next; value = it }
    }

    companion object {
        const val Scale = .5f
        /** 核伸到 2.5 倍标准差，剩下不到 1.3% */
        private const val Reach = 2.5f

        /** 循环上限只能写死在着色器里，按最大半径分几档，同一处控件动画过程中用的始终是同一个程序 */
        fun reach(strengthPx: Float): Int {
            val needed = ceil((.57735f * strengthPx + .5f) * Scale * Reach).toInt() + 2
            return intArrayOf(16, 32, 48, 64, 96).firstOrNull { needed <= it } ?: 128
        }

        /** 还没有着色器记录（刚装上）时先备好的几个 */
        fun programs(density: Float): List<Pair<String, Int>> = listOf(22f, 10f).map { reach(it * density) }.distinct()
            .flatMap { listOf(source(it, vertical = true) to 2, source(it, vertical = false) to 2) }

        private fun source(limit: Int, vertical: Boolean): String {
            val axis = if (vertical) "y" else "x"
            val offset = if (vertical) "float2(0.0, i + second / pair)" else "float2(i + second / pair, 0.0)"
            val finish = if (vertical) "return half4(color * alpha);" else """
                color *= alpha;
                float luma = dot(color.rgb, float3(0.213, 0.715, 0.072));
                color.rgb = clamp(luma + (color.rgb - luma) * saturation, float3(0.0), float3(color.a));
                return half4(color);"""
            // 淡入只乘一次：竖着那道留给横着那道
            val fade = if (vertical) "float alpha = 1.0;" else "float alpha = shown;"
            return """
            uniform shader content;
            uniform float2 ramp;
            uniform float strength;
            uniform float steps;
            uniform float extent;
            ${if (vertical) "" else "uniform float saturation;"}

            half4 main(float2 p) {
                float u = clamp((p.y - ramp.x) * ramp.y, 0.0, 1.0);
                float radius = strength * (exp2(4.0 * max(u, 1.0 / steps)) - 1.0) / 15.0;
                float shown = clamp(u * steps, 0.0, 1.0) * clamp((radius - 0.5) / 1.5, 0.0, 1.0);
                if (shown <= 0.0) { return half4(0.0); }
                $fade
                float sigma = 0.57735 * radius + 0.5;
                sigma = sqrt(max(sigma * sigma - 1.0, 0.04)) * $Scale;
                float last = ceil($Reach * sigma);
                float ratio = exp(-0.5 / (sigma * sigma));
                float growth = ratio * ratio;
                float weight = 1.0;
                float total = 1.0;
                float4 color = float4(content.eval(p));
                for (float i = 1.0; i < $limit.0; i += 2.0) {
                    if (i > last) { break; }
                    weight *= ratio;
                    ratio *= growth;
                    float first = weight;
                    weight *= ratio;
                    ratio *= growth;
                    float second = weight;
                    float pair = max(first + second, 1e-12);
                    float2 offset = $offset;
                    float2 before = p - offset;
                    if (before.$axis >= 0.0) {
                        color += pair * float4(content.eval(before));
                        total += pair;
                    }
                    float2 after = p + offset;
                    if (after.$axis < extent) {
                        color += pair * float4(content.eval(after));
                        total += pair;
                    }
                }
                color /= total;
                $finish
            }
            """.trimIndent()
        }
    }
}
