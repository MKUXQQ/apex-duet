#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;
layout(location = 0) in vec2 surfaceUv;
layout(location = 1) in vec3 surfaceNormal;
layout(location = 2) in vec3 surfacePosition;
layout(location = 3) in vec2 surfaceState;
layout(location = 0) out vec4 fragColor;

void main() {
    vec4 original = texture(Sampler0, surfaceUv);
    if (original.a < .004 || surfaceState.y < .004) discard;
    vec3 normal = normalize(surfaceNormal);
    vec3 view = -surfacePosition * inversesqrt(max(dot(surfacePosition, surfacePosition), .000001));
    if (dot(normal, view) < 0.0) normal = -normal;
    float energy = clamp(surfaceState.x, 0.0, 1.0);

#ifdef DORSAL_SURFACE_CRYSTAL
    // Alpha is the original MER.G mask; opaque dark seams remain in the base pass.
    float mask = original.a;
    float coverage = smoothstep(.025, .16, mask);
    float detail = smoothstep(.12, .82, mask);
    float charge = smoothstep(.55, .96, energy);
    float facing = abs(dot(normal, view));
    vec3 blue = mix(vec3(.018, .23, .49), vec3(.045, .51, .82), detail);
    // A colored body is visible at idle; white-cyan occurs only while charging.
    float whiteCore = charge * smoothstep(.48, .94, mask) * (.72 + .28 * facing);
    vec3 color = mix(blue, vec3(.63, .94, 1.0), whiteCore);
    float alpha = coverage * (.22 + .54 * sqrt(mask)) * energy;
    fragColor = vec4(color, alpha * surfaceState.y);
#else
    float luminance = dot(original.rgb, vec3(.2126, .7152, .0722));
    float chroma = max(max(original.r, original.g), original.b)
                 - min(min(original.r, original.g), original.b);
    // The filmed blade is silver with etched bands, not the prose's black obsidian.
    float steel = smoothstep(.19, .37, luminance)
                * (1.0 - smoothstep(.21, .34, chroma))
                * smoothstep(-.005, .045, original.b - original.r);
    vec3 keyLight = normalize(vec3(-.42, .73, .54));
    vec3 fillLight = normalize(vec3(.66, -.22, .72));
    float diffuse = .38 + .50 * max(dot(normal, keyLight), 0.0)
                         + .12 * max(dot(normal, fillLight), 0.0);
    vec3 halfLight = normalize(view + keyLight);
    float highlight = max(dot(normal, halfLight), 0.0);
    float broad = pow(highlight, 8.0);
    float glint = pow(highlight, 38.0);
    float sky = smoothstep(-.25, .85, normal.y);
    float fresnel = pow(1.0 - clamp(dot(normal, view), 0.0, 1.0), 4.0);
    vec3 base = original.rgb * (.80 + .20 * diffuse);
    vec3 silver = original.rgb * (.78 + .32 * diffuse);
    silver += vec3(.085, .10, .12) * sky + vec3(.10, .13, .16) * broad
            + vec3(.34, .40, .46) * glint + vec3(.045, .075, .10) * fresnel;
    // This is geometry-normal stylized reflection, not a normal-map/PBR implementation.
    fragColor = vec4(mix(base, silver, steel), original.a * surfaceState.y);
#endif
}
