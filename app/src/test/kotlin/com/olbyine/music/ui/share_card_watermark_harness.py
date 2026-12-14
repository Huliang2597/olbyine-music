import hashlib
import os
from pathlib import Path
import subprocess
import tempfile

repo = Path(__file__).resolve().parents[8]
source = repo / 'app/src/main/kotlin/com/olbyine/music/ui/ShareCard.kt'
sheet = source.with_name('LyricSelectionSheet.kt')
cache = Path.home() / '.gradle/caches/modules-2/files-2.1'
def jar(group, artifact, version):
    return next((cache / group / artifact / version).glob('*/*.jar'))
compiler = jar('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', '2.0.20')
stdlib = jar('org.jetbrains.kotlin', 'kotlin-stdlib', '2.0.20')
classpath = os.pathsep.join(map(str, [compiler, stdlib, jar('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm', '1.9.0'), jar('org.jetbrains.kotlin', 'kotlin-script-runtime', '2.0.20'), jar('org.jetbrains.kotlin', 'kotlin-reflect', '1.6.10'), jar('org.jetbrains.intellij.deps', 'trove4j', '1.0.20200330'), jar('org.jetbrains', 'annotations', '13.0')]))
stubs = {
'Content.kt': '''package android.content
import android.net.Uri
open class Context { val contentResolver = ContentResolver() }
class ContentValues { fun put(k: String, v: String) {} ; fun put(k: String, v: Int) {} }
class ContentResolver {
fun insert(u: Uri, v: ContentValues): Uri? = u
fun openOutputStream(u: Uri): java.io.OutputStream? = java.io.ByteArrayOutputStream()
fun delete(u: Uri, s: String?, a: Array<String>?): Int = 1
fun update(u: Uri, v: ContentValues, s: String?, a: Array<String>?): Int = 1
}
''',
'Uri.kt': 'package android.net\nclass Uri\n',
'Media.kt': '''package android.provider
object MediaStore { object Images { object Media {
const val DISPLAY_NAME="name"; const val MIME_TYPE="mime"; const val RELATIVE_PATH="path"; const val IS_PENDING="pending"
val EXTERNAL_CONTENT_URI=android.net.Uri()
} } }
''',
'Graphics.kt': '''package android.graphics
open class Paint(flags: Int = 0) {
var color=0; var shader: Shader?=null; var maskFilter: BlurMaskFilter?=null; var textSize=0f; var typeface: Typeface?=null
companion object { const val ANTI_ALIAS_FLAG=1; const val FILTER_BITMAP_FLAG=2 }
}
class Typeface { companion object { val SERIF=Typeface(); val DEFAULT=Typeface(); val DEFAULT_BOLD=Typeface(); const val NORMAL=0; fun create(t: Typeface, s: Int)=t } }
open class Shader { enum class TileMode { CLAMP } }
class LinearGradient(a: Float,b: Float,c: Float,d: Float,e: Int,f: Int,g: Shader.TileMode): Shader()
class BlurMaskFilter(r: Float,b: Blur) { enum class Blur { NORMAL } }
class RectF(val left: Float,val top: Float,val right: Float,val bottom: Float)
class Rect(val left: Int,val top: Int,val right: Int,val bottom: Int) { fun width()=right-left; fun height()=bottom-top }
class Path { enum class Direction { CW }; fun addRoundRect(r: RectF,x: Float,y: Float,d: Direction) {} }
object Color { const val WHITE=-1; const val BLACK=-16777216; fun argb(a: Int,r: Int,g: Int,b: Int)=(a shl 24) or (r shl 16) or (g shl 8) or b; fun rgb(r: Int,g: Int,b: Int)=argb(255,r,g,b) }
class Bitmap(val width: Int,val height: Int) {
val calls=mutableListOf<String>()
enum class Config { ARGB_8888 }; enum class CompressFormat { PNG }
fun recycle() {}; fun getPixels(a: IntArray,b: Int,c: Int,d: Int,e: Int,f: Int,g: Int) {}; fun setPixels(a: IntArray,b: Int,c: Int,d: Int,e: Int,f: Int,g: Int) {}
fun compress(f: CompressFormat,q: Int,o: java.io.OutputStream)=true
companion object {
fun createBitmap(w: Int,h: Int,c: Config)=Bitmap(w,h)
fun createBitmap(b: Bitmap,x: Int,y: Int,w: Int,h: Int)=Bitmap(w,h)
fun createBitmap(p: IntArray,w: Int,h: Int,c: Config)=Bitmap(w,h)
fun createScaledBitmap(b: Bitmap,w: Int,h: Int,f: Boolean)=Bitmap(w,h)
} }
object BitmapFactory { class Options { var inJustDecodeBounds=false; var outWidth=1080; var outHeight=1080; var inSampleSize=1 }; fun decodeByteArray(b: ByteArray,o: Int,l: Int,p: Options): Bitmap?=null }
class Canvas(val bitmap: Bitmap) {
fun drawText(t: String,x: Float,y: Float,p: Paint) { bitmap.calls.add("text:$t@$x,$y") }
fun drawBitmap(b: Bitmap,x: Float,y: Float,p: Paint?) { bitmap.calls.add("bitmap@$x,$y") }
fun drawBitmap(b: Bitmap,s: Rect,r: RectF,p: Paint?) { bitmap.calls.add("cover") }
fun drawColor(c: Int) { bitmap.calls.add("color:$c") }
fun drawRect(a: Float,b: Float,c: Float,d: Float,p: Paint) { bitmap.calls.add("rect") }
fun drawRoundRect(r: RectF,x: Float,y: Float,p: Paint) { bitmap.calls.add("round:${r.left},${r.top}") }
fun save()=1; fun clipPath(p: Path) {}; fun restoreToCount(i: Int) {}; fun restore() {}; fun translate(x: Float,y: Float) {}
}
''',
'Text.kt': '''package android.text
class TextPaint(f: Int): android.graphics.Paint(f)
class Layout { enum class Alignment { ALIGN_CENTER } }
object TextUtils { enum class TruncateAt { END } }
class StaticLayout(val text: String,val height: Int) {
fun draw(c: android.graphics.Canvas) { c.bitmap.calls.add("layout:$text") }
class Builder(val text: String,val paint: TextPaint) {
fun setAlignment(a: Layout.Alignment)=this; fun setMaxLines(n: Int)=this; fun setEllipsize(t: TextUtils.TruncateAt)=this
fun build()=StaticLayout(text,(paint.textSize*1.2).toInt())
companion object { fun obtain(t: String,s: Int,e: Int,p: TextPaint,w: Int)=Builder(t.substring(s,e),p) }
} }
''',
'Track.kt': 'package com.olbyine.music.data\ndata class Track(val title: String,val artist: String,val album: String="",val coverPath: String?=null,val artworkUrl: String?=null)\n',
'Zxing.kt': 'package com.google.zxing\nenum class BarcodeFormat { QR_CODE }; enum class EncodeHintType { MARGIN }\n',
'Qr.kt': '''package com.google.zxing.qrcode
class QRCodeWriter { fun encode(s: String,f: com.google.zxing.BarcodeFormat,w: Int,h: Int,m: Map<com.google.zxing.EncodeHintType,Int>)=Matrix() }
class Matrix { operator fun get(x: Int,y: Int)=false }
''',
'Test.kt': '''package com.olbyine.music.ui
fun main() {
val context=android.content.Context()
val track=com.olbyine.music.data.Track("Test Song","Test Artist","Test Album")
var checks=0
for (link in listOf<String?>(null,"https://soundcloud.com/example","https://music.163.com/song?id=1")) {
val default=ShareCard.render(context,track,listOf("First lyric","Translation"),link)
val enabled=ShareCard.render(context,track,listOf("First lyric","Translation"),link,withWatermark=true)
val disabled=ShareCard.render(context,track,listOf("First lyric","Translation"),link,withWatermark=false)
check(default.calls==enabled.calls); checks++
check(enabled.calls.any { it.startsWith("text:Olbyine@") }); checks++
check(disabled.calls.none { it.startsWith("text:Olbyine@") || it.contains("正在用 Olbyine 听") }); checks++
check(disabled.calls.any { it=="layout:Test Song" } && disabled.calls.any { it=="layout:Test Artist · Test Album" }); checks++
check(disabled.calls.containsAll(listOf("layout:First lyric","layout:Translation"))); checks++
check(enabled.width==disabled.width && enabled.height==disabled.height); checks++
check(enabled.calls.filterNot { it.startsWith("text:Olbyine@") || it.contains("正在用 Olbyine 听") }==disabled.calls); checks++
}
val sequence=listOf(true,false,true,false,false,true)
for (watermark in sequence) {
val image=ShareCard.render(context,track,listOf("First lyric"),null,watermark)
check(image.calls.any { it.startsWith("text:Olbyine@") }==watermark); checks++
}
println("PASS $checks actual ShareCard Canvas-call checks")
}
'''
}
text = sheet.read_text(encoding='utf-8')
preview = text.split('    LaunchedEffect(pictureChoice, cardInput) {', 1)[1].split('    fun copy(', 1)[0].rsplit('    }', 1)[0].replace('return@LaunchedEffect', 'return@launch')
export = text.split('    fun exportCard(share: Boolean) {', 1)[1].split('            val uri =', 1)[0]
input_class = text.split('private data class LyricCardInput(', 1)[1].split(chr(10)+'@Composable', 1)[0]
stubs['Race.kt'] = '''package com.olbyine.music.ui
import android.content.Context
import android.graphics.Bitmap
import com.olbyine.music.data.Track
import kotlinx.coroutines.*
private data class LyricCardInput(''' + input_class + '''
private class Harness(val scope: CoroutineScope) {
val context=Context()
val track=Track("Song","Artist")
var withTranslation=true
var withWatermark=true
var pictureChoice=true
val ordered=listOf("Line")
var cardPreview: Pair<LyricCardInput, Bitmap>?=null
val exports=mutableListOf<Bitmap>()
fun composed(line: String)=if(withTranslation) line+" translation" else line
val cardInput get()=LyricCardInput(track,ordered.map { composed(it) },withTranslation,withWatermark)
fun preview()=scope.launch {
PREVIEW
}
fun exportCard(share: Boolean) {
EXPORT
            if(bitmap!=null) exports.add(bitmap)
        }
    }
}
fun raceChecks()=runBlocking {
val h=Harness(this)
val gate=android.graphics.RenderGate
val started=java.util.concurrent.CountDownLatch(1)
val release=java.util.concurrent.CountDownLatch(1)
gate.started=started; gate.release=release
val old=h.preview()
withContext(Dispatchers.IO) { check(started.await(5,java.util.concurrent.TimeUnit.SECONDS)) }
h.withWatermark=false; h.cardPreview=null; old.cancel()
h.preview().join()
check(h.cardPreview!!.first.withWatermark==false)
release.countDown(); old.join()
check(h.cardPreview!!.first.withWatermark==false)
check(h.cardPreview!!.second.calls.none { it.startsWith("text:Olbyine@") })
h.exportCard(false)
coroutineContext.job.children.toList().forEach { it.join() }
check(h.exports.last().calls.none { it.startsWith("text:Olbyine@") })
h.withWatermark=true; h.withTranslation=false
val exportStarted=java.util.concurrent.CountDownLatch(1)
val exportRelease=java.util.concurrent.CountDownLatch(1)
gate.started=exportStarted; gate.release=exportRelease
h.exportCard(true)
yield()
withContext(Dispatchers.IO) { check(exportStarted.await(5,java.util.concurrent.TimeUnit.SECONDS)) }
h.withWatermark=false; h.withTranslation=true
exportRelease.countDown()
coroutineContext.job.children.toList().forEach { it.join() }
check(h.exports.last().calls.any { it.startsWith("text:Olbyine@") })
check(h.exports.last().calls.any { it=="layout:「Line」" })
check(h.exports.last().calls.none { it.contains("translation") })
println("PASS delayed preview cancellation and save/share snapshot races")
}
'''.replace('PREVIEW',preview).replace('EXPORT',export)
stubs['Graphics.kt'] = stubs['Graphics.kt'].replace('class Canvas(val bitmap: Bitmap) {','object RenderGate { @Volatile var started: java.util.concurrent.CountDownLatch?=null; @Volatile var release: java.util.concurrent.CountDownLatch?=null; fun block() { val signal=started ?: return; val latch=release; started=null; signal.countDown(); check(latch!!.await(5,java.util.concurrent.TimeUnit.SECONDS)) } }\nclass Canvas(val bitmap: Bitmap) { init { RenderGate.block() }')
stubs['Test.kt'] = stubs['Test.kt'].replace('fun main() {', 'fun main() { raceChecks()')
coroutines = jar('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm', '1.9.0')
with tempfile.TemporaryDirectory(prefix='watermark-', dir=Path.home() / 'AppData/Local/hermes/cache/scratch') as temp:

    directory=Path(temp)
    for name, text in stubs.items():
        (directory/name).write_text(text,encoding='utf-8')
    output=directory/'test.jar'
    args=['java','-cp',classpath,'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect','-nowarn','-classpath',os.pathsep.join(map(str,[stdlib,coroutines])),'-d',str(output),str(source)]+[str(directory/name) for name in stubs]
    compiled=subprocess.run(args,text=True,capture_output=True)
    if compiled.returncode:
        print(compiled.stdout+compiled.stderr)
        raise SystemExit(compiled.returncode)
    subprocess.run(['java','-cp',os.pathsep.join(map(str,[output,stdlib,coroutines])),'com.olbyine.music.ui.TestKt'],check=True)
text=sheet.read_text(encoding='utf-8')
for expected in ['"with_watermark", true','"添加水印"','LaunchedEffect(pictureChoice, cardInput)','currentCoroutineContext().ensureActive()','val input = LyricCardInput(','val cachedBitmap = cardPreview?.takeIf { it.first == input }?.second','withWatermark = withWatermark']:
    assert expected in text, expected
assert text.count('cardPreview = null') >= 3
assert text.index('val cachedBitmap =') < text.index('scope.launch {',text.index('fun exportCard'))
print('PASS preview invalidation, cancellation, immutable export snapshot source guards')
for path in [source,sheet,Path(__file__)]:
    print(hashlib.sha256(path.read_bytes()).hexdigest(),path)
