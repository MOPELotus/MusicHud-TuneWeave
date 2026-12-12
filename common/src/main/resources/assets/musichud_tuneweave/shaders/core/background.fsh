#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0; // world snapshot
uniform sampler2D Sampler1; // outgoing cover
uniform sampler2D Sampler2; // incoming cover

// u_Style: (halfWidth, halfHeight, cornerRadius)
layout(std140) uniform MHBasePosition {
    mat4 u_Translation;
    vec4 u_Style;
};
// u_Backdrop: scene radius, fluid opacity, black overlay, scene available
// u_Artwork: real cover available, theme strength, audio scale, reserved
layout(std140) uniform MHNowPlayingThemeColor {
    vec4 u_Primary;
    vec4 u_Secondary;
    vec4 u_Bright;
    vec4 u_Dark;
    vec4 u_Backdrop;
    vec4 u_Artwork;
};
// u_Dynamic1: (timestamp, playedProgress, switchProgress)
layout(std140) uniform MHDynamicStatus {
    vec4 u_Dynamic1;
};

layout(location = 0) in vec2 f_Position;
layout(location = 1) in vec4 f_Color;
layout(location = 2) in vec4 f_Box;
layout(location = 3) in vec4 f_Corners;

layout(location = 0) out vec4 fragColor;

