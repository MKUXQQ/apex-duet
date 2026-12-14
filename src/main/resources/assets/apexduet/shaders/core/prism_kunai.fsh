#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:fog.glsl>

uniform sampler2D Sampler0;
layout(location = 0) in vec2 surfaceUv;
layout(location = 1) in vec3 surfaceNormal;
layout(location = 2) in vec3 toEye;
layout(location = 3) in vec3 lightColor;
layout(location = 4) in vec2 fogDistance;
layout(location = 0) out vec4 fragColor;

vec3 shade(vec3 base) {
    vec3 n = normalize(surfaceNormal);
    vec3 v = toEye * inversesqrt(max(dot(toEye, toEye), 1e-8));
    if (dot(n, v) < 0.0) n = -n;
    vec3 r = reflect(-v, n);
    float rim = pow(1.0 - clamp(dot(n, v), 0.0, 1.0), 3.0);
    float sky = smoothstep(-0.62, 0.56, r.y);

    // Mirror the two studio lights so a left-hand pose catches the same moving glints.
    r.x = abs(r.x);
    float overhead = pow(max(0.0, dot(r, normalize(vec3(0.42, 0.77, 0.48)))), 12.0);
    float band = abs(r.y - 0.42 * r.x + 0.55);
    float panel = (1.0 - smoothstep(0.015, 0.24, band)) * smoothstep(0.12, 0.81, r.z);
    float glint = panel * (1.0 - smoothstep(0.0, 0.078, band));

    // Mask by hue and keep the deep engravings dark even under the narrow reflection.
    float gold = smoothstep(0.06, 0.23, base.r - base.b);
    float purple = smoothstep(0.035, 0.12, base.b - base.r) * smoothstep(0.06, 0.20, base.b - base.g);
    float polish = smoothstep(0.07, 0.29, dot(base, vec3(0.24, 0.65, 0.11)));
    float diffuse = 0.66 + 0.22 * max(0.0, n.y) + 0.16 * sky;
    vec3 ivory = base * diffuse + polish * vec3(0.92, 0.94, 1.0) * (0.09 * overhead + 0.04 * panel + 0.06 * rim);
    vec3 lacquer = base * (0.77 + 0.18 * sky + 0.11 * panel)
            + polish * vec3(0.67, 0.56, 1.0) * (0.14 * overhead + 0.08 * glint + 0.09 * rim);
    vec3 metal = base * (0.57 + 0.38 * sky + 0.40 * panel + 0.14 * rim)
            + polish * (vec3(1.0, 0.87, 0.36) * (0.19 * glint + 0.16 * overhead)
            + vec3(1.0, 0.96, 0.80) * (0.36 * overhead * overhead + 0.12 * rim));
    return mix(mix(ivory, lacquer, purple), metal, gold) * lightColor;
}

void main() {
    vec4 texel = texture(Sampler0, surfaceUv);
    if (texel.a < 0.1 || ColorModulator.a < 0.004) discard;
    // The bottom eighth contains only the electric edge, ring and inset light.
    if (surfaceUv.y < 0.875) texel.rgb = shade(texel.rgb);
    fragColor = apply_fog(texel * ColorModulator, fogDistance.x, fogDistance.y, FogEnvironmentalStart,
            FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
