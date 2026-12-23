uniform sampler2D scene;
uniform vec2 texel;
varying vec2 uv;

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

void main() {
    // A small box prefilter before the half-resolution bright pass keeps thin mullions from flickering.
    vec3 c = texture2D(scene, uv + texel * vec2(-0.5, -0.5)).rgb;
    c += texture2D(scene, uv + texel * vec2(0.5, -0.5)).rgb;
    c += texture2D(scene, uv + texel * vec2(-0.5, 0.5)).rgb;
    c += texture2D(scene, uv + texel * vec2(0.5, 0.5)).rgb;
    c *= 0.25;
    float l = luma(c);
    const float threshold = 0.58;
    const float knee = 0.16;
    float soft = clamp((l - threshold + knee) / (2.0 * knee), 0.0, 1.0);
    soft = soft * soft * knee;
    float contribution = max(soft, l - threshold) / max(l, 0.0001);
    // Keep the firelight warm, but let moonlight and bright stone only feed a restrained halo.
    vec3 steam = mix(vec3(1.0), vec3(1.08, 0.94, 0.76), smoothstep(0.60, 0.90, c.r - c.b));
    gl_FragColor = vec4(c * contribution * steam, 1.0);
}
