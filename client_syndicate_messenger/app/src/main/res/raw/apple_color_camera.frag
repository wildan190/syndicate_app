#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
in vec2 vTexCoord;
layout(location = 0) out vec4 outColor;
uniform samplerExternalOES uImage;
uniform sampler3D uColorLut;
uniform vec2 uTexelSize;
uniform float uStrength;
uniform mat4 uSurfaceTransform;

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
vec2 cameraUv(vec2 uv) { return (uSurfaceTransform * vec4(uv, 0.0, 1.0)).xy; }
vec3 sampleCamera(vec2 uv) { return texture(uImage, cameraUv(uv)).rgb; }

vec3 processColor(vec2 uv) {
    vec3 center = sampleCamera(uv);
    vec3 mapped = texture(uColorLut, clamp(center, 0.0, 1.0)).rgb;
    float y = luma(mapped);
    float highlight = smoothstep(0.68, 0.98, y);
    vec3 shoulder = mapped - max(mapped - vec3(0.70), vec3(0.0)) * (0.30 * highlight);
    mapped = mix(mapped, shoulder, highlight);

    float north = luma(sampleCamera(uv + vec2(0.0, uTexelSize.y)));
    float south = luma(sampleCamera(uv - vec2(0.0, uTexelSize.y)));
    float east = luma(sampleCamera(uv + vec2(uTexelSize.x, 0.0)));
    float west = luma(sampleCamera(uv - vec2(uTexelSize.x, 0.0)));
    float detail = luma(center) - 0.25 * (north + south + east + west);
    float edge = smoothstep(0.012, 0.075, abs(detail));
    float shadowGate = smoothstep(0.045, 0.18, luma(center));
    float skin = smoothstep(0.025, 0.13, center.r - center.g) *
                 (1.0 - smoothstep(0.18, 0.42, abs(center.g - center.b)));
    float amount = uStrength * edge * shadowGate * (1.0 - 0.60 * skin);
    mapped = clamp(mapped + vec3(clamp(detail * amount, -0.035, 0.035)), 0.0, 1.0);
    return mapped;
}

void main() {
    vec4 source = texture(uImage, cameraUv(vTexCoord));
    outColor = vec4(processColor(vTexCoord), source.a);
}
