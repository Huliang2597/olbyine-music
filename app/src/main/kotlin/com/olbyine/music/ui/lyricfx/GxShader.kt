// olbyine：把 GLSL ES 3.00 的着色器改写成 Vulkan 能吃的 GLSL ES 3.10（GxVk 用）。
// - 先去注释、按 #if / #ifdef 展开条件块（#define 保留给编译器）；
// - 普通 uniform 搬进 std140 的 uniform 块（顶点着色器 set 0 binding 0，片元着色器 binding 1），偏移由这里算；
// - sampler 换成 set 1 的 binding；顶点输入、varying、片元输出补上 location；
// - gl_VertexID / gl_InstanceID 换成 Vulkan 的名字；顶点着色器最后把深度从 [-w, w] 挪到 [0, w]；
// - 片元着色器里的 gl_FragCoord 换成 _gxFC()，由 push constant 决定要不要上下翻（画到输出面时翻）。
// 遇到认不出的写法就抛 IllegalStateException，渲染器随之退回 OpenGL ES。
package com.olbyine.music.ui.lyricfx

/** std140 里的一种类型：base 0 float / 1 int / 2 uint / 3 bool；comps 每列分量数；cols 列数（标量和向量是 1）。 */
internal class GxType(val base: Int, val comps: Int, val cols: Int) {
    val matrix: Boolean get() = cols > 1
    val align: Int get() = if (cols > 1) 16 else when (comps) { 1 -> 4; 2 -> 8; else -> 16 }
    val size: Int get() = if (cols > 1) cols * 16 else comps * 4
    /** 当 varying 时占几个 location。 */
    val slots: Int get() = cols

    companion object {
        fun of(name: String): GxType? = when (name) {
            "float" -> GxType(0, 1, 1); "vec2" -> GxType(0, 2, 1); "vec3" -> GxType(0, 3, 1); "vec4" -> GxType(0, 4, 1)
            "int" -> GxType(1, 1, 1); "ivec2" -> GxType(1, 2, 1); "ivec3" -> GxType(1, 3, 1); "ivec4" -> GxType(1, 4, 1)
            "uint" -> GxType(2, 1, 1); "uvec2" -> GxType(2, 2, 1); "uvec3" -> GxType(2, 3, 1); "uvec4" -> GxType(2, 4, 1)
            "bool" -> GxType(3, 1, 1); "bvec2" -> GxType(3, 2, 1); "bvec3" -> GxType(3, 3, 1); "bvec4" -> GxType(3, 4, 1)
            "mat2" -> GxType(0, 2, 2); "mat3" -> GxType(0, 3, 3); "mat4" -> GxType(0, 4, 4)
            "mat2x2" -> GxType(0, 2, 2); "mat3x3" -> GxType(0, 3, 3); "mat4x4" -> GxType(0, 4, 4)
            else -> null
        }
    }
}

/** 一个普通 uniform：在顶点 / 片元两个块里的偏移（没有就是 -1）。 */
internal class GxUniform(val name: String, val type: GxType, val array: Int) {
    var vsOffset = -1
    var fsOffset = -1
    /** 数组元素间距（std140：16 的倍数）。 */
    val stride: Int get() = if (type.matrix) type.cols * 16 else 16
    val count: Int get() = if (array > 0) array else 1
    val footprint: Int get() = if (array > 0) stride * array else type.size
}

internal class GxProgramLayout(
    val vs: String,
    val fs: String,
    val uniforms: List<GxUniform>,
    val samplers: List<String>,
    val vsUboSize: Int,
    val fsUboSize: Int,
    /** 顶点输入：名字 → location。 */
    val attribs: Map<String, Int>,
)

internal object GxShader {
    const val MAX_UBO = 16384

