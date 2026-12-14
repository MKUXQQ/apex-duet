#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;
layout(location = 0) in vec2 surfaceUv;
layout(location = 1) in vec3 surfaceNormal;
layout(location = 2) in vec3 surfacePosition;
layout(location = 3) in vec2 surfaceState;
layout(location = 0) out vec4 fragColor;

void main() {
    // Source UV0 has a second integer U tile; repeat in both material passes.
    vec4 source = texture(Sampler0, fract(surfaceUv));
    if (source.a < .004 || surfaceState.y < .004) discard;
#ifdef SERPENT_GLOW
    float energy = clamp(surfaceState.x, 0.0, 1.0);
    // Alpha remains the original ILM mask. No brightening of unmasked steel.
    fragColor = vec4(source.rgb * (.82 + .18 * energy), source.a * energy * surfaceState.y);
#else
    vec3 normal = normalize(surfaceNormal);
    vec3 view = -surfacePosition * inversesqrt(max(dot(surfacePosition, surfacePosition), .000001));
    if (dot(normal, view) < 0.0) normal = -normal;
    vec3 key = normalize(vec3(-.40, .74, .54));
    vec3 fill = normalize(vec3(.65, -.16, .72));
    float diffuse = .44 + .43 * max(dot(normal, key), 0.0) + .13 * max(dot(normal, fill), 0.0);
    float luminance = dot(source.rgb, vec3(.2126, .7152, .0722));
    float chroma = max(max(source.r, source.g), source.b) - min(min(source.r, source.g), source.b);
    float silver = smoothstep(.16, .49, luminance) * (1.0 - smoothstep(.10, .24, chroma));
    float polish = pow(max(dot(normal, normalize(view + key)), 0.0), 30.0);
    float fresnel = pow(1.0 - clamp(dot(normal, view), 0.0, 1.0), 4.0);
    vec3 color = source.rgb * (.76 + .24 * diffuse);
    // Geometry-normal light only: original normal/specular maps are not sampled.
    color += silver * (vec3(.20, .22, .24) * polish + vec3(.025, .035, .045) * fresnel);
    fragColor = vec4(color, source.a * surfaceState.y);
#endif
}
