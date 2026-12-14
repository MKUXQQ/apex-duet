#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>

uniform sampler2D Sampler0;
#ifndef KUNAI_GLOW
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
#endif
layout(location = 0) in vec2 surfaceUv;
layout(location = 1) in vec3 surfaceNormal;
layout(location = 2) in vec3 surfacePosition;
layout(location = 3) in vec2 surfaceState;
layout(location = 0) out vec4 fragColor;

void main() {
#ifdef KUNAI_GLOW
    vec4 emission = texture(Sampler0, surfaceUv);
    if (emission.a < .004 || surfaceState.x < .004 || surfaceState.y < .004) discard;
    fragColor = vec4(emission.rgb, emission.a * surfaceState.x * surfaceState.y);
#else
    vec4 source = texture(Sampler0, surfaceUv);
    if (surfaceState.y < .004) discard;
    vec3 normal = normalize(surfaceNormal);
    vec3 view = -surfacePosition * inversesqrt(max(dot(surfacePosition, surfacePosition), .000001));
    if (dot(normal, view) < 0.0) normal = -normal;
    vec4 surface = texture(Sampler1, surfaceUv);
    vec4 specular = texture(Sampler2, surfaceUv);
    vec3 key = normalize(vec3(-.36, .76, .56));
    vec3 fill = normalize(vec3(.65, -.12, .72));
    float diffuse = .82 + .20 * max(dot(normal, key), 0.0) + .07 * max(dot(normal, fill), 0.0);
    // The native opaque metal COL alpha is a material channel, not a cutout.
    // Its RGB is sampled as an sRGB atlas, so shade in linear space.
    vec3 albedo = pow(max(source.rgb, vec3(0.0)), vec3(1.0 / 2.2));
    vec3 color = albedo * diffuse * mix(.90, 1.0, surface.a);
    // Keep one broad, subdued metal highlight; the source normal map and second
    // fill/rim highlights made the etched atlas read as grime at item scale.
    float gloss = pow(max(dot(normal, normalize(view + key)), 0.0), mix(20.0, 58.0, surface.b));
    color += specular.rgb * mix(.012, .045, surface.b) * gloss;
    fragColor = vec4(color, surfaceState.y);
#endif
}