    fun convert(vsSrc: String, fsSrc: String, bound: Map<String, Int>): GxProgramLayout {
        val vsPre = Pre(upgrade100(stripComments(vsSrc), vertex = true))
        val fsPre = Pre(upgrade100(stripComments(fsSrc), vertex = false))
        val vsDecls = declarations(vsPre)
        val fsDecls = declarations(fsPre)

        val uniforms = LinkedHashMap<String, GxUniform>()
        val samplers = ArrayList<String>()
        val samplerTypes = HashMap<String, String>()

        fun collectUniforms(decls: List<Decl>, vertex: Boolean): Int {
            var off = 0
            for (d in decls) {
                if (d.storage != "uniform") continue
                for (v in d.vars) {
                    if (d.type.startsWith("sampler") || d.type.startsWith("isampler") || d.type.startsWith("usampler")) {
                        val prev = samplerTypes[v.name]
                        if (prev != null && prev != d.type) throw IllegalStateException("sampler ${v.name} type mismatch")
                        if (prev == null) { samplers += v.name; samplerTypes[v.name] = d.type }
                        continue
                    }
                    val t = GxType.of(d.type) ?: throw IllegalStateException("unsupported uniform type ${d.type} ${v.name}")
                    val u = uniforms.getOrPut(v.name) { GxUniform(v.name, t, v.array) }
                    if (u.type.base != t.base || u.type.comps != t.comps || u.type.cols != t.cols || u.array != v.array) {
                        throw IllegalStateException("uniform ${v.name} differs between stages")
                    }
                    val align = if (v.array > 0) 16 else t.align
                    off = (off + align - 1) / align * align
                    if (vertex) u.vsOffset = off else u.fsOffset = off
                    off += u.footprint
                }
            }
            return (off + 15) / 16 * 16
        }
        val vsUbo = collectUniforms(vsDecls, true)
        val fsUbo = collectUniforms(fsDecls, false)
        if (vsUbo > MAX_UBO || fsUbo > MAX_UBO) throw IllegalStateException("uniform block too large ($vsUbo / $fsUbo)")

        // 顶点输入
        val attribs = LinkedHashMap<String, Int>()
        val used = HashSet<Int>()
        val vsInputs = vsDecls.filter { it.storage == "in" }
        for (d in vsInputs) d.location?.let { loc -> for ((i, v) in d.vars.withIndex()) { attribs[v.name] = loc + i; used += loc + i } }
        for (d in vsInputs) for (v in d.vars) {
            if (v.name in attribs) continue
            val b = bound[v.name]
            if (b != null && b !in used) { attribs[v.name] = b; used += b }
        }
        for (d in vsInputs) for (v in d.vars) {
            if (v.name in attribs) continue
            var loc = 0
            while (loc in used) loc++
            attribs[v.name] = loc
            used += loc
        }

        // varying：按顶点着色器里的顺序排 location
        val varyings = HashMap<String, Int>()
        var nextVarying = 0
        for (d in vsDecls) if (d.storage == "out") for (v in d.vars) {
            val t = GxType.of(d.type) ?: throw IllegalStateException("unsupported varying type ${d.type}")
            varyings[v.name] = nextVarying
            nextVarying += t.slots * maxOf(1, v.array)
        }
        for (d in fsDecls) if (d.storage == "in") for (v in d.vars) {
            if (v.name in varyings) continue
            val t = GxType.of(d.type) ?: throw IllegalStateException("unsupported varying type ${d.type}")
            varyings[v.name] = nextVarying
            nextVarying += t.slots * maxOf(1, v.array)
        }

        val samplerBinding = samplers.withIndex().associate { it.value to it.index }
        val vsOut = rewrite(vsPre, vsDecls, vertex = true, uniforms, samplerBinding, attribs, varyings)
        val fsOut = rewrite(fsPre, fsDecls, vertex = false, uniforms, samplerBinding, attribs, varyings)
        return GxProgramLayout(vsOut, fsOut, uniforms.values.toList(), samplers, vsUbo, fsUbo, attribs)
    }

    // -----------------------------------------------------------------------------------------
    // 改写

