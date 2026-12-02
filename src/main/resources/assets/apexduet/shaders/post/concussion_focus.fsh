#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;
layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};
layout(std140) uniform FocusConfig {
    vec2 Axis;
};
layout(location=0) in vec2 texCoord;
layout(location=0) out vec4 fragColor;

void main() {
    float peripheral=smoothstep(0.10,1.02,length((texCoord-0.5)*vec2(1.82,1.65)));
    vec2 stepUV=Axis*clamp(InSize.y/720.0,0.75,3.5)*mix(1.02,2.26,peripheral)/InSize;
    fragColor=texture(InSampler,texCoord)*0.227027;
    fragColor+=(texture(InSampler,texCoord+stepUV*1.384615)
        +texture(InSampler,texCoord-stepUV*1.384615))*0.316216;
    fragColor+=(texture(InSampler,texCoord+stepUV*3.230769)
        +texture(InSampler,texCoord-stepUV*3.230769))*0.070270;
}
