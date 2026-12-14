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
    vec2 uv = vec2(fract(effectUv.x), effectUv.y);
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
    // Two real closed meshes: a dense broad core and an irregular flowing mantle.
    // Brightness follows the front-facing body, never a glass-like Fresnel rim.
    float body = smoothstep(0.0, .018, effectUv.y) * (1.0 - smoothstep(.86, 1.0, effectUv.y));
    float inner = step(1.5, effectUv.x);
    float theta = fract(effectUv.x) * 6.2831853;
    float travel = effectUv.y * 35.0 - actionClock * 13.0;
    float flow = .5 + .5 * sin(travel + 1.15 * sin(theta * 3.0 + effectUv.y * 9.0 - actionClock * 4.0));
    float crest = .5 + .5 * cos(theta * 3.0 + effectUv.y * 7.0 - actionClock * 2.6
                               + .72 * sin(effectUv.y * 14.0 - actionClock * 4.2));
    float ridge = max(pow(crest, 14.0), emission.a * .75);
    float surface = pow(facing, .42) * body;
    float mantleAlpha = (.075 + .11 * flow + .34 * ridge) * surface;
    float coreAlpha = (.66 + .13 * flow) * surface;
    vec3 mantle = mix(vec3(.025, .35, .86), vec3(.63, .95, 1.0), .30 + .70 * ridge);
    mantle = mix(mantle, emission.rgb, .18);
    vec3 core = mix(vec3(.25, .73, 1.0), vec3(.70, .97, 1.0), .45 + .45 * flow);
    emission.rgb = mix(mantle, core, inner);
    alpha = mix(mantleAlpha, coreAlpha, inner) * effectColor.a;
#endif
#ifdef DORSAL_RELEASE
    // The forward inspect's detached, continuously meshed energy head. This
    // remains a coherent volume through expansion; there are no sprite particles.
    vec3 normal = cross(dFdx(effectViewPosition), dFdy(effectViewPosition));
    float facing = clamp(abs(dot(normal, normalize(-effectViewPosition)))
                         * inversesqrt(max(dot(normal, normal), 1e-20)), 0.0, 1.0);
    float inner = step(1.5, effectUv.x);
    float theta = fract(effectUv.x) * 6.2831853;
    float latitude = effectUv.y * 3.14159265;
    float scroll = theta * 4.0 + latitude * 7.0 - actionClock * 5.7
                 + 1.15 * sin(theta * 3.0 - latitude * 5.0 + actionClock * 2.9);
    float ridge = pow(.5 + .5 * sin(scroll), 18.0);
    float branch = pow(.5 + .5 * cos(theta * 7.0 - latitude * 9.0 + actionClock * 4.1), 25.0);
    float pulse = .5 + .5 * sin(latitude * 11.0 - actionClock * 7.0 + .8 * sin(theta * 3.0));
    float burst = smoothstep(9.12, 9.43, actionClock) * (1.0 - smoothstep(9.70, 10.45, actionClock));
    float body = pow(facing, .34);
    vec3 mint = mix(vec3(.08, .62, .52), vec3(.60, 1.0, .88), .34 + .66 * max(ridge, branch));
    vec3 centre = mix(vec3(.48, .96, .79), vec3(.87, 1.0, .94), .55 + .20 * pulse + .25 * burst);
    emission.rgb = mix(mint, centre, inner);
    float outerAlpha = (.045 + .10 * ridge + .04 * branch + .05 * burst) * body;
    float coreAlpha = (.70 + .06 * pulse + .10 * burst) * body;
    alpha = mix(outerAlpha, coreAlpha, inner) * effectColor.a;
#endif
    if (alpha < .003) discard;
    fragColor = vec4(emission.rgb * effectColor.rgb, alpha);
}
