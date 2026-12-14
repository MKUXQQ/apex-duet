#version 330
#extension GL_ARB_separate_shader_objects : require
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;
layout(location = 0) out vec2 hologramUv;
layout(location = 1) flat out float actionClock;
layout(location = 2) out float hologramOpacity;
void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    hologramUv = UV0;
    actionClock = (floor(Color.r * 255.0 + .5) * 256.0 + floor(Color.g * 255.0 + .5)) / 120.0;
    hologramOpacity = Color.a * ColorModulator.a;
}
