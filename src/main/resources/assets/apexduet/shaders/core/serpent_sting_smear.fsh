#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;
layout(location = 0) in vec2 surfaceUv;
layout(location = 1) in vec3 surfaceNormal;
layout(location = 2) in vec3 surfacePosition;
layout(location = 3) in vec2 surfaceState;
layout(location = 0) out vec4 fragColor;

void main() {
    // Original grey smear contains the original soft tail and transparent cutout.
    vec4 source = texture(Sampler0, clamp(surfaceUv, vec2(0.0), vec2(1.0)));
    float alpha = source.a * surfaceState.x * surfaceState.y;
    if (alpha < .004) discard;
    float intensity = source.r;
    vec3 heat = mix(vec3(.80, .025, .004), vec3(1.0, .36, .055), intensity);
    fragColor = vec4(heat * intensity, alpha);
}
