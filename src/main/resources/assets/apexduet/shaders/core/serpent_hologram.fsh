#version 330
#extension GL_ARB_separate_shader_objects : require
uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
layout(location = 0) in vec2 hologramUv;
layout(location = 1) flat in float actionClock;
layout(location = 2) in float hologramOpacity;
layout(location = 0) out vec4 fragColor;
void main() {
    vec2 uv = fract(hologramUv);
    vec3 source = texture(Sampler0, uv).rgb;
    float mask = texture(Sampler1, uv).r;
    if (mask < .004 || hologramOpacity < .004) discard;
    float scan = texture(Sampler2, vec2(uv.x, fract(uv.y - actionClock * .17))).r;
    float detail = clamp((dot(source, vec3(.2126, .7152, .0722)) - .20) / .65, 0.0, 1.0);
    // Migration material: original portraits, circle mask and ILM scan; no grey opaque card.
    float light = detail * (.82 + .18 * scan);
    float alpha = mask * (.025 + .80 * light) * hologramOpacity;
    vec3 color = mix(vec3(.06, .60, 1.0), vec3(.58, .91, 1.0), detail * .50);
    fragColor = vec4(color * (.35 + .85 * light), alpha);
}
