#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;
layout(location = 0) in vec2 effectUv;
layout(location = 1) in vec4 effectColor;
layout(location = 2) flat in float actionClock;
layout(location = 3) in vec3 effectViewPosition;
layout(location = 0) out vec4 fragColor;

void main() {
    vec4 emission;
#ifdef DORSAL_BEAM
    vec2 uv = effectUv;
    float frame = fract(actionClock * .72) * 32.0;
    float nextFrame = mod(floor(frame) + 1.0, 32.0);
    float inset = .5 / 128.0;
    // Sample past the saved transparent frame guard at the nozzle; on a long beam
    // even two empty texels would become a visible gap from the real blade tip.
    float v = mix(.025, 1.0 - inset, clamp(uv.y, 0.0, 1.0));
    emission = mix(texture(Sampler0, vec2(uv.x, (floor(frame) + v) / 32.0)),
                   texture(Sampler0, vec2(uv.x, (nextFrame + v) / 32.0)), fract(frame));
#else
    emission = texture(Sampler0, effectUv);
#endif
    float alpha = emission.a * effectColor.a;
#ifdef DORSAL_BEAM
    // CPU emission has already applied the animated blade-slide frame. Derive
    // the true surface normal here rather than assuming an unanimated tube axis.
    vec3 normal = cross(dFdx(effectViewPosition), dFdy(effectViewPosition));
    float facing = clamp(abs(dot(normal, normalize(-effectViewPosition)))
                         * inversesqrt(max(dot(normal, normal), 1e-20)), 0.0, 1.0);
    // A continuous luminous centre fills the tube; the atlas contributes flowing
    // ridges instead of leaving a hollow glass outline between those ridges.
    float body = smoothstep(0.0, .025, effectUv.y) * (1.0 - smoothstep(.86, 1.0, effectUv.y));
    float core = pow(clamp(facing, 0.0, 1.0), 2.5) * body;
    float density = (.30 * body + .42 * core) * (.97 + .03 * sin(actionClock * 17.0 + effectUv.y * 13.0));
    alpha = max(emission.a, density) * effectColor.a;
    emission.rgb = mix(emission.rgb, vec3(.68, .92, 1.0), .75 * core);
    alpha *= .18 + .82 * sqrt(clamp(facing, 0.0, 1.0));
#endif
    if (alpha < .003) discard;
    fragColor = vec4(emission.rgb * effectColor.rgb, alpha);
}
