layout(push_constant) uniform ShapePC {
    mat4 viewProj;
    vec4 timeWobble; // x 量化时间，y 抖动幅度
    vec4 accent;
} pc;
