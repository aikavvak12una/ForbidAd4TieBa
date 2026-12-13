// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0
// Adapted miuix shaders, including the lens and glow attributed to Kyant0/AndroidLiquidGlass.
// Local View/AGSL changes and source mapping: app/src/main/assets/open-source-licenses.txt.
package com.forbidad4tieba.hook.feature.ui.liquidglass

internal object LiquidGlassShaders {
    // Transformed pixels can land exactly on a capsule axis; normalize(0) is undefined on GPUs.
    private const val NORMALIZATION = """
float2 normalizeOrZero(float2 value) {
    return value * inversesqrt(max(dot(value, value), 0.00000001));
}

"""

    private const val MAX_BLUR_TAPS = (LiquidGlassBlur.KERNEL_RADIUS + 1) / 2
    fun blur(tapCount: Int, grade: Boolean = false): String {
        require(tapCount in 1..MAX_BLUR_TAPS)
        val finish = if (grade) "return applyColor(xy, half4(floor(float4(color) * 255.0 + 0.5) / 255.0));" else "return color;"
        return """
    uniform shader child;
    uniform float2 in_blurOffset[$tapCount];
    uniform float in_blurWeight[$tapCount];
    uniform float2 in_maxCoord;
    ${if (grade) COLOR_FUNCTION else ""}

    half4 main(float2 xy) {
        half4 color = half4(0);
        for (int i = 0; i < $tapCount; i++) {
            float2 offset = in_blurOffset[i];
            float2 c1 = clamp(xy + offset, float2(0.5), in_maxCoord);
            float2 c2 = clamp(xy - offset, float2(0.5), in_maxCoord);
            color += (child.eval(c1) + child.eval(c2)) * half(in_blurWeight[i]);
        }
        if (color.a > 0.0039) {
            color = half4(color.rgb / color.a, 1.0);
        }
        $finish
    }
"""
    }

    private const val GLASS_SHADING = """
half4 applyGlassShading(half4 color, float2 centeredCoord, float2 halfSize, float t, float shade, float isNight,
    float surfaceSlope, float2 surfaceGradient) {
    float ring = smoothstep(0.18, 0.0, t);
    float outerContour = smoothstep(0.07, 0.0, t);
    float innerBand = pow(max(1.0 - t, 0.0001), 2.4);
    float ny = centeredCoord.y / max(halfSize.y, 0.001);
    float topMask = smoothstep(-0.15, -0.95, ny) * smoothstep(0.65, 0.0, t);
    float bottomMask = smoothstep(0.20, 0.96, ny) * smoothstep(0.55, 0.0, t);
    float contourWeight = mix(0.018, 0.015, isNight);
    float darkFactor = 1.0 - clamp(shade * (contourWeight * outerContour + 0.018 * ring + 0.016 * innerBand + 0.022 * topMask), 0.0, 0.16);
    float normalZ = inversesqrt(1.0 + surfaceSlope * surfaceSlope * dot(surfaceGradient, surfaceGradient));
    float fresnelBase = 1.0 - normalZ;
    float fresnel = fresnelBase * fresnelBase * fresnelBase;
    half lum = dot(color.rgb, half3(0.2126, 0.7152, 0.0722));
    float lumResponse = mix(0.82, 1.28, clamp(float(lum), 0.0, 1.0));
    half3 sheenTint = mix(half3(1.0, 0.98, 0.96), half3(0.90, 0.95, 1.0), half(isNight));
    float sheenStrength = mix(0.045 * bottomMask + 0.028 * fresnel * lumResponse, 0.035 * bottomMask + 0.048 * fresnel * lumResponse, isNight);
    half3 rgb = color.rgb * half(darkFactor) + sheenTint * half(sheenStrength * shade) * color.a;
    // Background-tinted edge caustic glow: amplifies refracted backdrop chroma along the outer rim
    // without shifting neutral white/grey/black backdrops.
    float rim = (1.0 - t) * (1.0 - t);
    float rimCaustic = rim * rim * shade;
    half3 chroma = color.rgb - half3(lum);
    rgb += chroma * half(mix(0.45, 0.35, isNight) * rimCaustic);
    return half4(clamp(rgb, half3(0.0), half3(color.a)), color.a);
}
"""

