package android.net

class Uri private constructor(private val value: java.net.URI) {
    val scheme: String? get() = value.scheme
    val host: String? get() = value.host
    val path: String? get() = value.path
    val fragment: String? get() = value.fragment
    val pathSegments: List<String> get() = value.path.orEmpty().split('/').filter { it.isNotEmpty() }
    fun getQueryParameter(key: String): String? = value.rawQuery.orEmpty().split('&').map { it.split('=', limit = 2) }.firstOrNull { java.net.URLDecoder.decode(it[0], "UTF-8") == key }?.getOrNull(1)?.let { java.net.URLDecoder.decode(it, "UTF-8") }
    companion object { @JvmStatic fun parse(raw: String) = Uri(java.net.URI(raw)) }
}
