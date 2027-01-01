package com.olbyine.music.xposed

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.reflect.Field
import java.lang.reflect.Modifier

/** 应用自己的进程里被 LSPosed 改成返回 true，用来在设置页显示“模块已激活”。 */
object XposedStatus {
    @JvmStatic
    fun active(): Boolean = false
}

/**
 * LSPosed 模块入口（assets/xposed_init）。作用域：系统界面、媒体控制服务。
 *
 * ColorOS 16 有两道音乐名单：
 * 1. 息屏音乐卡片：SystemUI 的 AodMediaDataListener.aodMediaWhiteList / aodMediaWhiteListExp，写死在代码里，默认只有 Spotify
 *    （参考 HungNoPro/Color-Lyric-16 的 “AOD all-player whitelist unlock”）。
 * 2. 流体云 / 锁屏媒体卡：SystemUI 的 OplusMediaRusUpdateManager.getRusWhiteList，经 AIDL 发给
 *    com.oplus.mediacontroller 的 SlMediaService.setWhiteList（参考 furry-Huxiaomo/trim-music-fluid-cloud）。
 * ColorOS 16、17 的锁屏岛和锁屏歌词页另有一道：SystemUI 的 MediaActionPrioritySelectorImpl 按包名给“歌词入口”，
 * 不在名单里的播放器是 0，歌词发过去也不显示（参考 Andrea-lyz/ColorOS-Live-Lyrics-Bridge）。
 * 这里只把 Olbyine 自己加进这些名单，不放开别的应用。
 */
