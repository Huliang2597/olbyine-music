layout(push_constant) uniform GlyphPC {
    mat4 viewProj;
    float time;
    float reveal;
    float melt;
    float pop;
    float shakeTime;
    float wobble;
} pc;
