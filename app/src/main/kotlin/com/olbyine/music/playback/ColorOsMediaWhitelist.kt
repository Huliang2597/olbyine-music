package com.olbyine.music.playback

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * ColorOS 的媒体流体云（息屏音乐卡片、锁屏媒体卡、状态栏胶囊）只给 SystemUI 白名单里的播放器显示。
 * 白名单存在 SystemUI 的 SharedPreferences：oplus_media_controller_config_sp.xml 里的 rus_content_key（包名集合），
 * 由 OPPO 云控下发。有 Root 时把本应用包名加进去，再重启 SystemUI 和媒体控制服务让它重新读取。
 * 云控更新可能把名单覆盖掉，所以应用启动时检查一次，丢了就补回去。
 *
 * ColorOS 16、17 的锁屏岛和锁屏歌词页另看云控配置 app_systemui_oplus_media_controller_config 里每个包名的 lyricEntrance，
 * 见 [openLyrics]。
 */
internal object ColorOsMediaWhitelist {
    private const val SP_NAME = "oplus_media_controller_config_sp.xml"
    private const val SET_KEY = "rus_content_key"
    private const val PREFS = "coloros_whitelist"
    private const val KEY_WANTED = "wanted"

    sealed interface Status {
        data object NoRoot : Status
        data object NotColorOs : Status
        data object Listed : Status
        data class Added(val total: Int) : Status
        data object NotListed : Status
        data class Failed(val reason: String) : Status
    }

    fun isColorOs(): Boolean = runCatching {
        val brand = android.os.Build.MANUFACTURER.lowercase()
        brand.contains("oppo") || brand.contains("oneplus") || brand.contains("realme") ||
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
                .invoke(null, "ro.build.version.oplusrom")?.toString().orEmpty().isNotBlank()
    }.getOrDefault(false)

    fun wanted(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_WANTED, false)

    private fun setWanted(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_WANTED, value).apply()

    private class Result(val code: Int, val out: String)

    /**
     * 怎么拿到“全局”的 Root shell。KernelSU / Magisk 的 su 默认继承应用自己的挂载命名空间，
     * 而 Android 11 起应用的命名空间里 /data/user_de、/data/data 只露出它自己的目录，看不到 SystemUI 的数据。
     * 依次试：--mount-master（Magisk / KernelSU / APatch 都支持）、nsenter 进 init 的命名空间、普通 su。
     */
    private enum class Mode { MOUNT_MASTER, NSENTER, PLAIN }

    @Volatile private var mode: Mode? = null

    private fun exec(command: List<String>, stdin: String?, timeoutSec: Long): Result? = runCatching {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        // 输出放到后台线程读：直接 readText() 会一直等到进程结束，超时就形同虚设
        val buffer = StringBuilder()
        val reader = Thread { runCatching { process.inputStream.bufferedReader().forEachLine { synchronized(buffer) { buffer.appendLine(it) } } } }
        reader.isDaemon = true
        reader.start()
        if (stdin != null) process.outputStream.use { it.write(stdin.toByteArray()) } else process.outputStream.close()
        if (!process.waitFor(timeoutSec, TimeUnit.SECONDS)) {
            process.destroy()
            return null
        }
        reader.join(1000)
        Result(process.exitValue(), synchronized(buffer) { buffer.toString() })
    }.getOrNull()

    private fun run(mode: Mode, script: String, timeoutSec: Long): Result? = when (mode) {
        Mode.MOUNT_MASTER -> exec(listOf("su", "--mount-master", "-c", script), null, timeoutSec)
        // 脚本走标准输入交给 init 命名空间里的 sh，免去多层引号转义
        Mode.NSENTER -> exec(listOf("su", "-c", "nsenter -t 1 -m -- /system/bin/sh"), script + "\nexit\n", timeoutSec)
        Mode.PLAIN -> exec(listOf("su", "-c", script), null, timeoutSec)
    }

    private const val PROBE = "id; [ -d /data/user_de/0/com.android.systemui ] || [ -d /data/data/com.android.systemui ] && echo OLBYINE_SEES_SYSTEMUI"

