#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// u_Style: (halfWidth, halfHeight, cornerRadius)
layout(std140) uniform MHBasePosition {
    mat4 u_Translation;
    vec4 u_Style;
};

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV2;

layout(location = 0) out vec2 f_Position;
layout(location = 1) out vec4 f_Color;
layout(location = 2) out vec4 f_Box;
layout(location = 3) out vec4 f_Corners;

void main() {
    // Local coordinates stay independent of placement even for nested backdrops.
    f_Position = UV0;
    f_Box = vec4(abs(UV0), float(UV2.y & 2047) - 1.0, float((UV2.y >> 11) & 31) / 31.0);
    f_Corners = vec4((UV2.x >> 8) & 15, (UV2.x >> 4) & 15, UV2.x & 15, (UV2.x >> 12) & 15) / 15.0;
    f_Color = Color;

    vec4 localPos = u_Translation * vec4(Position, 1.0);
    gl_Position = ProjMat * ModelViewMat * vec4(localPos.xy, Position.z, 1.0);
}
