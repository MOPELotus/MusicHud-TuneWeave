#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV2;
layout(location = 0) out vec2 f_Position;
layout(location = 1) out vec4 f_Color;
layout(location = 2) out vec4 f_Box;

void main() {
    f_Position = UV0;
    f_Box = vec4(abs(UV0), float(UV2.y), float(UV2.x) / 16.0);
    f_Color = Color;
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
}
