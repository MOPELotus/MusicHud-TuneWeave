#version 150

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
out vec2 f_Position;
out vec4 f_Color;
out vec4 f_Box;

void main() {
    f_Position = UV0;
    f_Box = vec4(abs(UV0), float(UV2.y), float(UV2.x) / 16.0);
    f_Color = Color;
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
}