class SystemUiHook : IXposedHookLoadPackage {
    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        when (lpparam.packageName) {
            SELF -> hookSelf(lpparam.classLoader)
            SYSTEM_UI -> hookSystemUi(lpparam)
            MEDIA_CONTROLLER -> hookMediaController(lpparam)
        }
    }

    private fun hookSelf(cl: ClassLoader) {
        runCatching {
            val m = Class.forName(XposedStatus::class.java.name, false, cl).getDeclaredMethod("active")
            XposedBridge.hookMethod(m, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.setResult(true)
                }
            })
        }
    }

    private fun hookSystemUi(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader
        val names = classNames(lpparam) { it.contains("Media") || it.contains("Aod") }
        var hooked = 0
        // 1. 息屏音乐名单
        val aodClasses = (listOf("com.oplusos.systemui.aod.mediapanel.AodMediaDataListener") +
            names.filter { it.endsWith(".AodMediaDataListener") }).distinct()
        for (name in aodClasses) {
            val c = load(cl, name) ?: continue
            hooked += patchWhiteListClass(c)
        }
        // 2. 流体云 / 锁屏媒体卡名单（云控 + 本地兜底）
        for (name in names.filter { it.endsWith("MediaRusUpdateManager") || it.endsWith("MediaSeedlingController") }) {
            val c = load(cl, name) ?: continue
            hooked += patchWhiteListClass(c)
        }
        // 3. 锁屏岛、锁屏歌词页、息屏歌词的入口
        var lyrics = 0
        for (name in names.filter { it.endsWith("MediaActionPrioritySelectorImpl") || it.contains(".AodMediaDataListener") }) {
            lyrics += openLyricEntrance(load(cl, name) ?: continue)
        }
        log("SystemUI：已处理 $hooked 处名单、$lyrics 处歌词入口（扫描到 ${names.size} 个相关类）")
    }

    private fun openLyricEntrance(c: Class<*>): Int {
        var count = 0
        for (m in c.declaredMethods) {
            if (Modifier.isAbstract(m.modifiers) || m.parameterTypes.none { it == String::class.java }) continue
            val bool = m.returnType == Boolean::class.javaPrimitiveType
            val answer: (XC_MethodHook.MethodHookParam) -> Any? = when {
                m.name == "getLyricEntrance" && m.returnType == Int::class.javaPrimitiveType -> { p -> if (p.getResult() == 0) LYRIC_ENTRANCE else null }
                // 这首歌真有歌词才放行，不然会点出一页空白
                m.name == "resolveLyricSupport" && bool -> { p ->
                    val metadata = p.args.firstNotNullOfOrNull { it as? android.media.MediaMetadata }
                    if (metadata == null || metadata.getString(LYRIC_KEY) != null) true else null
                }
                m.name.startsWith("isAodMediaSupport") && bool -> { _ -> true }
                else -> continue
            }
            runCatching {
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (param.args?.any { it == SELF } == true) answer(param)?.let(param::setResult)
                    }
                })
                count++
            }
        }
        return count
    }

    private fun hookMediaController(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader
        val names = classNames(lpparam) { it.contains("SlMediaService") || it.contains("MediaService") }
        var hooked = 0
        for (name in names) {
            val c = load(cl, name) ?: continue
            for (m in c.declaredMethods) {
                if (!m.name.contains("WhiteList", ignoreCase = true)) continue
                val idx = m.parameterTypes.indexOfFirst { it == String::class.java }
                if (idx < 0) continue
                runCatching {
                    XposedBridge.hookMethod(m, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val args = param.args ?: return
                            (args.getOrNull(idx) as? String)?.let { args[idx] = withSelf(it) }
                        }
                    })
                    hooked++
                }
            }
            hooked += patchWhiteListClass(c)
        }
        log("媒体控制服务：已处理 $hooked 处名单")
    }

    /** 名单字段（静态或实例）和返回名单的方法都补上 Olbyine；判断“是否在名单里”的方法遇到 Olbyine 直接返回 true。 */
    private fun patchWhiteListClass(c: Class<*>): Int {
        var count = 0
        val listFields = c.declaredFields.filter { isWhiteName(it.name) && isListish(it.type) }
        for (f in listFields) {
            if (Modifier.isStatic(f.modifiers)) runCatching { patchStatic(f); count++ }
        }
        for (m in c.declaredMethods) {
            if (Modifier.isAbstract(m.modifiers)) continue
            val listResult = isListish(m.returnType) && (isWhiteName(m.name) || m.name.startsWith("access\$get") && isWhiteName(m.name))
            val checker = (m.returnType == Boolean::class.javaPrimitiveType) && isWhiteName(m.name) &&
                m.parameterTypes.any { it == String::class.java }
            if (!listResult && !checker) continue
            runCatching {
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (listResult) {
                            param.setResult(withSelf(param.getResult()))
                            // 实例里缓存的名单字段也一起补上，类内部直接读字段时同样生效
                            param.thisObject?.let { obj ->
                                for (f in listFields) if (!Modifier.isStatic(f.modifiers)) runCatching {
                                    f.isAccessible = true
                                    f.set(obj, withSelf(f.get(obj)))
                                }
                            }
                            for (f in listFields) if (Modifier.isStatic(f.modifiers)) runCatching { patchStatic(f) }
                        } else if (param.args?.any { it == SELF } == true) {
                            param.setResult(true)
                        }
                    }
                })
                count++
            }
        }
        return count
    }

    private fun patchStatic(f: Field) {
        f.isAccessible = true
        val old = f.get(null)
        val next = withSelf(old)
        if (next !== old) f.set(null, next)
    }

    private fun isWhiteName(name: String) = name.contains("white", ignoreCase = true)

    private fun isListish(type: Class<*>) =
        Collection::class.java.isAssignableFrom(type) || type == String::class.java ||
            (type.isArray && type.componentType == String::class.java)

    /** 往各种形式的名单里加上 Olbyine；已经有了就原样返回。 */
    @Suppress("UNCHECKED_CAST")
    private fun withSelf(value: Any?): Any? = when (value) {
        null -> null
        is String -> when {
            value.contains(SELF) -> value
            value.isBlank() -> value
            value.trimEnd().endsWith("]") -> value.substring(0, value.lastIndexOf(']')).trimEnd() + ", " + SELF + "]"
            value.contains(",") || value.contains(".") -> "$value,$SELF"
            else -> value
        }
        is List<*> -> if (value.contains(SELF)) value else ArrayList<Any?>(value).apply { add(SELF) }
        is Set<*> -> if (value.contains(SELF)) value else LinkedHashSet<Any?>(value).apply { add(SELF) }
        is Collection<*> -> if (value.contains(SELF)) value else ArrayList<Any?>(value).apply { add(SELF) }
        is Array<*> -> if (value.contains(SELF)) value else (value as Array<String>) + SELF
        else -> value
    }

    private fun load(cl: ClassLoader, name: String): Class<*>? = runCatching { Class.forName(name, false, cl) }.getOrNull()

    /** 列出宿主安装包里的类名（只留符合条件的），用来找混淆前后包名会变的类。 */
    private fun classNames(lpparam: XC_LoadPackage.LoadPackageParam, keep: (String) -> Boolean): List<String> {
        val apk = runCatching {
            val info = lpparam.javaClass.getField("appInfo").get(lpparam) as android.content.pm.ApplicationInfo
            info.sourceDir
        }.getOrNull() ?: return emptyList()
        return runCatching {
            @Suppress("DEPRECATION")
            val dex = dalvik.system.DexFile(apk)
            val out = ArrayList<String>()
            val e = dex.entries()
            while (e.hasMoreElements()) {
                val n = e.nextElement()
                if (keep(n)) out += n
            }
            runCatching { dex.close() }
            out
        }.getOrElse {
            log("列类名失败：$it")
            emptyList()
        }
    }

    private fun log(text: String) = runCatching { XposedBridge.log("[Olbyine] $text") }

    companion object {
        const val SELF = "com.olbyine.music"
        const val SYSTEM_UI = "com.android.systemui"
        const val MEDIA_CONTROLLER = "com.oplus.mediacontroller"
        private const val LYRIC_KEY = "lyricInfo"
        /** 4 全景息屏 + 16 锁屏和通知栏歌词 + 32 媒体面板标题 */
        private const val LYRIC_ENTRANCE = 52
    }
}
