#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;
layout(location = 0) out vec2 surfaceUv;
layout(location = 1) out vec3 surfaceNormal;
layout(location = 2) out vec3 surfacePosition;
layout(location = 3) out vec2 surfaceState;

void main() {
    vec4 position = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * position;
    surfaceUv = UV0;
    // RGB is packed geometry data, never a tint. Do not multiply it by ColorModulator.
    vec3 normal = Color.rgb * 2.0 - 1.0;
    surfaceNormal = mat3(ModelViewMat) * normal;
    surfacePosition = position.xyz;
    surfaceState = vec2(Color.a, ColorModulator.a);
}