    private fun rewrite(
        pre: Pre,
        decls: List<Decl>,
        vertex: Boolean,
        uniforms: Map<String, GxUniform>,
        samplerBinding: Map<String, Int>,
        attribs: Map<String, Int>,
        varyings: Map<String, Int>,
    ): String {
        val src = pre.text
        val sb = StringBuilder(src.length + 1024)
        var pos = 0
        var blockDone = false
        var nextOut = 0
        val usedOut = HashSet<Int>()
        if (!vertex) for (d in decls) if (d.storage == "out" && d.location != null) for (i in d.vars.indices) usedOut += d.location + i

        val inject = minOf(decls.minOfOrNull { it.start } ?: src.length, pre.firstStatement)

        fun blockText(): String {
            val members = StringBuilder()
            for (d in decls) {
                if (d.storage != "uniform" || d.type.startsWith("sampler") || d.type.startsWith("isampler") || d.type.startsWith("usampler")) continue
                for (v in d.vars) {
                    members.append("    ")
                    if (d.precision != null) members.append(d.precision).append(' ')
                    members.append(d.type).append(' ').append(v.name)
                    if (v.array > 0) members.append('[').append(v.array).append(']')
                    members.append(";\n")
                }
            }
            if (members.isEmpty()) return ""
            val binding = if (vertex) 0 else 1
            val name = if (vertex) "_GxVsU" else "_GxFsU"
            return "layout(std140, set = 0, binding = $binding) uniform $name {\n$members};\n"
        }

        sb.append(src, 0, inject)
        if (!vertex) sb.append(FC_HELPER)
        pos = inject
        for (d in decls.sortedBy { it.start }) {
            sb.append(src, pos, d.start)
            pos = d.end
            val repl = StringBuilder()
            when (d.storage) {
                "uniform" -> {
                    val sampler = d.type.startsWith("sampler") || d.type.startsWith("isampler") || d.type.startsWith("usampler")
                    if (sampler) {
                        for (v in d.vars) {
                            repl.append("layout(set = 1, binding = ").append(samplerBinding.getValue(v.name)).append(") uniform ")
                            // 没写精度的 sampler 在 ES 里默认 lowp：GL 驱动实际按全精度取，Vulkan 驱动会当真用半精度返回，
                            // 深度图被截成 fp16 后町景的描边（深度二阶差分）会把台阶描成墙上的斜线、地上的横线。这里一律按 highp。
                            repl.append(if (d.precision == null || d.precision == "lowp" || d.precision == "mediump") "highp" else d.precision).append(' ')
                            repl.append(d.type).append(' ').append(v.name).append(";\n")
                        }
                    } else if (!blockDone) {
                        repl.append(blockText())
                        blockDone = true
                    }
                }
                "in" -> {
                    for (v in d.vars) {
                        val loc = if (vertex) attribs.getValue(v.name) else varyings.getValue(v.name)
                        repl.append(ioDecl(d, v, loc, "in"))
                    }
                }
                "out" -> {
                    for ((i, v) in d.vars.withIndex()) {
                        val loc = if (vertex) varyings.getValue(v.name) else {
                            if (d.location != null) d.location + i else {
                                while (nextOut in usedOut) nextOut++
                                usedOut += nextOut
                                nextOut
                            }
                        }
                        repl.append(ioDecl(d, v, loc, "out"))
                    }
                }
            }
            sb.append(repl)
        }
        sb.append(src, pos, src.length)

        var out = sb.toString()
        // #version 换成 310 es（Vulkan 的 ES 着色器至少 3.10）
        out = if (VERSION.containsMatchIn(out)) VERSION.replaceFirst(out, "#version 310 es") else "#version 310 es\n$out"
        out = EXTENSION.replace(out, "")
        if (vertex) {
            out = out.replace(VERTEX_ID, "gl_VertexIndex").replace(INSTANCE_ID, "gl_InstanceIndex")
            if (!MAIN.containsMatchIn(out)) throw IllegalStateException("vertex shader without main")
            out = MAIN.replaceFirst(out, "void _gx_main()")
            // 不同程序画同一个面（墙和贴在墙上的招牌、窗格）时深度要逐位一致，不然 LEQUAL 下会互相打架出条纹；
            // Vulkan 驱动比 GL 更爱把乘加合并重排，所以明确要求 gl_Position 不变
            val ver = VERSION.find(out)
            if (ver != null) out = out.substring(0, ver.range.last + 1) + "\ninvariant gl_Position;" + out.substring(ver.range.last + 1)
            out += "\nvoid main() {\n    _gx_main();\n    gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5;\n}\n"
        } else {
            // 只换掉正文里的 gl_FragCoord（助手函数里那几处要留着）
            val at = out.indexOf(FC_HELPER)
            if (at >= 0) {
                val head = out.substring(0, at)
                val tail = out.substring(at + FC_HELPER.length)
                out = head.replace(FRAG_COORD, "_gxFC()") + FC_HELPER + tail.replace(FRAG_COORD, "_gxFC()")
            }
        }
        return out
    }

