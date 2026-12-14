#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>

uniform sampler2D Sampler0;
layout(location = 0) in vec2 effectUv;
layout(location = 1) in vec4 effectColor;
layout(location = 0) out vec4 fragColor;

void main() {
    int tile = int(effectColor.r * 255.0 + .5);
    vec2 uv = effectUv;
    float opacity = effectColor.a;
    if (tile < 2) {
        // Distance drives the two strokes, age controls their separate decay.
        float q = effectColor.b;
        float width = mix(.20, 1.0, smoothstep(0.0, .21, q));
        width *= mix(.08, 1.0, smoothstep(0.0, .54, 1.0-q));
        uv = vec2(q, .14 + (uv.y-.14) / width);
        opacity *= smoothstep(0.0, .34, 1.0-q) * (1.0-smoothstep(.32, 1.0, effectUv.x));
    }
    vec2 start = tile < 2 ? vec2(0.0, float(tile) * 160.0) : vec2(float(tile - 2) * 256.0, 320.0);
    vec2 span = tile < 2 ? vec2(511.0, 159.0) : vec2(255.0, 191.0);
    vec4 texel = texture(Sampler0, (start + .5 + clamp(uv, 0.0, 1.0) * span) / 512.0);
    if (tile < 2) {
        float light = effectColor.g * (1.0 - smoothstep(.40, .92, effectUv.x));
        float glow = smoothstep(.27, .86, texel.b);
        opacity *= mix(.82, .38 + .62*light, glow);
        texel.rgb *= mix(.68, 1.0, light);
    } else if (tile == 2) {
        float pulse = smoothstep(.45, 1.0, sin(6.2831853 * (uv.x - 900.0 * GameTime)));
        texel.rgb += vec3(.120,.050,.030) * pulse;
    }
    fragColor = vec4(texel.rgb, texel.a * opacity);
}