    private const val CAPSULE = """
float smootherstep(float value) {
    return value * value * value * (value * (value * 6.0 - 15.0) + 10.0);
}

float2 capsuleDelta(float2 centeredCoord, float2 halfSize, float radius) {
    float2 span = halfSize - radius;
    return centeredCoord - clamp(centeredCoord, -span, span);
}
"""

    private const val REFRACTION_PROFILE = """
$CAPSULE
float computeEdgeCurve(float t) {
    float cutoff = max(1.0 - t * t, 0.0);
    return exp(-t / 0.225) * cutoff * cutoff;
}

float computeEdgeSlope(float t, float profile) {
    float cutoff = max(1.0 - t * t, 0.001);
    return profile * (-1.0 / 0.225 - 4.0 * t / cutoff);
}

"""

    const val LENS = """
$REFRACTION_PROFILE
uniform shader content;

uniform float2 size;
uniform float2 offset;
uniform float2 splitRange;
uniform float edgeWidth;
uniform float2 refractionAmount;
uniform float edgeShading;

half4 main(float2 coord) {
    float2 localPos = coord + offset;
    float2 halfSize = size * 0.5;
    float amount = refractionAmount.x;
    if (splitRange.x > 0.0) {
        if (localPos.x < (splitRange.x + splitRange.y) * 0.5) {
            halfSize.x = splitRange.x * 0.5;
        } else {
            halfSize.x = (size.x - splitRange.y) * 0.5;
            localPos.x -= splitRange.y;
            amount = refractionAmount.y;
        }
    }
    float2 centeredCoord = localPos - halfSize;
    float radius = min(halfSize.x, halfSize.y);
    float2 delta = capsuleDelta(centeredCoord, halfSize, radius);
    float radial = length(delta);
    if (radial > radius + 1.5) return half4(0.0);
    float depth = max(radius - radial, 0.0);
    float surfaceHeight = radius * (2.0 * ${LiquidGlassStyle.CLEAR_HEIGHT_FRACTION});
    float2 sampleCoord = coord;
    if (depth < edgeWidth) {
        float centerFade = smootherstep(min(radial * 2.0, 1.0));
        float displacement = amount * computeEdgeCurve(depth / edgeWidth) * centerFade;
        sampleCoord += delta * (displacement / max(radial, 0.0001));
    }
    half4 color = content.eval(sampleCoord);
    if (edgeShading > 0.0 && depth < surfaceHeight) {
        float slope = 2.0 * (1.0 - smootherstep(depth / surfaceHeight));
        float fresnel = 1.0 - inversesqrt(1.0 + slope * slope);
        float ambient = 1.0 + edgeShading * 0.08 * fresnel * fresnel * sqrt(fresnel);
        color.rgb = min(color.rgb * half(ambient), half3(color.a));
    }
    return color;
}
"""

