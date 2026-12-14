#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>

#ifndef FOX_INSPECT_END
#define FOX_INSPECT_END (127.0 / 30.0)
#endif

uniform sampler2D Sampler0;
layout(location = 0) in vec2 effectUv;
layout(location = 1) in vec4 effectColor;
layout(location = 2) noperspective in vec2 effectScreen;
layout(location = 0) out vec4 fragColor;

vec2 frameUv(vec2 uv, float frame, float frames, float side) {
    float halfTexel = 0.5 / side;
    return vec2(mix(halfTexel, 1.0 - halfTexel, clamp(uv.x, 0.0, 1.0)),
        (frame + mix(halfTexel, 1.0 - halfTexel, clamp(uv.y, 0.0, 1.0))) / frames);
}

vec4 atlasSample(vec2 uv, float position, bool looping) {
    vec2 dimensions = vec2(textureSize(Sampler0, 0));
    float side = dimensions.x;
    float frames = max(1.0, floor(dimensions.y / side));
    position = looping ? mod(position, frames) : clamp(position, 0.0, frames - 1.0);
    float first = floor(position);
    float next = looping ? mod(first + 1.0, frames) : min(first + 1.0, frames - 1.0);
    float fraction = fract(position);
    vec2 movement = vec2(0.0);
#ifdef FOX_FACE
    // Follow the painted travelling front before blending; dissolving two stationary fronts ghosts.
    float centerA = 1.13 - 1.29 * smoothstep(.025, .88, first / max(1.0, frames - 1.0));
    float centerB = 1.13 - 1.29 * smoothstep(.025, .88, next / max(1.0, frames - 1.0));
    movement.y = centerB - centerA;
#elif defined(FOX_INK)
    movement.y = 1.0 / frames;
#endif
    vec4 a = textureLod(Sampler0, frameUv(uv - movement * fraction, first, frames, side), 0.0);
    vec4 b = textureLod(Sampler0, frameUv(uv + movement * (1.0 - fraction), next, frames, side), 0.0);
    // Interpolate coverage rather than transparent RGB to retain thin flame tips.
    vec4 result = mix(vec4(a.rgb * a.a, a.a), vec4(b.rgb * b.a, b.a), fraction);
    result.rgb /= max(result.a, .0001);
    return result;
}

vec4 flowSample(vec2 uv, float seconds, float rate) {
    return atlasSample(uv, seconds * rate, true);
}

float bladeLight(float along, float time) {
    float darkFront = mix(-.10, 1.10, clamp((time - .77) / .73, 0.0, 1.0));
    float dark = 1.0 - smoothstep(darkFront - .10, darkFront + .10, along);
    dark *= smoothstep(.74, .82, time);
    float lightFront = mix(1.12, -.12, clamp((time - 1.79) / .50, 0.0, 1.0));
    float relight = smoothstep(lightFront - .12, lightFront + .12, along)
                  * smoothstep(1.75, 1.83, time);
    return mix(1.0 - dark, 1.0, relight);
}

