package com.jarvis.assistant.ui.orb

import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi

/**
 * Runtime sphere material: one analytic front-hemisphere sample per pixel.
 *
 * Motion and color are supplied by the renderer; this shader owns neither the frame clock
 * nor raw audio. A two-octave warp sets broad flowing folds while analytic lighting returns
 * depth at mobile resolutions without ray marching, textures, or a post-processing pass.
 */
@RequiresApi(33)
internal class OrbShader {
    val shader = RuntimeShader(SOURCE)

    fun update(w: Float, h: Float, m: OrbMotion, core: FloatArray, rim: FloatArray, accent: FloatArray, reduced: Boolean, glow: Float, surfaceDetail: Float) {
        shader.setFloatUniform("resolution", w, h)
        shader.setFloatUniform("time", if (reduced) 0f else m.time % 240f)
        shader.setFloatUniform("audio", m.rms, m.bass, m.mid, m.treble)
        shader.setFloatUniform("mixA", m.mix[0], m.mix[1], m.mix[2], m.mix[3])
        shader.setFloatUniform("mixB", m.mix[4], m.mix[5], m.mix[6], m.mix[7])
        shader.setFloatUniform("coreColor", core[0], core[1], core[2])
        shader.setFloatUniform("rimColor", rim[0], rim[1], rim[2])
        shader.setFloatUniform("accentColor", accent[0], accent[1], accent[2])
        shader.setFloatUniform("glitch", m.glitch(reduced))
        shader.setFloatUniform("energy", m.energy)
        shader.setFloatUniform("glow", glow)
        shader.setFloatUniform("surfaceDetail", surfaceDetail)
    }

    companion object {
        const val SOURCE = """
uniform float2 resolution;
uniform float time, glitch, energy, glow, surfaceDetail;
uniform float4 audio, mixA, mixB;
uniform float3 coreColor, rimColor, accentColor;

float hash(float3 p) {
    p = fract(p * float3(.1031, .11369, .13787));
    p += dot(p, p.yzx + 19.19);
    return fract((p.x + p.y) * p.z);
}

float noise3(float3 p) {
    float3 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(mix(hash(i), hash(i + float3(1, 0, 0)), f.x),
            mix(hash(i + float3(0, 1, 0)), hash(i + float3(1, 1, 0)), f.x), f.y),
        mix(mix(hash(i + float3(0, 0, 1)), hash(i + float3(1, 0, 1)), f.x),
            mix(hash(i + float3(0, 1, 1)), hash(i + float3(1, 1, 1)), f.x), f.y),
        f.z);
}

float3 encodeSRGB(float3 c) {
    c = clamp(c, 0.0, 1.0);
    return mix(c * 12.92, 1.055 * pow(max(c, float3(.00001)), float3(1.0 / 2.4)) - .055,
        step(float3(.0031308), c));
}

half4 main(float2 xy) {
    float side = max(1.0, min(resolution.x, resolution.y));
    float2 p = (xy - resolution * .5) * (2.0 / side);
    float r = length(p);
    // A periodic clock keeps long sessions bounded without a discontinuity at wrap.
    float loop = time * .0261799388;
    float phase = loop * 4.0;
    float energyBand = clamp(energy, .10, 1.0);
    float quiet = clamp(1.0 - mixB.z * .65 - mixB.w * .27, .25, 1.0);
    float activity = clamp(mixA.z + mixB.x, 0.0, 1.0) * quiet;
    float liveRms = clamp(audio.x, 0.0, 1.0) * activity;
    float liveBass = clamp(audio.y, 0.0, 1.0) * activity;
    float liveMid = clamp(audio.z, 0.0, 1.0) * activity;
    float liveHigh = clamp(audio.w, 0.0, 1.0) * activity;

    float boundaryDetail = (p.x * p.x - p.y * p.y) * sin(phase) + 2.0 * p.x * p.y * cos(phase);
    float radius = .65 + liveRms * .022 + liveBass * .021 + boundaryDetail * liveMid * .012;
    radius += sin(phase) * mixA.x * .003;
    float aa = 2.0 / side;
    float edge = 1.0 - smoothstep(radius - aa, radius + aa, r);
    // The outline light decays quickly outside the radius; no broad bloom or flat fill.
    float outer = max(0.0, r - radius);
    float halo = .11 * glow * quiet * energyBand * exp(-outer * 29.0)
        * (1.0 - smoothstep(.12, .24, outer));
    if (r > radius + .24) return half4(0.0);

    float3 shell = float3(0.0);
    if (edge > .0001) {
        float2 q = p / radius;
        float z = sqrt(max(.0002, 1.0 - dot(q, q)));
        float3 n = normalize(float3(q, z));
        float wake = mixA.y;
        float thinking = mixA.w;
        // First sample bends the broad folds, second adds low-contrast grain in the troughs.
        float3 flow = n * 1.88 + float3(.72 * sin(phase), .59 * cos(phase), .30 * sin(phase * 2.0));
        flow += thinking * float3(.18 * cos(loop * 8.0), .12 * sin(loop * 8.0), 0.0);
        float warp = noise3(flow + float3(1.84, .32, 4.1));
        float detail = .48;
        if (surfaceDetail > .5) {
            detail = noise3(flow * 2.1 + float3(warp * .9, -warp * .56, .40));
        }
        if (surfaceDetail > 1.5) {
            detail = mix(detail, noise3(flow * 4.6 + float3(2.3, warp, -.6)), .23);
        }
        float fluidPhase = n.y * 3.2 + n.x * n.z * 2.1 + warp * (4.7 + liveMid) + detail * .65;
        fluidPhase += .7 * sin(phase + n.x * 1.5) + liveBass * .75;
        float band = .5 + .5 * sin(fluidPhase);
        float fold = smoothstep(.27, .82, band);
        float ridge = smoothstep(.73, .94, band) * smoothstep(.28, .74, detail);

        float key = .28 + .72 * max(0.0, dot(n, float3(-.41, -.53, .741)));
        float facing = 1.0 - z;
        float rim = facing * facing * (0.44 + 0.46 * facing) * (.68 + .32 * key);
        float axes = dot(q - float2(-.19, -.23), q - float2(-.19, -.23));
        float bodyLight = exp(-axes * (1.85 - .3 * liveBass)) * smoothstep(.08, .80, z);
        float inside = band * (.11 + .10 * liveRms) + bodyLight * (.22 + .14 * liveBass);
        float3 fluid = mix(rimColor * .50, accentColor, fold * (.72 + thinking * .18));
        shell = (fluid * (inside + .09 + .10 * detail) + coreColor * bodyLight * (.19 + .15 * fold)) * key;
        shell += rimColor * rim * (.48 + .16 * liveHigh + .12 * wake);
        shell += mix(accentColor, coreColor, .64) * ridge * key * (.19 + .09 * liveRms);
        shell *= (.72 + .28 * energyBand) * quiet;
        // Error is a measured state change, not a flashing or fake signal.
        shell = mix(shell, shell * .82 + rimColor * .10 * key, clamp(mixB.y + glitch * .16, 0.0, 1.0));
    }

    float shellAlpha = edge * (.88 + .12 * quiet);
    float haloAlpha = halo * (1.0 - shellAlpha);
    float alpha = shellAlpha + haloAlpha;
    float3 rgb = encodeSRGB(shell) * shellAlpha + encodeSRGB(rimColor * .40) * haloAlpha;
    return half4(half3(rgb), half(alpha));
}
"""
    }
}