    private fun pickMode(timeoutSec: Long): Mode? {
        mode?.let { return it }
        var rooted: Mode? = null
        for (candidate in Mode.entries) {
            val r = run(candidate, PROBE, timeoutSec) ?: continue
            if (!r.out.contains("uid=0")) continue
            if (rooted == null) rooted = candidate
            if (r.out.contains("OLBYINE_SEES_SYSTEMUI")) {
                mode = candidate
                return candidate
            }
        }
        return rooted?.also { mode = it }
    }

    private fun su(script: String, timeoutSec: Long = 20): Result? {
        val chosen = pickMode(timeoutSec) ?: return null
        return run(chosen, script, timeoutSec)
    }

    private const val SP_PATH = "/data/user_de/0/com.android.systemui/shared_prefs/$SP_NAME"
    private val SetBlock = Regex("(<set\\s+name=\"$SET_KEY\"\\s*>)(.*?)(</set>)", RegexOption.DOT_MATCHES_ALL)
    private val StringItem = Regex("<string>([^<]*)</string>")

    /** 名单格式（参考 trim-music-fluid-cloud）：<set name="rus_content_key"><string>[pkg1, pkg2, ...]</string></set>，
     *  SystemUI 去掉 [ ] 和空格后按逗号拆分。单独再加一个 <string> 不会被读到。 */
    private fun packagesIn(xml: String): List<String> {
        val block = SetBlock.find(xml)?.groupValues?.get(2) ?: return emptyList()
        return StringItem.findAll(block).flatMap { m ->
            m.groupValues[1].replace("[", "").replace("]", "").replace(" ", "").split(",").asSequence()
        }.filter { it.isNotBlank() }.toList()
    }

    /** 只看那串主名单里有没有本应用（旧版本误加的单独条目不算）。 */
    private fun listedIn(xml: String, pkg: String): Boolean {
        val block = SetBlock.find(xml)?.groupValues?.get(2) ?: return false
        val main = StringItem.findAll(block).map { it.groupValues[1] }.firstOrNull { it.contains(",") || it.contains("[") } ?: return false
        return main.replace("[", "").replace("]", "").replace(" ", "").split(",").contains(pkg)
    }

    /** 把本应用插进主名单那串里，顺便清掉旧版本误加的单独条目。返回 null 表示格式认不出来。 */
    private fun patch(xml: String, pkg: String): String? {
        val m = SetBlock.find(xml) ?: return null
        var body = m.groupValues[2].replace(Regex("\\s*<string>${Regex.escape(pkg)}</string>"), "")
        val main = StringItem.findAll(body).firstOrNull { it.groupValues[1].contains(",") || it.groupValues[1].contains("[") } ?: return null
        val value = main.groupValues[1]
        val next = if (value.trimEnd().endsWith("]")) {
            val i = value.lastIndexOf(']')
            value.substring(0, i).trimEnd() + ", " + pkg + value.substring(i)
        } else value.trimEnd() + ", " + pkg
        body = body.replaceRange(main.range, "<string>$next</string>")
        return xml.replaceRange(m.range, m.groupValues[1] + body + m.groupValues[3])
    }

    private fun readSp(): String? {
        val r = su("[ -f $SP_PATH ] && cat $SP_PATH || echo OLBYINE_NO_FILE") ?: return null
        return r.out
    }

    suspend fun status(context: Context): Status = withContext(Dispatchers.IO) {
        if (!isColorOs()) return@withContext Status.NotColorOs
        val probe = su("id") ?: return@withContext Status.NoRoot
        if (!probe.out.contains("uid=0")) return@withContext Status.NoRoot
        val xml = readSp() ?: return@withContext Status.Failed("读不到系统界面的配置")
        if (xml.contains("OLBYINE_NO_FILE")) return@withContext Status.NotListed
        if (listedIn(xml, context.packageName)) Status.Listed else Status.NotListed
    }

    private fun write(content: String): Boolean {
        val b64 = Base64.encodeToString(content.toByteArray(), Base64.NO_WRAP)
        val t = "$SP_PATH.olbyine"
        val d = SP_PATH.substringBeforeLast('/')
        val script = "echo '$b64' | base64 -d > $t || exit 5; " +
            "chown \$(stat -c %u:%g $d) $t; chmod 660 $t; " +
            "{ [ -f $SP_PATH ] && chcon --reference=$SP_PATH $t 2>/dev/null; } || restorecon $t 2>/dev/null; " +
            "mv -f $t $SP_PATH || exit 6; echo OLBYINE_WRITTEN"
        return su(script)?.out?.contains("OLBYINE_WRITTEN") == true
    }

