package com.jetamp.syndicate_app.util

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb

/**
 * Kode AGSL (Android Graphics Shading Language) Single-Pass Frosted Glass.
 *
 * Menggabungkan Blur + Tint Warna + Noise/Grain Kaca dalam SATU siklus GPU shader
 * untuk menekan komputasi offscreen pass berulang pada GPU (Adreno, Mali, Xclipse).
 */
private const val AGSL_GLASS_SHADER_CODE = """
    uniform shader inputShader;
    uniform vec4 in_tintColor;
    uniform float in_noiseAmount;

    half4 main(float2 coord) {
        half4 color = inputShader.eval(coord);
        // Blend Tint warna dalam 1 pass GPU
        color.rgb = mix(color.rgb, in_tintColor.rgb, in_tintColor.a);
        // Efek Grain/Noise Kaca halus
        float noise = fract(sin(dot(coord, float2(12.9898, 78.233))) * 43758.5453);
        color.rgb += (noise - 0.5) * in_noiseAmount;
        return color;
    }
"""

object AgslGlassShaderManager {

    private var runtimeShader: Any? = null

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun getOrCreateRuntimeShader(): RuntimeShader {
        var shader = runtimeShader as? RuntimeShader
        if (shader == null) {
            shader = RuntimeShader(AGSL_GLASS_SHADER_CODE)
            runtimeShader = shader
        }
        return shader
    }

    /**
     * Membangun [RenderEffect] rantai tunggal (Single-Pass Chain) menggabungkan Blur + AGSL Shader.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun createSinglePassGlassEffect(
        radiusPx: Float,
        tintColor: Color,
        noiseAmount: Float = 0.03f
    ): RenderEffect {
        val blurEffect = RenderEffect.createBlurEffect(
            radiusPx.coerceAtLeast(1f),
            radiusPx.coerceAtLeast(1f),
            Shader.TileMode.CLAMP
        )

        val shader = getOrCreateRuntimeShader()
        val argb = tintColor.toArgb()
        val a = ((argb shr 24) and 0xFF) / 255f
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f

        shader.setFloatUniform("in_tintColor", r, g, b, a)
        shader.setFloatUniform("in_noiseAmount", noiseAmount)

        val shaderEffect = RenderEffect.createRuntimeShaderEffect(shader, "inputShader")
        return RenderEffect.createChainEffect(shaderEffect, blurEffect)
    }
}

/**
 * Modifier Kaca Buram AGSL Single-Pass Terisolasi.
 *
 * Mengisolasi perubahan animasi pada lambda [graphicsLayer] (Draw/Render phase saja,
 * tanpa Recomposition/Layout phase) dan mempertahankan [radiusPx] tetap konstan untuk
 * mencegah destruksi RenderNode offscreen texture.
 */
fun Modifier.agslSinglePassGlass(
    radiusPx: Float = 24f,
    tintColor: Color = Color(0x22000000),
    noiseAmount: Float = 0.02f,
    alphaProvider: (() -> Float)? = null
): Modifier = this.then(
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val glassEffect = AgslGlassShaderManager.createSinglePassGlassEffect(radiusPx, tintColor, noiseAmount)
        Modifier.graphicsLayer {
            if (alphaProvider != null) {
                alpha = alphaProvider()
            }
            renderEffect = glassEffect.asComposeRenderEffect()
        }
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val blurEffect = RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP)
        Modifier.graphicsLayer {
            if (alphaProvider != null) {
                alpha = alphaProvider()
            }
            renderEffect = blurEffect.asComposeRenderEffect()
        }
    } else {
        Modifier.graphicsLayer {
            if (alphaProvider != null) {
                alpha = alphaProvider()
            }
        }
    }
)
