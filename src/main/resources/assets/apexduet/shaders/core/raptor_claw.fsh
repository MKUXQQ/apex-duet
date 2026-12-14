#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;
layout(location = 0) in vec2 surfaceUv;
layout(location = 1) in vec3 surfaceNormal;
layout(location = 2) in vec3 surfacePosition;
layout(location = 3) in vec2 surfaceState;
layout(location = 0) out vec4 fragColor;

void main() {
    vec4 source = texture(Sampler0, surfaceUv);
    if (source.a < .004 || surfaceState.y < .004) discard;
#ifdef RAPTOR_BASE
    vec3 n = normalize(surfaceNormal);
    vec3 v = -surfacePosition * inversesqrt(max(dot(surfacePosition, surfacePosition), .0001));
    vec3 key = normalize(vec3(-.36,.76,.56));
    float diffuse = .74 + .32 * max(dot(n,key),0.0);
    float steel = (1.0 - smoothstep(.07,.21,source.r-source.g)) * smoothstep(.11,.34,source.g);
    float polish = pow(max(dot(n, normalize(v+key)),0.0),22.0);
    vec3 color = source.rgb * diffuse + steel * polish * vec3(.18,.19,.21);
    fragColor = vec4(color,source.a * surfaceState.y);
#else
    fragColor = vec4(source.rgb,source.a * surfaceState.x * surfaceState.y);
#endif
}