    /** SystemUI 把名单缓存在内存里，要结束进程它才会重新读。按进程号结束（pkill -f 会把执行脚本的 shell 自己也杀掉）。 */
    private fun restartSystemUi() {
        su("for p in \$(pidof com.android.systemui); do kill -9 \$p; done; echo OK")
    }

    /** 给设置页用：重启系统界面和媒体控制服务，让 LSPosed 钩子生效。 */
    suspend fun restartSystemUiNow(): Boolean = withContext(Dispatchers.IO) {
        su("am force-stop com.oplus.mediacontroller 2>/dev/null; for p in \$(pidof com.android.systemui); do kill -9 \$p; done; echo OLBYINE_OK")
            ?.out?.contains("OLBYINE_OK") == true
    }

    /** 加入白名单并重启系统界面。 */
    suspend fun add(context: Context, restart: Boolean = true): Status = withContext(Dispatchers.IO) {
        if (!isColorOs()) return@withContext Status.NotColorOs
        val probe = su("id")
        if (probe == null || !probe.out.contains("uid=0")) return@withContext Status.NoRoot
        val pkg = context.packageName
        // SystemUI 启动时如果云端名单版本更高会整份覆盖一次，所以写完重启后再看一遍，被覆盖就再补一次
        repeat(3) { attempt ->
            val xml = readSp() ?: return@withContext Status.Failed("读不到系统界面的配置")
            if (xml.contains("OLBYINE_NO_FILE")) {
                return@withContext Status.Failed("系统还没生成媒体白名单文件。先用 QQ 音乐或网易云放一首歌，重启手机后再点")
            }
            val stale = xml.contains("<string>$pkg</string>")
            if (listedIn(xml, pkg) && !stale) {
                setWanted(context, true)
                return@withContext if (attempt == 0) Status.Listed else Status.Added(packagesIn(xml).size)
            }
            val updated = patch(xml, pkg) ?: return@withContext Status.Failed("名单格式认不出来，没有改动")
            if (!write(updated)) return@withContext Status.Failed("写入系统界面配置失败")
            if (!restart) {
                setWanted(context, true)
                return@withContext Status.Added(packagesIn(updated).size)
            }
            restartSystemUi()
            delay(6000)
        }
        Status.Failed("系统界面每次重启都把名单换回云端版本，暂时加不上；重启手机后再点一次试试")
    }

    private const val MODULE_DIR = "/data/adb/modules/olbyine_fluid_cloud"

