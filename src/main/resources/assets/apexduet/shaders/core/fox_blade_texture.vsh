#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;

layout(location = 0) out vec2 effectUv;
layout(location = 1) out vec4 effectColor;
layout(location = 2) noperspective out vec2 effectScreen;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    effectUv = UV0;
    // RGB is packed clock/phase data, not a tint. Modulating it corrupts the event time.
    effectColor = vec4(Color.rgb, Color.a * ColorModulator.a);
    effectScreen = gl_Position.xy / max(abs(gl_Position.w), .0001);
}
