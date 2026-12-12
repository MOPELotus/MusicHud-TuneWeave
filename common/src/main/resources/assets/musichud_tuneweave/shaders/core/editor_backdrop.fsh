#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;

layout(location = 0) in vec2 f_Position;
layout(location = 1) in vec4 f_Color;
layout(location = 2) in vec4 f_Box;
layout(location = 0) out vec4 fragColor;

vec3 blurredScene() {
    vec2 dimensions = vec2(textureSize(Sampler0, 0));
    vec2 uv = gl_FragCoord.xy / dimensions;
    vec2 edge = 0.5 / dimensions;
    // Keep a dense kernel for thin glyphs when a large UI blur radius is requested.
    float radius = min(f_Box.z, 14.0);
    vec3 color = texture(Sampler0, uv).rgb;
    if (radius <= 0.0) return color;
    vec2 dir = vec2(1.0, 0.0);
    const mat2 turn = mat2(-0.737369, 0.675490, -0.675490, -0.737369);
    float total = 1.0;
    for (int i = 1; i <= 24; ++i) {
        float t = float(i) / 24.0;
        float weight = exp(-3.0 * t);
        vec2 offset = radius * sqrt(t) * dir / dimensions;
        color += weight * texture(Sampler0, clamp(uv + offset, edge, 1.0 - edge)).rgb;
        total += weight;
        dir = turn * dir;
    }
    return color / total;
}

void main() {
    vec2 q = abs(f_Position) - f_Box.xy + f_Box.w;
    float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - f_Box.w;
    float aa = max(0.0001, fwidth(d) * 0.5);
    float mask = 1.0 - smoothstep(-aa, aa, d);
    fragColor = vec4(blurredScene(), mask * f_Color.a);
}
