#version 330
#extension GL_ARB_separate_shader_objects : require
uniform sampler2D Sampler0;
layout(location = 0) in vec2 effectUv;
layout(location = 1) in vec4 effectColor;
layout(location = 0) out vec4 fragColor;
void main(){
    float seconds=(effectColor.r*65280.0+effectColor.b*255.0)/1024.0;
    vec2 uv=effectUv;
#ifndef KUNAI_SMEAR
    // Repeating source wisps flow through the native mesh instead of freezing.
    uv.y=fract(uv.y-seconds*.42);
#endif
    vec4 texel=texture(Sampler0,uv);
    float alpha=texel.a*effectColor.a;
#ifdef KUNAI_INSIGNIA
    // G is each source vertex's position along the four native drawing strokes.
    float writtenAt=mix(67.0/30.0,78.0/30.0,effectColor.g);
    alpha*=smoothstep(writtenAt,writtenAt+.025,seconds);
#endif
#ifdef KUNAI_DARK
    // The dark layer is a thin inner filament, not an opaque black silhouette.
    alpha*=.24;
    vec3 color=texel.rgb*vec3(.36,.28,.52);
#else
    vec3 color=texel.rgb*vec3(.74,.64,1.0);
#endif
    if(alpha<.004)discard;
    fragColor=vec4(color,alpha);
}