    /**
     * 改云控配置：在系统自带（或云端已下发）的名单上加 [pkg] 一条，版本号写得比云端大，再通知系统界面重新读。
     * 不带参数是加上，已经有了就什么都不做；参数 remove 是去掉。不用重启系统界面。
     * 接口和字段参考 fahmid1603/coloros-lyrics-unlock（GPL-3.0），脚本是重新写的。
     */
    private fun lyricsScript(pkg: String): String = """#!/system/bin/sh
# 在 ColorOS 的媒体控制名单里给 $pkg 打开歌词入口（锁屏岛、锁屏歌词页、息屏歌词）
PKG=$pkg
U=content://com.oplus.romupdate.provider.db/update_list
F=app_systemui_oplus_media_controller_config
W=/data/local/tmp/.olbyine_lyrics
clean() { rm -f ${'$'}W.now ${'$'}W.stock ${'$'}W.base ${'$'}W.xml; }
pm path com.oplus.romupdate >/dev/null 2>&1 || { echo OLBYINE_LYRICS_NO_PROVIDER; exit 3; }
content query --uri ${'$'}U --projection xml --where "filterName='${'$'}F'" 2>/dev/null | sed '1s/^Row: 0 xml=//' > ${'$'}W.now
if [ "${'$'}1" != "remove" ] && grep -q "name=\"${'$'}PKG\"[^>]*lyricEntrance=\"52\"" ${'$'}W.now; then clean; echo OLBYINE_LYRICS_OK; exit 0; fi
whole() { grep -q '</whitelist>' "${'$'}1" && grep -q '</policy>' "${'$'}1"; }
ver() { grep -o '<version>[0-9]*</version>' "${'$'}1" | head -1 | grep -o '[0-9]*' | head -1; }
APK=${'$'}(pm path com.android.systemui | head -1 | sed 's/^package://')
unzip -p "${'$'}APK" "assets/${'$'}F.xml" > ${'$'}W.stock 2>/dev/null
# 云端下发的和系统自带的，哪份新用哪份
if whole ${'$'}W.now && { ! whole ${'$'}W.stock || [ "${'$'}(ver ${'$'}W.now)" -ge "${'$'}(ver ${'$'}W.stock)" ]; }; then cp ${'$'}W.now ${'$'}W.base
elif whole ${'$'}W.stock; then cp ${'$'}W.stock ${'$'}W.base
else clean; echo OLBYINE_LYRICS_NO_CONFIG; exit 4; fi
OLD=${'$'}(ver ${'$'}W.base)
V=${'$'}(( 1800000000 + (${'$'}(date -u +%s) - 1767225600) / 60 ))
[ -n "${'$'}OLD" ] && [ "${'$'}OLD" -ge "${'$'}V" ] && V=${'$'}((OLD + 1))
ROW=""; RULE=""
if [ "${'$'}1" != "remove" ]; then
  ROW="<packageName name=\"${'$'}PKG\"/>"
  RULE="<packageName name=\"${'$'}PKG\" actionPriority=\"0\" actionPriorityQs=\"2\" lyricEntrance=\"52\"/>"
fi
# content 命令不接受值里有冒号，写成转义
sed -e "s#<packageName name=\"${'$'}PKG\"[^>]*/>##g" -e "s#</whitelist>#${'$'}ROW</whitelist>#" -e "s#</policy>#${'$'}RULE</policy>#" \
  -e "s#<version>[0-9]*</version>#<version>${'$'}V</version>#" ${'$'}W.base | sed 's/:/\&#58;/g' > ${'$'}W.xml
grep -q '</policy>' ${'$'}W.xml || { clean; echo OLBYINE_LYRICS_BAD; exit 5; }
content delete --uri ${'$'}U --where "filterName='${'$'}F'" >/dev/null 2>&1
content insert --uri ${'$'}U --bind filterName:s:${'$'}F --bind version:s:${'$'}V --bind isOpen:i:1 --bind xml:s:"${'$'}(cat ${'$'}W.xml)"
if content query --uri ${'$'}U --projection version --where "filterName='${'$'}F'" | grep -q "version=${'$'}V"; then
  am broadcast -a oplus.intent.action.ROM_UPDATE_CONFIG_SUCCESS --esal ROM_UPDATE_CONFIG_LIST ${'$'}F >/dev/null 2>&1
  clean; echo OLBYINE_LYRICS_OK; exit 0
fi
clean; echo OLBYINE_LYRICS_REJECTED; exit 6
"""

    /** 打开锁屏岛、锁屏歌词页的歌词入口。说明文字为空表示这个系统没有这项 */
    suspend fun openLyrics(context: Context): LyricEntrance = withContext(Dispatchers.IO) {
        if (!LyricOutputs.lockScreenLyricsSupported()) return@withContext LyricEntrance(false, "")
        val b64 = Base64.encodeToString(lyricsScript(context.packageName).toByteArray(), Base64.NO_WRAP)
        val file = "/data/local/tmp/.olbyine_lyrics.sh"
        val out = su("echo '$b64' | base64 -d > $file; sh $file; rm -f $file", timeoutSec = 40)?.out.orEmpty()
        when {
            out.contains("OLBYINE_LYRICS_OK") -> LyricEntrance(true, "锁屏岛歌词：已打开。切到下一首后锁屏，点媒体卡片上的歌词按钮")
            out.contains("NO_PROVIDER") -> LyricEntrance(false, "锁屏岛歌词：系统里没有云控组件（com.oplus.romupdate），改用下面的 LSPosed 模块")
            out.contains("NO_CONFIG") || out.contains("LYRICS_BAD") -> LyricEntrance(false, "锁屏岛歌词：这个版本的系统界面里没找到歌词名单，改用 LSPosed 模块")
            out.contains("REJECTED") -> LyricEntrance(false, "锁屏岛歌词：系统没接受新的名单，改用 LSPosed 模块")
            else -> LyricEntrance(false, "锁屏岛歌词：没有成功 ${out.trim().take(80)}")
        }
    }

