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

void main() {
    vec4 texel = texture(Sampler0, surfaceUv);
    if (texel.a < 0.1 || ColorModulator.a < 0.004) discard;
    vec3 base = texel.rgb;
    vec3 n = normalize(surfaceNormal);
    vec3 v = toEye * inversesqrt(max(dot(toEye, toEye), 1e-8));
    if (dot(n, v) < 0.0) n = -n;
    vec3 r = reflect(-v, n);

    // The top half holds the steel panel and the next three rows hold trim and fasteners.
    // Isolate the leather row before testing for warm metal or cyan edge paint.
    float metal = 1.0 - step(0.875, surfaceUv.y);
    float gold = metal * smoothstep(0.065, 0.23, base.r - base.b)
                       * smoothstep(0.018, 0.13, base.g - base.b);
    float ice = metal * smoothstep(0.12, 0.42, base.b - base.r)
                      * smoothstep(0.28, 0.62, base.g);
    float steel = metal - gold - ice;
    float value = dot(base, vec3(0.2126, 0.7152, 0.0722));
    float bevel = smoothstep(0.20, 0.52, value);
    float polish = smoothstep(0.035, 0.16, value);

    // A broad overhead opening and a warmer, tighter reflection on the fittings.
    // The swept blade bevel faces slightly below the plane of the main panel.
    vec3 sun = normalize(vec3(0.51, 0.85, 0.15));
    float shine = clamp(dot(r, sun), 0.0, 1.0);
    float broad = pow(shine, 8.0);
    float tight = pow(shine, 45.0);
    float sky = smoothstep(-0.35, 0.83, r.y);
    float rim = pow(1.0 - clamp(dot(n, v), 0.0, 1.0), 3.0);
    float diffuse = 0.78 + 0.22 * max(0.0, dot(n, sun)) + 0.055 * sky;
    float bevelLight = pow(clamp(dot(r, normalize(vec3(0.48, 0.87, -0.09))), 0.0, 1.0), 22.0);
    vec3 lit = base * diffuse;
    lit += steel * polish * (vec3(0.020, 0.022, 0.025) * (sky + rim)
        + vec3(0.159, 0.143, 0.117) * broad
        + vec3(1.0, 0.975, 0.905) * (0.242 * tight + bevel * bevelLight * 1.17));
    // A broken horizon lets gold turn from dark bronze to near white on a hand roll.
    float horizon = smoothstep(0.06, 0.36, abs(r.y + 0.24 * r.x - 0.40));
    float reflection = 0.43 + 0.39 * horizon + 0.14 * sky + 0.14 * rim;
    lit += gold * polish * (base * (reflection - diffuse)
        + vec3(0.125, 0.112, 0.065) * broad + vec3(0.69, 0.61, 0.47) * tight);
    lit += (1.0 - metal) * vec3(0.042, 0.036, 0.03) * (broad + 0.5 * rim);
    lit *= lightColor;
    vec3 edge = base * (0.96 + 0.095 * sky) + vec3(0.14, 0.21, 0.23) * (broad + 0.35 * rim);
    lit = mix(lit, edge, ice);
    vec4 color = vec4(lit, texel.a) * ColorModulator;
    fragColor = apply_fog(color, fogDistance.x, fogDistance.y, FogEnvironmentalStart,
            FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
