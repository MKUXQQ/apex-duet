#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;
layout(location = 0) out vec2 effectUv;
layout(location = 1) out vec4 effectColor;
layout(location = 2) flat out float actionClock;
layout(location = 3) out vec3 effectViewPosition;

void main() {
    vec4 viewPosition = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPosition;
    effectUv = UV0;
    // RGB is an exact 24-bit action timestamp, independent of world/GameTime.
    actionClock = dot(floor(Color.rgb * 255.0 + .5), vec3(65536.0, 256.0, 1.0)) / 4096.0;
    effectColor = vec4(1.0, 1.0, 1.0, Color.a * ColorModulator.a);
    effectViewPosition = viewPosition.xyz;
}