    /**
     * GLSL ES 1.00（没写 #version 或写 100）先改成 3.00 的写法：attribute / varying 换成 in / out，
     * gl_FragColor 换成自己声明的输出，texture2D 一类换成 texture。
     */
    private fun upgrade100(src: String, vertex: Boolean): String {
        val v = VERSION.find(src)?.value
        if (v != null && !Regex("\\b100\\b").containsMatchIn(v)) return src
        var out = src
        if (v != null) out = VERSION.replaceFirst(out, "")
        if (vertex) {
            out = ATTRIBUTE.replace(out, "in").replace(VARYING, "out")
        } else {
            out = VARYING.replace(out, "in")
            if (FRAG_COLOR.containsMatchIn(out)) {
                out = FRAG_COLOR.replace(out, "_gxFragColor")
                val m = MAIN.find(out) ?: throw IllegalStateException("fragment shader without main")
                out = out.substring(0, m.range.first) + "out highp vec4 _gxFragColor;\n" + out.substring(m.range.first)
            }
        }
        out = TEX_100.replace(out) { r ->
            when (r.groupValues[1]) {
                "texture2DProj" -> "textureProj"
                "texture2DLod", "texture2DLodEXT", "textureCubeLod", "textureCubeLodEXT" -> "textureLod"
                "texture2DProjLod", "texture2DProjLodEXT" -> "textureProjLod"
                else -> "texture"
            }
        }
        return out
    }

    private val ATTRIBUTE = Regex("\\battribute\\b")
    private val VARYING = Regex("\\bvarying\\b")
    private val FRAG_COLOR = Regex("\\bgl_FragColor\\b|\\bgl_FragData\\s*\\[\\s*0\\s*\\]")
    private val TEX_100 = Regex("\\b(texture2DProjLodEXT|texture2DProjLod|texture2DProj|texture2DLodEXT|texture2DLod|texture2D|textureCubeLodEXT|textureCubeLod|textureCube)\\s*(?=\\()")

    private fun ioDecl(d: Decl, v: Var, loc: Int, storage: String): String {
        val sb = StringBuilder()
        sb.append("layout(location = ").append(loc).append(") ")
        for (q in d.aux) sb.append(q).append(' ')
        sb.append(storage).append(' ')
        if (d.precision != null) sb.append(d.precision).append(' ')
        sb.append(d.type).append(' ').append(v.name)
        if (v.array > 0) sb.append('[').append(v.array).append(']')
        sb.append(";\n")
        return sb.toString()
    }

    private const val FC_HELPER = "layout(push_constant) uniform _GxPC { highp vec2 fcFlip; } _gxpc;\n" +
        "highp vec4 _gxFC() { return vec4(gl_FragCoord.x, _gxpc.fcFlip.x + _gxpc.fcFlip.y * gl_FragCoord.y, gl_FragCoord.zw); }\n"

