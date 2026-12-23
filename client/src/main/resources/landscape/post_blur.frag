uniform sampler2D image;
uniform vec2 stepSize;
varying vec2 uv;

void main() {
    vec3 c = texture2D(image, uv).rgb * 0.2270270270;
    c += texture2D(image, uv + stepSize * 1.3846153846).rgb * 0.3162162162;
    c += texture2D(image, uv - stepSize * 1.3846153846).rgb * 0.3162162162;
    c += texture2D(image, uv + stepSize * 3.2307692308).rgb * 0.0702702703;
    c += texture2D(image, uv - stepSize * 3.2307692308).rgb * 0.0702702703;
    gl_FragColor = vec4(c, 1.0);
}
