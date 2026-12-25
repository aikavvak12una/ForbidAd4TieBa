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
    uniform float isNight;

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
        // Circular cross-section: the cosine of the normal follows directly from depth.
        float arc = 1.0 - depth / surfaceHeight;
        float fresnel = 1.0 - sqrt(max(1.0 - arc * arc, 0.0));
        float ambient = 1.0 + edgeShading * mix(0.15, 0.08, isNight) * fresnel * fresnel * fresnel;
        color.rgb = min(color.rgb * half(ambient), half3(color.a));
    }
    return color;
}
"""

    const val DISPERSION_LENS = """
$NORMALIZATION
$CAPSULE
uniform shader content;

uniform float2 size;
uniform float2 offset;
uniform float edgeWidth;
uniform float refractionAmount;
uniform float chromaticAberration;
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = min(halfSize.x, halfSize.y);
    float2 delta = capsuleDelta(centeredCoord, halfSize, radius);
    float radial = length(delta);
    if (radial > radius + 1.5) return half4(0.0);
    float depth = max(radius - radial, 0.0);
    if (depth >= edgeWidth) return content.eval(coord);

    // KernelSU's depth lens has a circular rim and an undistorted centre.
    float arc = 1.0 - depth / max(edgeWidth, 0.001);
    float d = (1.0 - sqrt(max(1.0 - arc * arc, 0.0))) * refractionAmount;
    float2 grad = normalizeOrZero(delta / max(radial, 0.0001) + normalizeOrZero(centeredCoord));
    float2 refractedCoord = coord + d * grad;
    // KernelSU's lens reverses the spectrum across each axis and ties separation to refraction.
    float cornerWeight = (centeredCoord.x * centeredCoord.y) / max(halfSize.x * halfSize.y, 0.001);
    float dispersionIntensity = chromaticAberration * clamp(cornerWeight, -1.0, 1.0);
    float2 dispersedCoord = d * grad * dispersionIntensity;

    half4 color;
    float dispSq = dot(dispersedCoord, dispersedCoord);
    if (dispSq < 0.0004) {
        color = content.eval(refractedCoord);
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
    return color;
}
"""

    const val BLOOM = """
$CAPSULE
uniform float2 halfView;
uniform float2 splitRange;
uniform float2 origin;
uniform float density;
uniform float highlightAlpha;
uniform float dark;
uniform float lightTipAlpha;

