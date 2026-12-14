#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:sample_lightmap.glsl>

uniform sampler2D Sampler2;
layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;
layout(location = 0) out vec2 surfaceUv;
layout(location = 1) out vec3 surfaceNormal;
layout(location = 2) out vec3 toEye;
layout(location = 3) out vec3 lightColor;
layout(location = 4) out vec2 fogDistance;

void main() {
    vec4 pos = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * pos;
    surfaceUv = UV0;
    // The mesh already transformed its normals by PoseStack (including left-hand reflection).
    surfaceNormal = transpose(inverse(mat3(ModelViewMat))) * (Color.rgb * 2.0 - 1.0);
    int levels = int(Color.a * 255.0 + 0.5);
    ivec2 lightUv = ivec2(levels & 15, levels >> 4) * 16;
    bool ortho = abs(ProjMat[3][3]) > 0.5;
    // Inventory coordinates include the slot offset, which is not a direction to the eye.
    toEye = ortho ? vec3(0.0, 0.0, 1.0) : -pos.xyz;
    lightColor = ortho ? vec3(1.0) : sample_lightmap(Sampler2, lightUv).rgb;
    fogDistance = ortho ? vec2(0.0) : vec2(fog_spherical_distance(Position), fog_cylindrical_distance(Position));
}
