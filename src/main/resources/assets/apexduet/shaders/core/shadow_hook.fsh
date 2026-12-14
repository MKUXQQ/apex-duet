#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:fog.glsl>

uniform sampler2D Sampler0;
layout(location = 0) in vec2 surfaceUv;
layout(location = 1) in vec3 surfaceNormal;
layout(location = 2) in vec3 toEye;
layout(location = 3) in vec3 lightColor;
layout(location = 4) in vec2 fogDistance;
layout(location = 0) out vec4 fragColor;

void main() {
    vec4 texel = texture(Sampler0, surfaceUv);
    if (texel.a < .10 || ColorModulator.a < .004) discard;
    vec3 n = normalize(surfaceNormal);
    vec3 v = toEye * inversesqrt(max(dot(toEye, toEye), 1e-8));
    vec3 r = reflect(-v, n);
    float horizon = smoothstep(-.5, .67, r.y);
    float panel = 1.0 - smoothstep(.025, .21, abs(r.y - .35 * abs(r.x) + .47));
    float rim = pow(1.0 - clamp(abs(dot(n, v)), 0.0, 1.0), 3.0);
    float polish = smoothstep(.065, .35, dot(texel.rgb, vec3(.25,.60,.15)));
    vec3 metal = texel.rgb * (.74 + .34 * horizon) + vec3(.75,.75,.88)
               * (.08 + .92 * polish) * (.25 * panel + .17 * rim);
    metal *= lightColor;

    // The two faces share the same continuous projection. Drift along the hook's
    // bend in local space, so the crystal filaments stay attached during a flip.
    vec2 p = (surfaceUv * vec2(1024,512) - vec2(120,395)) / vec2(260,-245);
    float t = GameTime * 6.2831853;
    float wave = sin(7.0 * p.x + 4.0 * p.y - t * 900.0);
    float vein = .5 + .5 * sin(11.0 * p.x - 9.0 * p.y + wave * 1.7 - t * 600.0);
    vec3 crystal = texel.rgb * (.91 + .10 * horizon + .12 * vein)
                 + vec3(.031, .009, .125) * (vein * vein + .36 * panel + .28 * rim);
    vec3 edge = texel.rgb * (1.02 + .045 * wave)
              + vec3(.14, .054, .19) * (1.0 - smoothstep(.37, .51, texel.a));
    // Atlas alpha selects solid metal, amethyst, a luminous bevel or its tip.
    vec3 lit = mix(edge, crystal, smoothstep(.57,.71,texel.a));
    lit = mix(lit, metal, smoothstep(.81,.97,texel.a));
    fragColor = apply_fog(vec4(lit,1.0) * ColorModulator, fogDistance.x, fogDistance.y,
            FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