    const val DISPERSION_LENS = """
$NORMALIZATION
$GLASS_SHADING
$REFRACTION_PROFILE
uniform shader content;

uniform float2 size;
uniform float2 offset;
uniform float edgeWidth;
uniform float refractionAmount;
uniform float chromaticAberration;
uniform float magnification;
uniform float edgeShading;
uniform float isNight;


half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = min(halfSize.x, halfSize.y);
    float2 delta = capsuleDelta(centeredCoord, halfSize, radius);
    float radial = length(delta);
    if (radial > radius + 1.5) return half4(0.0);
    float depth = max(radius - radial, 0.0);
    float domeNorm = depth / radius;
    float domeHeight = 1.0 - pow(max(1.0 - domeNorm, 0.0001), 2.2);
    float magScale = 1.0 / (1.0 + magnification * domeHeight);
    float2 baseCoord = coord + centeredCoord * (magScale - 1.0);

    if (depth >= edgeWidth) {
        return content.eval(baseCoord);
    }

    float t = clamp(depth / max(edgeWidth, 0.001), 0.0, 1.0);
    float edgeCurve = computeEdgeCurve(t);
    float d = edgeCurve * refractionAmount;
    float2 grad = normalizeOrZero(delta / max(radial, 0.0001) + normalizeOrZero(centeredCoord));

    float2 refractedCoord = baseCoord + d * grad;
    float cornerWeight = abs((centeredCoord.x * centeredCoord.y) / max(halfSize.x * halfSize.y, 0.001));
    float dispersionIntensity = chromaticAberration * (0.20 + 0.55 * edgeCurve) * (0.35 + 0.65 * cornerWeight);
    float2 dispersedCoord = d * grad * dispersionIntensity;

    half4 color;
    float dispSq = dot(dispersedCoord, dispersedCoord);
    if (dispSq < 0.0004) {
        color = content.eval(refractedCoord);
    } else if (dispSq < 1.0) {
        half4 fwd = content.eval(refractedCoord + dispersedCoord);
        half4 ctr = content.eval(refractedCoord);
        half4 bwd = content.eval(refractedCoord - dispersedCoord);
        color = half4(fwd.r, ctr.g, bwd.b, ctr.a);
    } else {
        color = half4(0.0);

        half4 red = content.eval(refractedCoord + dispersedCoord);
        color.r += red.r / 3.5;
        color.a += red.a / 7.0;

        half4 orange = content.eval(refractedCoord + dispersedCoord * (2.0 / 3.0));
        color.r += orange.r / 3.5;
        color.g += orange.g / 7.0;
        color.a += orange.a / 7.0;

        half4 yellow = content.eval(refractedCoord + dispersedCoord * (1.0 / 3.0));
        color.r += yellow.r / 3.5;
        color.g += yellow.g / 3.5;
        color.a += yellow.a / 7.0;

        half4 green = content.eval(refractedCoord);
        color.g += green.g / 3.5;
        color.a += green.a / 7.0;

        half4 cyan = content.eval(refractedCoord - dispersedCoord * (1.0 / 3.0));
        color.g += cyan.g / 3.5;
        color.b += cyan.b / 3.0;
        color.a += cyan.a / 7.0;

        half4 blue = content.eval(refractedCoord - dispersedCoord * (2.0 / 3.0));
        color.b += blue.b / 3.0;
        color.a += blue.a / 7.0;

        half4 purple = content.eval(refractedCoord - dispersedCoord);
        color.r += purple.r / 7.0;
        color.b += purple.b / 3.0;
        color.a += purple.a / 7.0;
    }

    if (edgeShading > 0.001) {
        float surfaceSlope = computeEdgeSlope(t, edgeCurve) * abs(refractionAmount) / max(edgeWidth, 0.001);
        color = applyGlassShading(color, centeredCoord, halfSize, t, edgeShading, isNight, surfaceSlope, grad);
    }
    return color;
}
"""

    const val BLOOM = """
$CAPSULE
uniform float2 halfView;
uniform float2 splitRange;
uniform float strokeWidth;
uniform float highlightAlpha;
uniform float rimIntensity;
uniform float edgeShadowAlpha;
uniform float specularIntensity;

half4 main(float2 fragCoord) {
    float2 localFrag = fragCoord;
    float2 hv = halfView;
    if (splitRange.x > 0.0) {
        if (fragCoord.x < (splitRange.x + splitRange.y) * 0.5) {
            hv.x = splitRange.x * 0.5;
        } else {
            localFrag.x -= splitRange.y;
            hv.x -= splitRange.y * 0.5;
        }
    }
    float radius = min(hv.x, hv.y);
    float2 delta = capsuleDelta(localFrag - hv, hv, radius);
    float radial = length(delta);
    float depth = max(radius - radial, 0.0);
    if (depth >= strokeWidth) return half4(0.0);
    float2 normal = delta / max(radial, 0.0001);
    float edge = 1.0 - smootherstep(depth / strokeWidth);
    float band = 1.0 - smoothstep(max(strokeWidth - 1.0, 0.0), strokeWidth, depth);
    float highlight = band * normal.y * normal.y;
    if (specularIntensity > 0.0) {
        float base = max(0.5 + 0.5 * normal.x, 0.0);
        highlight += (1.0 - highlight) * specularIntensity * pow(base, 16.0) * edge;
    }
    float shine = highlight * rimIntensity;
    float alpha = shine + (1.0 - shine) * edgeShadowAlpha * edge;
    return half4(half3(shine), half(alpha)) * half(highlightAlpha);
}
"""

