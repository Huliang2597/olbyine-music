#version 450
// 显影：一张盖满屏幕的大三角形（顶点由序号生成）
layout(location = 0) out vec2 vUv;
void main() {
    vec2 p = vec2(gl_VertexIndex == 1 ? 3.0 : -1.0, gl_VertexIndex == 2 ? 3.0 : -1.0);
    vUv = p * 0.5 + 0.5;
    gl_Position = vec4(p.x, -p.y, 0.0, 1.0);
}