half4 main(float2 fragCoord) {
    float2 localFrag = fragCoord - origin;
    float2 hv = halfView;
    if (splitRange.x > 0.0) {
        if (localFrag.x < (splitRange.x + splitRange.y) * 0.5) {
            hv.x = splitRange.x * 0.5;
        } else {
            localFrag.x -= splitRange.y;
            hv.x -= splitRange.y * 0.5;
        }
    }
    // Add a directional highlight and inner bevel to the rim.
    // Soften the contour against white backgrounds.
    float2 p = localFrag - hv;
    float radius = hv.y;
    float x = abs(p.x) - (hv.x - radius);
    float span = min(0.9 * radius, hv.x - radius);
    float arcX = x;
    float slope = 1.0;
    if (x < span) {
        float t = max((x + span) / (2.0 * span), 0.0);
        arcX = span * t * t * t * (2.0 - t);
        slope = t * t * (3.0 - 2.0 * t);
    }
    float arcLength = max(length(float2(arcX, p.y)), 0.001);
    float reach = dark < 0.5
        ? max(density * 3.0, 2.0)
        : density * 7.0;
    float darkWidth = 0.5 * density;
    float outerLimit = radius + darkWidth + 0.5;
    if (arcLength >= outerLimit || arcLength < radius - reach) return half4(0.0);

    float normalLength = x >= span
        ? arcLength
        : max(length(float2(arcX * slope, p.y)), 0.001);
    float distance = (radius - arcLength) * (arcLength / normalLength);
    float vertical = abs(p.y) / normalLength;
    float pole = vertical * vertical;
    float side = 1.0 - pole;
    float u = x / radius;
    float turn = smoothstep(-0.35, 0.0, u);
    float width = mix(0.46, 0.5, max(dark, side)) * density;
    float inside = clamp(distance + 0.5, 0.0, 1.0);
    float outside = clamp(distance + width + 0.5, 0.0, 1.0) - inside;
    float fadeWidth = max(density, 2.0);
    if (dark > 0.5 && darkWidth < 1.0) {
        float diagonal = 4.0 * pole * side;
        float peak = outside * (side * outside + diagonal);
        outside *= 1.0 - (1.0 - darkWidth) * peak;
        fadeWidth = mix(fadeWidth, density, side);
    }
    float lightOutline = mix(0.082, 0.14, side);
    float darkOutline = 0.48 * (0.88 * side + 0.12 * (1.0 - turn));
    float outline = outside * mix(lightOutline, darkOutline, dark);
    float inset = max(distance / density, 0.0);
    float v = clamp(distance / fadeWidth, 0.0, 1.0);
    float fade = 1.0 - smootherstep(v);
    float edgeLight = dark < 0.5
        ? lightTipAlpha * fade
        : 0.16 * max(1.0 - inset / 0.98, 0.0);
    float strength = mix(0.058, 0.32, dark);
    float light = edgeLight * inside;

    float top;
    if (dark < 0.5) {
        float band = 1.0 - smoothstep(max(density - 2.0, 0.0), density, distance);
        top = 0.81 * band;
    } else {
        top = 0.33 * max(1.0 - inset / 1.16, 0.0) + 0.086 * exp(-inset / 1.7);
        top *= 1.0 - 0.12 * turn;
    }
    light = mix(light, top * inside, pole);
    float shadow = strength * mix(1.0, 0.5 * side, turn) * fade * (inside - light);
    // The two facing caps concentrate the contour in the gap. Attenuate the
    // premultiplied layer continuously with the normal, including the bevel.
    float alpha = highlightAlpha;
    if (splitRange.x > 0.0) {
        alpha *= dark > 0.5 ? 0.85 : mix(0.88, 0.78, side);
    }
    return half4(light, light, light, light + shadow + outline) * half(alpha);
}
"""

    // miuix EdgePeak.Dual for a capsule, using KernelSU's 1dp stroke and 2dp bevel.
    const val DROPLET_EDGE = """
$CAPSULE
uniform float2 halfView;
uniform float density;
uniform float highlightAlpha;
uniform float rimIntensity;
uniform float specularIntensity;

half4 main(float2 coord) {
    float radius = min(halfView.x, halfView.y);
    float sdf = length(capsuleDelta(coord - halfView, halfView, radius)) - radius;
    float inner = 2.0 * density + 0.5;
    if (sdf < -inner - 1.0 || sdf >= 0.5) return half4(0.0);

    float width = max(min(density + 0.5, radius), 0.75);
    float band = smoothstep(-width, -width + 1.0, sdf);
    float2 offset = coord - floor(halfView);
    float2 folded = abs(offset);
    float bevel = max(radius, inner);
    float2 reference = min(halfView - bevel, folded);
    float2 toPoint = folded - reference;
    float len = length(toPoint);
    reference += (len > 0.0001 ? toPoint / len : float2(0.0, 1.0)) * (bevel - inner);
    float2 normal = float2(0.0);
    if (folded.x >= reference.x && folded.y >= reference.y) {
        float depth = smoothstep(-inner, 0.0, sdf);
        float2 xy = folded - reference;
        float z2 = max(inner * inner - depth * depth, 0.0);
        normal = xy * inversesqrt(max(dot(xy, xy) + z2, 0.000001)) * sign(offset);
    }
    // Fixed side light (1, 0, -0.05) and secondary light (0, 0.1, -0.5) at 40%.
    float primary = normal.x * specularIntensity;
    float light = rimIntensity * band * band + primary * primary / 1.0025 + normal.y * normal.y * (0.4 / 26.0);
    float coverage = clamp(0.5 - sdf, 0.0, 1.0);
    return half4(half(light * highlightAlpha * coverage));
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
    uniform float in_colorScale;
    uniform float in_colorBias;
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

        c = c * in_colorScale + in_colorBias;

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
