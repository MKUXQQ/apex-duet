#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;
layout(location = 0) in vec2 effectUv;
layout(location = 1) in vec4 effectColor;
layout(location = 2) noperspective in vec2 effectScreen;
layout(location = 0) out vec4 fragColor;

void main() {
    // One static atlas. RGBA are four independent masks: wash, lacquer, pearl, scattered light.
    vec2 tile = min(floor(effectUv * 2.0), vec2(1.0));
    vec2 local = effectUv * 2.0 - tile;
    float age = effectColor.g;
    bool mask = tile.x < .5 && tile.y < .5;
    bool fire = tile.x > .5 && tile.y > .5;
    bool star = tile.x < .5 && tile.y > .5;
    if (fire) {
        float wave = sin(10.0 * local.y + 14.0 * age);
        local.x += (.098 * wave - .072) * sin(3.14159 * local.y);
    }
    vec2 coord = (tile + clamp(local, vec2(.006), vec2(.994))) * .5;
    vec4 brush = textureLod(Sampler0, coord, 0.0);
    float coverage = effectColor.a;
    float heat = brush.b;
    if (mask) {
        // The eyes light first. The lower jaw breaks up before the last sparks lift.
        float eyes = 1.0 - smoothstep(.03, .19, abs(local.y - .51));
        float wave = .049 * sin(local.x * 21.0 + 6.0 * local.y);
        float reveal = smoothstep(-.06, .05, age - .28 * abs(local.y - .51));
        float fade = 1.0 - smoothstep(.68, 1.0, age + .26 * (local.y - .48) + wave);
        coverage *= reveal * fade;
        heat *= .77 + .23 * eyes;
    } else if (fire) {
        heat *= .80 + .20 * sin(9.0 * local.y + 17.0 * age);
    }
    vec3 color;
    float alpha;
#ifdef FOX_LIGHT
    color = mix(vec3(1., .115, .042), vec3(1., .84, .62), heat);
    alpha = max(.32 * brush.a, heat * (star ? 1.0 : .80));
#else
    color = mix(vec3(.055, .012, .062), vec3(.94, .072, .034), brush.g);
    color = mix(color, vec3(1., .58, .29), heat * .79);
    alpha = max(max(brush.r * .86, brush.g), heat);
#endif
    alpha *= coverage;
    if (alpha < .002) discard;
    fragColor = vec4(color, min(alpha, .985));
}