vec3 mod289(vec3 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
vec2 mod289(vec2 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
vec3 permute(vec3 x) { return mod289(((x*34.0)+1.0)*x); }

float snoise(vec2 v) {
    const vec4 C = vec4(0.211324865405187, 0.366025403784439,
    -0.577350269189626, 0.024390243902439);
    vec2 i = floor(v + dot(v, C.yy));
    vec2 x0 = v - i + dot(i, C.xx);
    vec2 i1;
    i1 = (x0.x > x0.y) ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
    vec4 x12 = x0.xyxy + C.xxzz;
    x12.xy -= i1;
    i = mod289(i);
    vec3 p = permute(permute(i.y + vec3(0.0, i1.y, 1.0)) + i.x + vec3(0.0, i1.x, 1.0));
    vec3 m = max(0.5 - vec3(dot(x0, x0), dot(x12.xy, x12.xy), dot(x12.zw, x12.zw)), 0.0);
    m = m * m;
    m = m * m;
    vec3 x = 2.0 * fract(p * C.www) - 1.0;
    vec3 h = abs(x) - 0.5;
    vec3 ox = floor(x + 0.5);
    vec3 a0 = x - ox;
    m *= 1.79284291400159 - 0.85373472095314 * (a0*a0 + h*h);
    vec3 g;
    g.x = a0.x * x0.x + h.x * x0.y;
    g.yz = a0.yz * x12.xz + h.yz * x12.yw;
    return 130.0 * dot(m, g);
}

float fbm(vec2 uv) {
    float value = 0.0;
    float amplitude = 0.5;
    float frequency = 4.0;
    for(int i = 0; i < 3; i++) {
        value += amplitude * snoise(uv * frequency);
        amplitude *= 0.5;
        frequency *= 2.0;
    }
    return value * 0.5 + 0.5;
}

float aastep(float x) {
    vec2 grad = vec2(dFdx(x), dFdy(x));
    float afwidth = 0.7 * length(grad);
    return smoothstep(-afwidth, afwidth, x);
}

// Golden-angle disk samples keep the work bounded even at the largest configured radius.
vec3 blurredScene() {
    vec2 dimensions = vec2(textureSize(Sampler0, 0));
    vec2 uv = gl_FragCoord.xy / dimensions;
    vec2 edge = 0.5 / dimensions;
    float radius = f_Box.z;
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

vec3 coverSample(vec2 uv, float phase) {
    vec3 current = texture(Sampler1, uv).rgb;
    if (phase <= 0.0) return current;
    return mix(current, texture(Sampler2, uv).rgb, phase);
}

vec3 fluidCover(vec2 uv, float t) {
    float angle = t * 0.20943951;
    vec2 drift = vec2(0.25 * sin(t * 0.5), 0.15 * cos(t * 0.5));
    mat2 rotate = mat2(cos(angle), sin(angle), -sin(angle), cos(angle));
    vec2 center = rotate * (uv / max(1.0, u_Artwork.z) + drift) + 0.5;
    float phase = smoothstep(0.0, 1.0, u_Dynamic1.z);
    vec3 result = vec3(0.0);
    vec2 dir = vec2(1.0, 0.0);
    for (int i = 0; i < 16; ++i) {
        vec2 pos = center + dir * (0.34 * sqrt((float(i) + 0.5) / 16.0));
        result += coverSample(1.0 - abs(mod(pos, 2.0) - 1.0), phase);
        dir = mat2(-0.737369, 0.675490, -0.675490, -0.737369) * dir;
    }
    result /= 16.0;
    float luminance = dot(result, vec3(0.2126, 0.7152, 0.0722));
    return clamp(mix(vec3(luminance), result, 2.0), 0.0, 1.0)
            * (f_Color.b * (1.0 - 0.3 * smoothstep(0.0, 0.75, luminance)));
}

void main() {
    float halfWidth  = f_Box.x;
    float halfHeight = f_Box.y;
    float radius = min(halfWidth, halfHeight) * (f_Position.y < 0.0
            ? (f_Position.x < 0.0 ? f_Corners.r : f_Corners.g)
            : (f_Position.x < 0.0 ? f_Corners.a : f_Corners.b));
    float timestamp  = u_Dynamic1[0];

    float sizeScale = max(1.0, halfHeight * 2.0 / 52.0);
    vec2 noiseUv = f_Position / (40.0 * sizeScale);
    float speed = 0.014;
    vec2 scrollVec = vec2(timestamp * speed, timestamp * speed * 0.7) / sizeScale;

    float wx = snoise(noiseUv * 0.015 + scrollVec * 0.3);
    float wy = snoise(noiseUv * 0.02 + scrollVec * 0.4 + vec2(2.7, 1.3));
    vec2 warped = noiseUv + vec2(wx, wy) * (3.0 / sizeScale);

    float a = 0.03;
    float w0 = fbm(warped * (a) + scrollVec);
    float w1 = fbm(warped * (a + 0.004) - scrollVec * 0.6 + vec2(3.7, 5.2));
    float w2 = fbm(warped * (a + 0.002) + scrollVec * 0.5 + vec2(7.1, 2.9));
    float w3 = fbm(warped * (a + 0.006) + scrollVec * 0.4 + vec2(1.8, 6.4));

    // The alpha channel stores normalized palette shares, never opacity.
    float sD = clamp((u_Dark.a - 0.25) * 0.5, -0.3, 0.3);
    float sP = clamp((u_Primary.a - 0.25) * 0.5, -0.3, 0.3);
    float sS = clamp((u_Secondary.a - 0.25) * 0.5, -0.3, 0.3);
    float sB = clamp((u_Bright.a - 0.25) * 0.5, -0.3, 0.3);
    w0 = smoothstep(0.2 - sD, 0.9 - 1.5 * sD, w0);
    w1 = smoothstep(0.2 - sP, 0.9 - 1.5 * sP, w1);
    w2 = smoothstep(0.2 - sS, 0.9 - 1.5 * sS, w2);
    w3 = smoothstep(0.2 - sB, 0.9 - 1.5 * sB, w3);

    float total = w0 + w1 + w2 + w3 + 0.001;
    w0 /= total; w1 /= total; w2 /= total; w3 /= total;
    // Preserve the upstream palette's local color definition during transitions.
    w0 = pow(w0, 1.5); w1 = pow(w1, 1.5); w2 = pow(w2, 1.5); w3 = pow(w3, 1.5);
    float ptotal = w0 + w1 + w2 + w3 + 0.001;
    w0 /= ptotal; w1 /= ptotal; w2 /= ptotal; w3 /= ptotal;

    vec3 r0 = u_Dark.rgb;
    vec3 r1 = u_Primary.rgb;
    vec3 r2 = u_Secondary.rgb;
    vec3 r3 = u_Bright.rgb;

    vec3 rgb = r0 * w0 + r1 * w1 + r2 * w2 + r3 * w3;
    bool hasScene = f_Box.z >= 0.0;
    bool hasCover = u_Artwork.x > 0.5;
    float fluid = hasCover || !hasScene ? f_Color.r : 0.0;
    if (hasCover && fluid > 0.0) {
        vec2 uv = f_Position / (2.0 * max(halfWidth, halfHeight));
        vec3 cover = fluidCover(uv + 0.10 * vec2(wx, wy), timestamp);
        rgb = mix(rgb, cover, u_Artwork.y);
        float peak = max(cover.r, max(cover.g, cover.b));
        float low = min(cover.r, min(cover.g, cover.b));
        fluid *= mix(1.0, (peak - low) / max(peak, 0.0001), f_Box.w);
    }
    if (hasScene && fluid < 1.0) {
        rgb = mix(blurredScene() * (1.0 - f_Color.g), rgb, fluid);
    }

    vec2 halfSize = vec2(halfWidth, halfHeight);
    vec2 d = abs(f_Position) - halfSize + radius;
    float dis = length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - radius;
    float mask = 1.0 - aastep(dis);

    // Desktop exports have no scene behind the HUD. Composite black as translucent
    // instead of baking in the game's world or sampling the fallback artwork as scenery.
    if (!hasScene && fluid < 1.0) {
        float coverage = mix(f_Color.g, 1.0, fluid);
        rgb *= fluid / max(coverage, 0.0001);
        mask *= coverage;
    }
    fragColor = vec4(rgb, mask * f_Color.a);
}