    class LyricEntrance(val opened: Boolean, val note: String)

    private fun moduleFiles(pkg: String): Map<String, String> {
        val patch = """#!/system/bin/sh
# 把 $pkg 加进 ColorOS 媒体流体云白名单（息屏卡片、锁屏媒体卡、状态栏胶囊）
SP=$SP_PATH
PKG=$pkg
[ -f "${'$'}SP" ] || exit 0
grep -q -E "[[ ,]${'$'}PKG[],]" "${'$'}SP" && exit 0
T="${'$'}SP.olbyine"
sed -e "s#<string>${'$'}PKG</string>##" -e "s#\]</string>#, ${'$'}PKG]</string>#" "${'$'}SP" > "${'$'}T" || { rm -f "${'$'}T"; exit 1; }
grep -q -E "[[ ,]${'$'}PKG[],]" "${'$'}T" || { rm -f "${'$'}T"; exit 1; }
chown ${'$'}(stat -c %u:%g "${'$'}SP") "${'$'}T"
chmod 660 "${'$'}T"
chcon --reference="${'$'}SP" "${'$'}T" 2>/dev/null || restorecon "${'$'}T" 2>/dev/null
mv -f "${'$'}T" "${'$'}SP"
# 开机早期 SystemUI 还没起来，不用重启它；之后补回时要重启它才会重新读名单
[ "${'$'}1" = "boot" ] || for p in ${'$'}(pidof com.android.systemui); do kill -9 ${'$'}p; done
exit 0
"""
        val postFs = """#!/system/bin/sh
MODDIR=${'$'}{0%/*}
sh "${'$'}MODDIR/patch.sh" boot
"""
        val service = """#!/system/bin/sh
MODDIR=${'$'}{0%/*}
PIDF=/data/local/tmp/.olbyine_fluid.pid
if [ -f ${'$'}PIDF ] && [ -d /proc/${'$'}(cat ${'$'}PIDF) ]; then exit 0; fi
echo ${'$'}${'$'} > ${'$'}PIDF
N=0
if [ "${'$'}1" != "now" ]; then
  while [ "${'$'}(getprop sys.boot_completed)" != "1" ]; do sleep 2; done
  sleep 8
fi
while true; do
  [ -d /data/user_de/0 ] && [ ! -d /data/user_de/0/$pkg ] && { sh "${'$'}MODDIR/lyrics.sh" remove; rm -f ${'$'}PIDF; touch "${'$'}MODDIR/remove"; exit 0; }
  sh "${'$'}MODDIR/patch.sh"
  # 云控配置很少变，半小时看一次
  [ ${'$'}((N % 180)) = 0 ] && sh "${'$'}MODDIR/lyrics.sh" >/dev/null 2>&1
  N=${'$'}((N + 1))
  sleep 10
done
"""
        val prop = """id=olbyine_fluid_cloud
name=Olbyine 媒体流体云白名单
version=2
versionCode=2
author=Olbyine
description=开机时把 $pkg 加进 ColorOS 媒体白名单，让系统息屏、锁屏媒体卡、状态栏流体云、锁屏岛歌词显示 Olbyine；被云控覆盖会自动补回。卸载 Olbyine 后自动移除。
"""
        val uninstall = """#!/system/bin/sh
PIDF=/data/local/tmp/.olbyine_fluid.pid
[ -f ${'$'}PIDF ] && kill ${'$'}(cat ${'$'}PIDF) 2>/dev/null
rm -f ${'$'}PIDF
# 歌词名单存在系统的数据库里，要等开机完成才能改回去
cp "${'$'}{0%/*}/lyrics.sh" /data/local/tmp/.olbyine_lyrics_remove.sh 2>/dev/null && (
  while [ "${'$'}(getprop sys.boot_completed)" != "1" ]; do sleep 2; done
  sleep 8
  sh /data/local/tmp/.olbyine_lyrics_remove.sh remove
  rm -f /data/local/tmp/.olbyine_lyrics_remove.sh
) &
"""
        return mapOf(
            "module.prop" to prop, "patch.sh" to patch, "lyrics.sh" to lyricsScript(pkg),
            "post-fs-data.sh" to postFs, "service.sh" to service, "uninstall.sh" to uninstall,
        )
    }

