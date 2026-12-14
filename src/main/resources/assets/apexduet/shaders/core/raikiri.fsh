#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:fog.glsl>

uniform sampler2D Sampler0;
layout(location = 0) in vec2 surfaceUv;
layout(location = 1) in vec3 surfaceNormal;
layout(location = 2) in vec3 toEye;
layout(location = 3) in vec3 lightColor;
layout(location = 4) in vec2 fogDistance;
layout(location = 0) out vec4 fragColor;

void main() {
    vec4 texel = texture(Sampler0, surfaceUv);
    if (texel.a < 0.12 || ColorModulator.a < .004) discard;
    // Alpha is a material ID, from the white core (100) to the lacquer (255).
    vec3 n = normalize(surfaceNormal);
    vec3 v = toEye * inversesqrt(max(dot(toEye,toEye),1e-8));
    vec3 r = reflect(-v,n);
    float rim = pow(1.0-clamp(abs(dot(n,v)),0.0,1.0),3.0);
    float sky = smoothstep(-.45,.72,r.y);
    float bar = 1.0-smoothstep(.015,.24,abs(r.y+.34*abs(r.x)-.54));
    vec3 metal = (texel.rgb*(.82+.24*sky) + vec3(.10,.074,.18)*(.45*rim+bar)) * lightColor;
    vec3 crystal = texel.rgb*(.95+.07*sky) + vec3(.115,.06,.16)*(bar+.42*rim);
    vec3 neon = mix(texel.rgb*1.04,vec3(1.0,.9,1.0),.43*(1.0-smoothstep(.40,.51,texel.a)));
    vec3 lit = mix(neon,crystal,smoothstep(.62,.74,texel.a));
    lit = mix(lit,metal,smoothstep(.83,.95,texel.a));
    fragColor = apply_fog(vec4(lit,1.0)*ColorModulator,fogDistance.x,fogDistance.y,FogEnvironmentalStart,
            FogEnvironmentalEnd,FogRenderDistanceStart,FogRenderDistanceEnd,FogColor);
}