    private val VERSION = Regex("#\\s*version[^\\n]*")
    private val EXTENSION = Regex("(?m)^\\s*#\\s*extension[^\\n]*")
    private val VERTEX_ID = Regex("\\bgl_VertexID\\b")
    private val INSTANCE_ID = Regex("\\bgl_InstanceID\\b")
    private val FRAG_COORD = Regex("\\bgl_FragCoord\\b")
    private val MAIN = Regex("\\bvoid\\s+main\\s*\\(\\s*(void)?\\s*\\)")

    // -----------------------------------------------------------------------------------------
    // 去注释（保留换行，好让行号对得上）

    fun stripComments(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '/' && i + 1 < s.length && s[i + 1] == '/') {
                while (i < s.length && s[i] != '\n') i++
            } else if (c == '/' && i + 1 < s.length && s[i + 1] == '*') {
                i += 2
                while (i < s.length && !(s[i] == '*' && i + 1 < s.length && s[i + 1] == '/')) {
                    if (s[i] == '\n') sb.append('\n')
                    i++
                }
                i += 2
                sb.append(' ')
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    // -----------------------------------------------------------------------------------------
    // 条件编译：只展开 #if 一类，#define 留在原文里

    private class Pre(src: String) {
        val defines = HashMap<String, String>()
        val text: String
        /** 第一句顶层语句（非预处理行）的位置。 */
        val firstStatement: Int

        init {
            val out = StringBuilder(src.length)
            // 每层：[外层是否生效, 本层是否已有分支成立]
            val stack = ArrayList<BooleanArray>()
            var active = true
            for (line in src.split('\n')) {
                val t = line.trim()
                if (t.startsWith("#")) {
                    val d = t.substring(1).trim()
                    val kw = d.takeWhile { it.isLetter() }
                    val rest = d.substring(kw.length).trim()
                    var keep = false
                    when (kw) {
                        "if", "ifdef", "ifndef" -> {
                            val cond = if (!active) false else when (kw) {
                                "ifdef" -> rest.trim() in defines
                                "ifndef" -> rest.trim() !in defines
                                else -> Expr(rest, defines).eval() != 0L
                            }
                            stack += booleanArrayOf(active, cond)
                            active = active && cond
                        }
                        "elif" -> {
                            val top = stack.lastOrNull() ?: throw IllegalStateException("#elif without #if")
                            if (!top[0] || top[1]) active = false else {
                                val cond = Expr(rest, defines).eval() != 0L
                                active = cond
                                top[1] = cond
                            }
                        }
                        "else" -> {
                            val top = stack.lastOrNull() ?: throw IllegalStateException("#else without #if")
                            active = top[0] && !top[1]
                            top[1] = true
                        }
                        "endif" -> {
                            val top = stack.removeLastOrNull() ?: throw IllegalStateException("#endif without #if")
                            active = top[0]
                        }
                        "define" -> if (active) {
                            val name = rest.takeWhile { it.isLetterOrDigit() || it == '_' }
                            val after = rest.substring(name.length)
                            defines[name] = if (after.startsWith("(")) "" else after.trim()
                            keep = true
                        }
                        "undef" -> if (active) { defines.remove(rest.trim()); keep = true }
                        else -> keep = active
                    }
                    out.append(if (keep) line else "")
                } else {
                    out.append(if (active) line else "")
                }
                out.append('\n')
            }
            text = out.toString()
            var first = text.length
            var lineStart = true
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '\n') { lineStart = true; i++; continue }
                if (c.isWhitespace()) { i++; continue }
                if (lineStart && c == '#') { while (i < text.length && text[i] != '\n') i++; continue }
                first = i
                break
            }
            firstStatement = first
        }
    }

    /** #if 表达式和数组长度用的小求值器。 */
    private class Expr(src: String, private val defines: Map<String, String>, private val depth: Int = 0) {
        private val toks = tokenize(src)
        private var p = 0

        fun eval(): Long {
            if (toks.isEmpty()) return 0
            val v = or()
            return v
        }

        private fun peek() = toks.getOrNull(p)
        private fun next() = toks[p++]
        private fun or(): Long { var v = and(); while (peek() == "||") { next(); val r = and(); v = if (v != 0L || r != 0L) 1 else 0 }; return v }
        private fun and(): Long { var v = eq(); while (peek() == "&&") { next(); val r = eq(); v = if (v != 0L && r != 0L) 1 else 0 }; return v }
        private fun eq(): Long {
            var v = rel()
            while (peek() == "==" || peek() == "!=") { val op = next(); val r = rel(); v = if ((v == r) == (op == "==")) 1 else 0 }
            return v
        }
        private fun rel(): Long {
            var v = add()
            while (peek() in setOf("<", ">", "<=", ">=")) {
                val op = next(); val r = add()
                v = if (when (op) { "<" -> v < r; ">" -> v > r; "<=" -> v <= r; else -> v >= r }) 1 else 0
            }
            return v
        }
        private fun add(): Long {
            var v = mul()
            while (peek() == "+" || peek() == "-") { val op = next(); val r = mul(); v = if (op == "+") v + r else v - r }
            return v
        }
        private fun mul(): Long {
            var v = unary()
            while (peek() == "*" || peek() == "/" || peek() == "%") {
                val op = next(); val r = unary()
                v = when (op) { "*" -> v * r; "/" -> if (r == 0L) 0 else v / r; else -> if (r == 0L) 0 else v % r }
            }
            return v
        }
        private fun unary(): Long = when (peek()) {
            "!" -> { next(); if (unary() == 0L) 1 else 0 }
            "-" -> { next(); -unary() }
            "+" -> { next(); unary() }
            "~" -> { next(); unary().inv() }
            else -> primary()
        }
        private fun primary(): Long {
            val t = peek() ?: return 0
            next()
            if (t == "(") { val v = or(); if (peek() == ")") next(); return v }
            if (t == "defined") {
                val paren = peek() == "("
                if (paren) next()
                val name = next()
                if (paren && peek() == ")") next()
                return if (name in defines) 1 else 0
            }
            if (t[0].isDigit()) return parseNumber(t)
            val def = defines[t] ?: return 0
            if (depth > 16) return 0
            return Expr(def, defines, depth + 1).eval()
        }

        companion object {
            fun parseNumber(t: String): Long {
                val s = t.trimEnd('u', 'U', 'l', 'L')
                return when {
                    s.startsWith("0x") || s.startsWith("0X") -> s.substring(2).toLongOrNull(16) ?: 0
                    s.length > 1 && s.startsWith("0") && s.all { it.isDigit() } -> s.toLongOrNull(8) ?: 0
                    else -> s.toLongOrNull() ?: s.toDoubleOrNull()?.toLong() ?: 0
                }
            }

            fun tokenize(s: String): List<String> {
                val out = ArrayList<String>()
                var i = 0
                while (i < s.length) {
                    val c = s[i]
                    when {
                        c.isWhitespace() -> i++
                        c.isLetter() || c == '_' -> {
                            val st = i
                            while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
                            out += s.substring(st, i)
                        }
                        c.isDigit() || (c == '.' && i + 1 < s.length && s[i + 1].isDigit()) -> {
                            val st = i
                            while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '.')) i++
                            out += s.substring(st, i)
                        }
                        else -> {
                            val two = if (i + 1 < s.length) s.substring(i, i + 2) else ""
                            if (two in setOf("&&", "||", "==", "!=", "<=", ">=", "<<", ">>")) { out += two; i += 2 } else { out += c.toString(); i++ }
                        }
                    }
                }
                return out
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // 顶层声明

    private class Var(val name: String, val array: Int)

    private class Decl(
        val start: Int,
        val end: Int,
        val storage: String,
        val type: String,
        val precision: String?,
        val aux: List<String>,
        val location: Int?,
        val vars: List<Var>,
    )

    private val STORAGE = setOf("uniform", "in", "out")
    private val AUX = setOf("flat", "smooth", "centroid", "invariant", "noperspective")
    private val PRECISION = setOf("highp", "mediump", "lowp")

    private fun declarations(pre: Pre): List<Decl> {
        val s = pre.text
        val res = ArrayList<Decl>()
        var i = 0
        var brace = 0
        var paren = 0
        var start = -1
        var lineStart = true
        while (i < s.length) {
            val c = s[i]
            if (c == '\n') { lineStart = true; i++; continue }
            if (c.isWhitespace()) { i++; continue }
            if (lineStart && c == '#') { while (i < s.length && s[i] != '\n') i++; continue }
            lineStart = false
            if (brace == 0 && start < 0) start = i
            when (c) {
                '(' -> paren++
                ')' -> paren--
                '{' -> brace++
                '}' -> {
                    brace--
                    if (brace == 0 && start >= 0) {
                        val head = s.substring(start, i)
                        if (!Regex("\\bstruct\\b").containsMatchIn(head.substringBefore('{'))) {
                            // 函数体结束
                            if (Regex("^\\s*(layout\\s*\\([^)]*\\)\\s*)?uniform\\b").containsMatchIn(head)) {
                                throw IllegalStateException("uniform blocks are not supported")
                            }
                            start = -1
                        }
                    }
                }
                ';' -> if (brace == 0 && paren == 0 && start >= 0) {
                    parseDecl(s.substring(start, i), start, i + 1, pre.defines)?.let { res += it }
                    start = -1
                }
            }
            i++
        }
        return res
    }

    private fun parseDecl(text: String, start: Int, end: Int, defines: Map<String, String>): Decl? {
        val toks = Expr.tokenize(text)
        var p = 0
        var location: Int? = null
        var storage: String? = null
        var precision: String? = null
        val aux = ArrayList<String>()
        while (p < toks.size) {
            val t = toks[p]
            when {
                t == "layout" -> {
                    // layout ( ... )
                    var depth = 0
                    val inner = ArrayList<String>()
                    p++
                    while (p < toks.size) {
                        val u = toks[p]
                        if (u == "(") { depth++; if (depth > 1) inner += u } else if (u == ")") { depth--; if (depth == 0) break else inner += u } else inner += u
                        p++
                    }
                    p++
                    val li = inner.indexOf("location")
                    if (li >= 0 && li + 2 < inner.size && inner[li + 1] == "=") {
                        location = Expr(inner[li + 2], defines).eval().toInt()
                    }
                }
                t in STORAGE -> { storage = t; p++ }
                t in AUX -> { aux += t; p++ }
                t in PRECISION -> { precision = t; p++ }
                t == "const" || t == "precision" -> return null
                else -> break
            }
        }
        if (storage == null) return null
        if (p >= toks.size) return null
        val type = toks[p++]
        if (p < toks.size && toks[p] == "{") throw IllegalStateException("interface blocks are not supported")
        val vars = ArrayList<Var>()
        while (p < toks.size) {
            val name = toks[p++]
            var array = 0
            if (p < toks.size && toks[p] == "[") {
                p++
                val expr = StringBuilder()
                while (p < toks.size && toks[p] != "]") { expr.append(toks[p]).append(' '); p++ }
                p++
                array = Expr(expr.toString(), defines).eval().toInt()
                if (array <= 0) throw IllegalStateException("bad array size for $name")
            }
            if (p < toks.size && toks[p] == "=") throw IllegalStateException("initialized declaration $name not supported")
            vars += Var(name, array)
            if (p < toks.size && toks[p] == ",") p++ else break
        }
        if (vars.isEmpty()) return null
        return Decl(start, end, storage, type, precision, aux, location, vars)
    }
}
