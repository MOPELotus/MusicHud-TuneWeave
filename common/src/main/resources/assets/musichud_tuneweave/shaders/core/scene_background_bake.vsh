#version 150

#moj_import <musichud_tuneweave:background_warp.glsl>

in vec3 Position;
in vec2 UV0;

out vec2 texCoord;
out vec2 fluidUV;

void main() {
    vec2 target = warpPosition(Position.xy, UV0);
    bool mirror = u_Mix.w > 0.5;
    texCoord = mirror ? vec2(target.x, 1.0 - target.y) : target;
    fluidUV = mirror ? vec2(Position.x, 1.0 - Position.y) : Position.xy;
    gl_Position = vec4(target * 2.0 - 1.0, 0.0, 1.0);
}
