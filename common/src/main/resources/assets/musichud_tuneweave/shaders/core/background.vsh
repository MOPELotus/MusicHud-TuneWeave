#version 150

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

// u_Style: (halfWidth, halfHeight, cornerRadius)
layout(std140) uniform MHBasePosition {
    mat4 u_Translation;
    vec4 u_Style;
};

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;

out vec2 f_Position;
out vec4 f_Color;
out vec4 f_Box;
out vec4 f_Corners;

void main() {
    // Local coordinates stay independent of placement even for nested backdrops.
    f_Position = UV0;
    f_Box = vec4(abs(UV0), float(UV2.y & 2047) - 1.0, float((UV2.y >> 11) & 31) / 31.0);
    f_Corners = vec4((UV2.x >> 8) & 15, (UV2.x >> 4) & 15, UV2.x & 15, (UV2.x >> 12) & 15) / 15.0;
    f_Color = Color;

    vec4 localPos = u_Translation * vec4(Position, 1.0);
    gl_Position = ProjMat * ModelViewMat * vec4(localPos.xy, Position.z, 1.0);
}