void main() {
    vec2 uv = clamp(effectUv, 0.0, 1.0);
    float phase = (1.0 - effectColor.g) * 6.4;
    float packedClock = effectColor.r * 65280.0 + effectColor.b * 255.0;
    bool localClock = packedClock < 65534.5;
    bool equipping = localClock && packedClock >= 49152.0;
    bool inspecting = localClock && !equipping;
    float worldClock = GameTime * 1200.0;
    float actionClock = packedClock / 8192.0 - (equipping ? 6.0 : 0.0);
    float transition = inspecting ? smoothstep(0.0, .12, actionClock)
        * (1.0 - smoothstep(FOX_INSPECT_END - .18, FOX_INSPECT_END, actionClock)) : 0.0;
    float clock = worldClock + phase;
    // Idle never replays the inspect extinguish/relight sequence.
    float illumination = mix(1.0, bladeLight(uv.y, actionClock), transition);
#ifdef FOX_COMBAT
    illumination = 1.0;
#endif
    float border = smoothstep(0.0, .02, uv.x) * (1.0 - smoothstep(.98, 1.0, uv.x))
                 * smoothstep(0.0, .018, uv.y) * (1.0 - smoothstep(.982, 1.0, uv.y));
    vec3 color;
    float alpha;
#ifdef FOX_INK
    vec4 flame = flowSample(uv, clock, 20.0);
    float root = 1.0 - smoothstep(.005, .14, abs(uv.x - .46));
    color = mix(vec3(.017, .010, .024), flame.rgb, illumination * (.13 + .66 * root));
    alpha = flame.a * (1.0 - .62 * root * illumination);
#elif defined(FOX_FACE)
    // A single tip-to-hilt pass. The atlas first/last frame stays empty; never wrap it.
    float faceFrame = 6.0 + 15.0 * (actionClock - 1.79) / .50;
    vec4 face = atlasSample(uv, faceFrame, false);
    float darkness = (1.0 - illumination) * .90;
    float lightFront = 1.0 - clamp((actionClock - 1.79) / .50, 0.0, 1.0);
    float flash = exp(-pow(abs(uv.y - lightFront) / .14, 2.0))
                * smoothstep(1.75, 1.83, actionClock) * (1.0 - smoothstep(2.29, 2.48, actionClock));
    // Keep the painted translucent shoulder translucent instead of thresholding it into a sticker.
    float sheen = face.a * transition;
    alpha = sheen + darkness * (1.0 - sheen);
    vec3 reflected = mix(vec3(.72, .023, .046), vec3(1.0, .26, .075), face.r);
    reflected = mix(reflected, vec3(1.0, .95, .77), smoothstep(.46, .90, face.g) * (.67 + .33 * flash));
    color = (reflected * sheen + vec3(.012, .010, .018) * darkness * (1.0 - sheen))
            / max(alpha, .0001);
#elif defined(FOX_SHEEN)
    // Narrow travelling reflections leave the dark metal and its inlaid pattern readable.
    float wave = uv.y * 6.4 - clock * 3.9269908;
    float flow = pow(.5 + .5 * sin(wave + uv.x * 1.7), 3.0);
    float vein = 1.0 - smoothstep(.008, .039, abs(uv.x - .25 - .10 * sin(wave - 1.6)));
    float edgeFilm = 1.0 - smoothstep(.02, .57 + .14 * flow, uv.x);
    alpha = (edgeFilm * (.44 + .25 * flow) + .19 * vein) * illumination;
    color = mix(vec3(.68, .015, .035), vec3(1., .30, .088), .16 + .66 * flow + .15 * vein);
#elif defined(FOX_PLUME)
    float plumeAge = clamp((actionClock - .90) / 2.27, 0.0, 1.0);
    vec4 flame = atlasSample(uv, plumeAge * 31.0, false);
    float front = 1.0 - clamp((actionClock - 1.79) / .50, 0.0, 1.0);
    float passage = exp(-pow(abs(uv.y - front) / .19, 2.0))
        * smoothstep(1.75, 1.93, actionClock) * (1.0 - smoothstep(2.35, 2.60, actionClock));
    float relitWake = smoothstep(front - .12, front + .12, uv.y)
        * smoothstep(1.79, 2.01, actionClock);
    // After ignition the coloured wake fades through coverage, instead of abruptly turning black again.
    float heat = max(passage, relitWake * .80);
    color = mix(vec3(.012, .008, .019), flame.rgb, .056 + .91 * heat);
    color += vec3(.38, .22, .08) * passage * smoothstep(.55, .92, flame.r);
    alpha = flame.a * transition * (inspecting ? 1.0 : 0.0);
#elif defined(FOX_EDGE)
    // Preserve the atlas falloff. Compressing U turned the entire strip into a bright flat card.
#ifdef FOX_COMBAT
    vec4 edge = flowSample(vec2(.5 + (uv.x - .5) * .12, uv.y), clock, 20.0);
#else
    vec4 edge = flowSample(vec2(.5 + (uv.x - .5) * .40, uv.y), clock, 20.0);
#endif
    color = edge.rgb * (.72 + .28 * illumination);
    alpha = edge.a * (.18 + .82 * illumination);
#ifdef FOX_COMBAT
    color *= 1.25;
    alpha = smoothstep(.02, .34, edge.a);
#else
    float core = 1.0 - smoothstep(.018, .077, abs(uv.x - .5));
    float spark = smoothstep(.32, .95, edge.g);
    color = mix(vec3(.96, .056, .014), vec3(1., .79, .51), .73 * core + .26 * spark);
    alpha = (.55 * edge.a + .30 * core) * illumination;
#endif
#elif defined(FOX_SWING)
    vec4 slash = flowSample(uv, clock, 20.0);
#ifdef FOX_COMBAT
    color = slash.rgb;
    alpha = slash.a * (1.0 - smoothstep(.84, 1.0, uv.x));
#else
    // U=.735 coincides with the sampled tip path. Keep the cut bright along it,
    // breaking the rootward film into long, transparent ember threads.
    float d = .735 - uv.x;
    float sharp = max(.006, min(.025, fwidth(d) * .46));
    float core = 1.0 - smoothstep(.009, .013 + sharp, abs(d));
    float fire = exp(-abs(d) * 10.0);
    float breath = uv.y * 10.0 - clock * 3.9269908;
    float thread = .17 + .066 * sin(breath) + .022 * sin(breath * 2.0 + .41);
    float filament = (1.0 - smoothstep(.002, .023, abs(d - thread))) * smoothstep(.12, .66, uv.y);
    float fault = smoothstep(.34, .76, slash.g);
    float veil = slash.a * (1.0 - smoothstep(.21, .46, d + .059 * sin(breath + 2.7)));
    float heat = clamp(.24 * veil + .44 * fault + .65 * fire + .45 * filament, 0., 1.);
    color = mix(vec3(.056, .003, .02), vec3(.97, .020, .015), heat);
    color += vec3(.35, .16, .03) * fire;
    color = mix(color, vec3(1., .925, .78), core);
    alpha = min(1., .82 * veil + .54 * fire + .82 * core + .28 * filament);
#endif
#else
    vec4 texel = flowSample(uv, clock, 20.0);
    color = texel.rgb;
    alpha = texel.a;
#endif
    alpha *= effectColor.a * border;
#ifdef FOX_SWING
    float safeZone = length(effectScreen / vec2(.11, .16));
    alpha *= .24 + .76 * smoothstep(.45, 1.0, safeZone);
#endif
    if (alpha < .002) discard;
    fragColor = vec4(color, min(alpha, .985));
}
