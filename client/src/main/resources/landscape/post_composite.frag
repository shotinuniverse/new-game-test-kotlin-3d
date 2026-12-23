uniform sampler2D scene;
uniform sampler2D bloom;
uniform vec2 texel;
uniform float daylight;
uniform float time;
uniform sampler2D sceneDepth;
uniform sampler2D shadowMap;
uniform mat4 shadowMatrix;
uniform mat4 invViewProjection;
uniform float shadowStrength;
uniform float shadowOn;
varying vec2 uv;

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);
}

void main() {
    vec3 c = texture2D(scene, uv).rgb;
    // Light edge-aware softening: smooths stair-stepped far ridges without turning the frame to mush.
    vec3 n = texture2D(scene, uv + vec2(0.0, texel.y)).rgb;
    vec3 s = texture2D(scene, uv - vec2(0.0, texel.y)).rgb;
    vec3 e = texture2D(scene, uv + vec2(texel.x, 0.0)).rgb;
    vec3 w = texture2D(scene, uv - vec2(texel.x, 0.0)).rgb;
    float hi = max(max(luma(n), luma(s)), max(luma(e), luma(w)));
    float lo = min(min(luma(n), luma(s)), min(luma(e), luma(w)));
    float edge = smoothstep(0.035, 0.30, hi - lo) * (1.0 - 0.55 * smoothstep(0.62, 0.95, luma(c)));
    c = mix(c, (c * 2.0 + n + s + e + w) / 6.0, 0.38 * edge);

    // Reconstruct the visible world point from scene depth, project it into the sun/moon
    // depth map and apply a small PCF kernel. Emissive (bright) pixels are mostly protected.
    if (shadowOn > 0.5) {
        float sd = texture2D(sceneDepth, uv).r;
        // With a perspective 0.1..200 depth range even a 20 m wall is ~0.9994 in the
        // buffer; only the cleared sky stays exactly 1.0. The old .9997 guard rejected
        // almost the whole visible town before world reconstruction.
        if (sd < 0.99999) {
            vec4 w = invViewProjection * vec4(uv * 2.0 - 1.0, sd * 2.0 - 1.0, 1.0);
            w /= w.w;
            vec4 lp = shadowMatrix * vec4(w.xyz, 1.0);
            lp /= lp.w;
            if (lp.x > 0.001 && lp.x < 0.999 && lp.y > 0.001 && lp.y < 0.999 && lp.z < 0.999) {
                float occ = 0.0;
                for (int sy = -1; sy <= 1; sy++) {
                    for (int sx = -1; sx <= 1; sx++) {
                        float d = texture2D(shadowMap, lp.xy + vec2(float(sx), float(sy)) * 0.00065).r;
                        occ += step(d + 0.0014, lp.z);
                    }
                }
                occ /= 9.0;
                float protect = smoothstep(0.52, 0.95, luma(c));
                c *= mix(1.0, 0.50, occ * shadowStrength * (1.0 - 0.70 * protect));
            }
        }
    }

    vec3 glow = texture2D(bloom, uv).rgb;
    float night = clamp(1.0 - daylight, 0.0, 1.0);
    float day = smoothstep(0.18, 0.90, daylight);
    float l = luma(c);

    // Dusk and night: pull the overcast world into blue-black while keeping the lamps amber.
    vec3 nightTint = vec3(0.62, 0.70, 0.87);
    c *= mix(vec3(1.0), nightTint, night);
    c += glow * mix(vec3(0.78, 0.70, 0.60) * 0.70, vec3(1.08, 0.84, 0.60) * 1.45, night);
    // The pre-grade palette was authored around dusk. Lift the whole scene at real daytime
    // so noon under the sun does not read as a moonlit night with a brighter sky pasted on.
    c *= mix(1.0, 1.30, day);

    // Gentle painted-film grade: slightly lifted cool shadows, warm highlights, a soft S-curve.
    c = mix(vec3(luma(c)), c, 1.08);
    c *= mix(vec3(1.035, 1.012, 0.965), vec3(1.025, 1.0, 0.95), night);
    c += vec3(-0.004, 0.006, 0.016) * (1.0 - smoothstep(0.0, 0.42, luma(c))) * mix(0.45, 1.0, night);
    c = clamp(c, 0.0, 1.0);
    c = mix(c, c * c * (3.0 - 2.0 * c), 0.22);
    c = pow(max(c, 0.0), vec3(mix(0.96, 0.82, day)));

    // Vignette and the faint tooth of an oiled canvas / film grain.
    vec2 q = uv * 2.0 - 1.0;
    float vignette = smoothstep(1.42, 0.32, length(q * vec2(0.93, 1.0)));
    c *= mix(0.58, 1.0, vignette);
    float grain = hash(gl_FragCoord.xy + floor(time * 18.0) * vec2(13.7, 7.3));
    c += (grain - 0.5) * 0.010;
    gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