    /** 装一个 Root 模块（Magisk / KernelSU / APatch 都认 /data/adb/modules）：开机在 SystemUI 启动前写名单，之后每 10 秒检查一次。现在也立刻拉起守护。 */
    suspend fun installModule(context: Context): String = withContext(Dispatchers.IO) {
        val files = moduleFiles(context.packageName)
        val script = buildString {
            append("[ -d /data/adb/modules ] || exit 7; mkdir -p $MODULE_DIR; ")
            for ((name, content) in files) {
                val b64 = Base64.encodeToString(content.toByteArray(), Base64.NO_WRAP)
                append("echo '$b64' | base64 -d > $MODULE_DIR/$name; ")
            }
            append("chmod 755 $MODULE_DIR/*.sh; chmod 644 $MODULE_DIR/module.prop; rm -f $MODULE_DIR/disable $MODULE_DIR/remove; ")
            append("PIDF=/data/local/tmp/.olbyine_fluid.pid; [ -f \$PIDF ] && kill \$(cat \$PIDF) 2>/dev/null; rm -f \$PIDF; ")
            append("(setsid nohup sh $MODULE_DIR/service.sh now >/dev/null 2>&1 &) ; echo OLBYINE_MODULE_OK")
        }
        val r = su(script, timeoutSec = 20)
        when {
            r == null -> "模块：安装超时"
            r.out.contains("OLBYINE_MODULE_OK") -> "模块：已装好（Root 管理器的模块列表里能看到「Olbyine 媒体流体云白名单」），开机自动生效、被覆盖自动补回"
            r.code == 7 -> "模块：没找到 /data/adb/modules，这个 Root 方案不支持模块"
            else -> "模块：安装失败 ${r.out.trim().take(80)}"
        }
    }

    /** 给用户截图用的诊断信息。 */
    suspend fun diagnose(context: Context): String = withContext(Dispatchers.IO) {
        val pkg = context.packageName
        val script = """
            SP=$SP_PATH
            if [ -f ${'$'}SP ]; then
              echo "文件:有 $(stat -c '%U %a' ${'$'}SP) $(ls -Z ${'$'}SP | cut -d' ' -f1 | cut -d: -f4-)"
              echo "版本:$(grep -o 'rus_location_version_key" value="[0-9]*' ${'$'}SP | grep -o '[0-9]*$')"
              echo "主名单含本应用:$(grep -c -E '[[ ,]$pkg[],]' ${'$'}SP) 单独条目:$(grep -c '<string>$pkg</string>' ${'$'}SP)"
              echo "名单:$(grep -o '\[[^]]*\]' ${'$'}SP | head -1 | cut -c1-260)"
            else echo "文件:没有"; fi
            echo "流体云组件:$(pm path com.oplus.mediacontroller >/dev/null 2>&1 && echo 有 || echo 没有) 息屏:$(pm path com.oplus.aod >/dev/null 2>&1 && echo 有 || echo 没有)"
            echo "系统:$(getprop ro.build.version.oplusrom) Android $(getprop ro.build.version.release)"
            echo "SystemUI 进程:$(pidof com.android.systemui) 模块:$( [ -d $MODULE_DIR ] && echo 已装 || echo 未装) 守护:$( [ -f /data/local/tmp/.olbyine_fluid.pid ] && [ -d /proc/$(cat /data/local/tmp/.olbyine_fluid.pid) ] && echo 运行中 || echo 未运行)"
            echo "媒体会话:$(dumpsys media_session 2>/dev/null | grep -c 'package=$pkg')"
            echo "歌词入口:$(content query --uri content://com.oplus.romupdate.provider.db/update_list --projection xml --where "filterName='app_systemui_oplus_media_controller_config'" 2>/dev/null | grep -c 'name="$pkg"[^>]*lyricEntrance')"
        """.trimIndent()
        su(script, timeoutSec = 15)?.out?.trim()?.ifBlank { null } ?: "诊断：Root 命令没有返回"
    }

    /** 应用启动时：之前加过但被云控覆盖掉了，就补回去（会刷新一次系统界面）。 */
    suspend fun keepAlive(context: Context) {
        if (!wanted(context) || !isColorOs()) return
        if (status(context) == Status.NotListed) add(context, restart = true)
    }
}