    const val GLOW = """
    uniform float strength;
    uniform float radius;
    uniform float2 position;

    half4 main(float2 coord) {
        float dist = distance(coord, position);
        float radial = smoothstep(radius, 0.0, dist);
        half s = half(clamp(strength * (0.25 + 0.75 * radial), 0.0, 0.35));
        return half4(s, s, s, s);
    }"""

    private const val COLOR_FUNCTION = """
    uniform float in_brightness;
    uniform float in_contrast;
    uniform float in_saturation;
    uniform float in_ditherOffset;

    float3 decodeSrgb(float3 rgb) {
        return mix(rgb / 12.92, pow((rgb + 0.055) / 1.055, float3(2.4)), step(float3(0.04045), rgb));
    }

    float3 encodeSrgb(float3 rgb) {
        return mix(rgb * 12.92, 1.055 * pow(max(rgb, float3(0.0)), float3(1.0 / 2.4)) - 0.055, step(float3(0.0031308), rgb));
    }

    half4 applyColor(float2 xy, half4 src) {
        half a = src.a;
        if (a < 0.001) return src;

        float3 c = clamp(float3(src.rgb / a), float3(0.0), float3(1.0));

        if (in_saturation != 1.0) {
            float3 lin = decodeSrgb(c);
            float lum = dot(lin, float3(0.2126, 0.7152, 0.0722));
            float chromaScale = in_saturation;
            if (in_saturation > 1.0) {
                float upper = max(lin.r, max(lin.g, lin.b)) - lum;
                float lower = lum - min(lin.r, min(lin.g, lin.b));
                if (upper > 0.0) chromaScale = min(chromaScale, (1.0 - lum) / upper);
                if (lower > 0.0) chromaScale = min(chromaScale, lum / lower);
                chromaScale = max(1.0, chromaScale);
            }
            c = encodeSrgb(mix(float3(lum), lin, chromaScale));
        }

        if (in_brightness != 0.0) {
            c = mix(c, float3(1.0), in_brightness);
        }

        if (in_contrast != 1.0) {
            c = (c - 0.5) * in_contrast + 0.5;
        }

        // Subpixel 8-bit dither eliminates gradient banding on blurred backdrops.
        float noise = fract(52.9829189 * fract(dot(floor(xy) + in_ditherOffset, float2(0.06711056, 0.00583715))));
        c = clamp(c + (noise - 0.5) / 255.0, float3(0.0), float3(1.0));
        return half4(half3(c) * a, a);
    }
"""

    const val COLOR_CONTROLS = """
    uniform shader child;
    $COLOR_FUNCTION
    half4 main(float2 xy) {
        return applyColor(xy, child.eval(xy));
    }
"""

    const val DOWNSAMPLE_2X = """
    uniform shader child;
    uniform float2 maxCoord;
    half4 main(float2 xy) {
        float2 minCoord = float2(0.5);
        half4 color = half4(0);
        color += child.eval(clamp(xy + float2(-0.25, -0.25), minCoord, maxCoord));
        color += child.eval(clamp(xy + float2( 0.25, -0.25), minCoord, maxCoord));
        color += child.eval(clamp(xy + float2(-0.25,  0.25), minCoord, maxCoord));
        color += child.eval(clamp(xy + float2( 0.25,  0.25), minCoord, maxCoord));
        return color * 0.25;
    }
"""

    const val DOWNSAMPLE_4X = """
    uniform shader child;
    uniform float2 maxCoord;
    half4 main(float2 xy) {
        float2 minCoord = float2(0.5);
        half4 color = half4(0);
        color += child.eval(clamp(xy + float2(-0.75, -0.75), minCoord, maxCoord));
        color += child.eval(clamp(xy + float2( 0.75, -0.75), minCoord, maxCoord));
        color += child.eval(clamp(xy + float2(-0.75,  0.75), minCoord, maxCoord));
        color += child.eval(clamp(xy + float2( 0.75,  0.75), minCoord, maxCoord));
        return color * 0.25;
    }
"""
}
