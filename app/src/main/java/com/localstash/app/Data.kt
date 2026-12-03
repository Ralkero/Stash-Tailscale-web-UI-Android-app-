package com.localstash.app

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// ---------------------------------------------------------------------------
// Preferences and encrypted storage
// ---------------------------------------------------------------------------

/** AES-GCM with a key that never leaves the Android Keystore. */
object Crypto {
    private const val ALIAS = "stash_session_key"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String): String? = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(plain.toByteArray())
        Base64.encodeToString(out, Base64.NO_WRAP)
    } catch (e: Exception) {
        null
    }

    fun decrypt(stored: String): String? = try {
        val raw = Base64.decode(stored, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        String(c.doFinal(raw, 12, raw.size - 12))
    } catch (e: Exception) {
        null
    }
}

object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        sp = ctx.applicationContext.getSharedPreferences("stash", Context.MODE_PRIVATE)
    }

    var serverUrl: String
        get() = sp.getString("server", "") ?: ""
        set(v) = sp.edit().putString("server", v).apply()
    var drawerRight: Boolean
        get() = sp.getBoolean("drawerRight", true)
        set(v) = sp.edit().putBoolean("drawerRight", v).apply()
    var preferTranscode: Boolean
        get() = sp.getBoolean("preferTranscode", false)
        set(v) = sp.edit().putBoolean("preferTranscode", v).apply()
    var trackActivity: Boolean
        get() = sp.getBoolean("trackActivity", true)
        set(v) = sp.edit().putBoolean("trackActivity", v).apply()
    /** Scenes grid cell width in dp; 0 means the detail list. */
    var sceneCell: Float
        get() = sp.getFloat("sceneCell", 156f)
        set(v) = sp.edit().putFloat("sceneCell", v).apply()
    var savedFilters: String
        get() = sp.getString("savedFilters", "[]") ?: "[]"
        set(v) = sp.edit().putString("savedFilters", v).apply()

    /** Session cookies, encrypted at rest. */
    var cookies: String
        get() = sp.getString("session", null)?.let { Crypto.decrypt(it) } ?: ""
        set(v) {
            val enc = if (v.isEmpty()) null else Crypto.encrypt(v)
            sp.edit().apply { if (enc == null) remove("session") else putString("session", enc) }.apply()
        }
}

// ---------------------------------------------------------------------------
// Network
// ---------------------------------------------------------------------------

/**
 * Plain HTTP is only allowed to Tailscale addresses: the 100.64.0.0/10 range,
 * Tailscale's IPv6 prefix, and MagicDNS names under ts.net. Anything else must
 * use HTTPS. Test builds also allow the emulator's loopback to the host.
 */
object HostPolicy {
    fun isTailscale(host: String): Boolean {
        val h = host.lowercase().trim('[', ']')
        if (h.endsWith(".ts.net")) return true
        if (h.startsWith("fd7a:115c:a1e0:")) return true
        val p = h.split('.')
        if (p.size == 4 && p.all { it.toIntOrNull() != null }) {
            val a = p[0].toInt()
            val b = p[1].toInt()
            if (a == 100 && b in 64..127) return true
        }
        if (BuildConfig.ALLOW_LOOPBACK && (h == "10.0.2.2" || h == "localhost" || h == "127.0.0.1")) return true
        return false
    }

    fun allows(url: HttpUrl): Boolean = url.isHttps || isTailscale(url.host)

    /** Returns a normalized base URL, or null with a reason. */
    fun parse(input: String): Pair<HttpUrl?, String?> {
        var s = input.trim()
        if (s.isEmpty()) return null to "Enter your Stash address."
        if (!s.contains("://")) s = "http://$s"
        val u = s.toHttpUrlOrNull() ?: return null to "That is not a valid address."
        if (!allows(u)) return null to "Plain http is only allowed for Tailscale addresses (100.x.y.z or *.ts.net). Use https for anything else."
        val base = u.newBuilder().query(null).fragment(null).build()
        return (if (base.encodedPath.endsWith("/")) base else base.newBuilder().addPathSegment("").build()) to null
    }
}

class StashException(message: String, val unauthorized: Boolean = false, val network: Boolean = false) : Exception(message)

object Stash {
    var base: HttpUrl? = null
        private set

    private val jar = object : CookieJar {
        private var store: List<Cookie> = emptyList()

        @Synchronized
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val b = base ?: return
            if (url.host != b.host || cookies.isEmpty()) return
            val names = cookies.map { it.name }.toSet()
            store = store.filter { it.name !in names } + cookies.filter { it.expiresAt > System.currentTimeMillis() }
            persist()
        }

        @Synchronized
        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val b = base ?: return emptyList()
            if (url.host != b.host) return emptyList()
            return store.filter { it.expiresAt > System.currentTimeMillis() }
        }

        @Synchronized
        fun clear() {
            store = emptyList()
            persist()
        }

        @Synchronized
        fun restore(url: HttpUrl) {
            store = Prefs.cookies.split('\n').filter { it.isNotBlank() }.mapNotNull { Cookie.parse(url, it) }
        }

        private fun persist() {
            Prefs.cookies = store.joinToString("\n") { it.toString() }
        }
    }

    private val policy = Interceptor { chain ->
        val url = chain.request().url
        if (!HostPolicy.allows(url)) throw IOException("Blocked plain http to ${url.host}: not a Tailscale address")
        chain.proceed(chain.request())
    }

    val http: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(jar)
        .addInterceptor(policy)
        .addNetworkInterceptor(policy)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .build()

    private val api: OkHttpClient = http.newBuilder().followRedirects(false).build()

    fun configure(url: HttpUrl?) {
        base = url
        if (url != null) jar.restore(url)
    }

    fun logout() = jar.clear()

    /** Stash returns absolute URLs built from the request host; re-anchor them on our base. */
    fun url(s: String?): String? {
        if (s.isNullOrBlank()) return null
        val b = base ?: return null
        val u = s.toHttpUrlOrNull() ?: return b.resolve(s.trimStart('/'))?.toString()
        val path = u.encodedPath.trimStart('/')
        val q = u.encodedQuery
        return b.resolve(if (q == null) path else "$path?$q")?.toString()
    }

    /** Like [url], but drops Stash's generated placeholder artwork so the app can draw its own. */
    fun img(s: String?): String? = if (s != null && s.contains("default=true")) null else url(s)

    fun path(p: String): String = base?.resolve(p.trimStart('/'))?.toString() ?: p

    suspend fun gql(query: String, vars: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val b = base ?: throw StashException("No server configured")
        val body = JSONObject().put("query", query).apply { if (vars != null) put("variables", vars) }
        val req = Request.Builder().url(b.resolve("graphql")!!)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        try {
            api.newCall(req).execute().use { r ->
                if (r.code == 401 || r.code == 403 || r.isRedirect) throw StashException("Login required", unauthorized = true)
                val text = r.body?.string().orEmpty()
                val json = try {
                    JSONObject(text)
                } catch (e: Exception) {
                    throw StashException("The server did not answer like Stash (HTTP ${r.code})")
                }
                val data = json.optJSONObject("data")
                val errors = json.optJSONArray("errors")
                if (errors != null && errors.length() > 0 && (data == null || data.keys().asSequence().all { data.isNull(it) })) {
                    throw StashException(errors.getJSONObject(0).optString("message", "Stash returned an error"))
                }
                data ?: throw StashException("Empty response from Stash (HTTP ${r.code})")
            }
        } catch (e: IOException) {
            throw StashException(e.message ?: "Could not reach Stash", network = true)
        }
    }

    /** Signs in with Stash's normal login form. The password is sent once and never stored. */
    suspend fun login(user: String, pass: String): Boolean = withContext(Dispatchers.IO) {
        val b = base ?: return@withContext false
        val form = FormBody.Builder().add("username", user).add("password", pass).add("returnURL", "/").build()
        try {
            api.newCall(Request.Builder().url(b.resolve("login")!!).post(form).build()).execute().close()
        } catch (e: IOException) {
            throw StashException(e.message ?: "Could not reach Stash", network = true)
        }
        try {
            gql("{version{version}}")
            true
        } catch (e: StashException) {
            if (e.unauthorized) false else throw e
        }
    }
}

// ---------------------------------------------------------------------------
// Models
// ---------------------------------------------------------------------------

/**
 * Library categories, in the same order as the user's Stash menu. Labels follow the
 * "Stash Vocabulary Labels" plugin on that server, which shows Groups as Authors,
 * Studios as Franchises and Tags as Characters. Only the labels differ; the GraphQL
 * names stay Stash's own.
 */
enum class Kind(val label: String, val find: String, val list: String, val filterArg: String, val filterType: String) {
    SCENE("Scenes", "findScenes", "scenes", "scene_filter", "SceneFilterType"),
    AUDIO("Audio", "findAudios", "audios", "audio_filter", "AudioFilterType"),
    IMAGE("Images", "findImages", "images", "image_filter", "ImageFilterType"),
    GROUP("Authors", "findGroups", "groups", "group_filter", "GroupFilterType"),
    MARKER("Markers", "findSceneMarkers", "scene_markers", "scene_marker_filter", "SceneMarkerFilterType"),
    GALLERY("Galleries", "findGalleries", "galleries", "gallery_filter", "GalleryFilterType"),
    PERFORMER("Performers", "findPerformers", "performers", "performer_filter", "PerformerFilterType"),
    STUDIO("Franchises", "findStudios", "studios", "studio_filter", "StudioFilterType"),
    TAG("Characters", "findTags", "tags", "tag_filter", "TagFilterType");

    val singular: String
        get() = when (this) {
            GALLERY -> "gallery"
            AUDIO -> "audio"
            else -> label.dropLast(1).lowercase()
        }
}

data class Ref(val kind: Kind, val id: String, val name: String) {
    fun json(): JSONObject = JSONObject().put("k", kind.name).put("i", id).put("n", name)

    companion object {
        fun of(o: JSONObject) = Ref(Kind.valueOf(o.getString("k")), o.getString("i"), o.getString("n"))
    }
}

data class Item(
    val kind: Kind,
    val id: String,
    val title: String,
    val subtitle: String = "",
    val image: String? = null,
    val badge: String = "",
    val progress: Float = 0f,
    val sceneId: String? = null,
    val seconds: Double = 0.0,
    val full: String? = null,
    val favorite: Boolean = false,
    // Scene detail-list columns.
    val studio: String = "",
    val res: String = "",
    val size: Long = 0,
    val date: String = "",
)

data class Page(val count: Int, val items: List<Item>)

data class FilterState(
    val sort: String = "",
    val desc: Boolean = true,
    val q: String = "",
    val minRes: Int = 0,
    val unwatched: Boolean = false,
    val hasMarkers: Boolean = false,
    val favorites: Boolean = false,
    val inProgress: Boolean = false,
    val minRating: Int = 0,
    val tags: List<Ref> = emptyList(),
    val performers: List<Ref> = emptyList(),
    val studios: List<Ref> = emptyList(),
) {
    /** Number of active filters, not counting sort or the search text. */
    fun activeCount(): Int = listOf(
        minRes > 0, unwatched, hasMarkers, favorites, inProgress, minRating > 0,
        tags.isNotEmpty(), performers.isNotEmpty(), studios.isNotEmpty(),
    ).count { it }

    fun json(): JSONObject = JSONObject()
        .put("sort", sort).put("desc", desc).put("q", q).put("minRes", minRes)
        .put("unwatched", unwatched).put("hasMarkers", hasMarkers).put("favorites", favorites)
        .put("inProgress", inProgress).put("minRating", minRating)
        .put("tags", JSONArray(tags.map { it.json() }))
        .put("performers", JSONArray(performers.map { it.json() }))
        .put("studios", JSONArray(studios.map { it.json() }))

    companion object {
        private fun refs(a: JSONArray?): List<Ref> =
            if (a == null) emptyList() else (0 until a.length()).map { Ref.of(a.getJSONObject(it)) }

        fun of(o: JSONObject) = FilterState(
            o.optString("sort"), o.optBoolean("desc", true), o.optString("q"), o.optInt("minRes"),
            o.optBoolean("unwatched"), o.optBoolean("hasMarkers"), o.optBoolean("favorites"),
            o.optBoolean("inProgress"), o.optInt("minRating"),
            refs(o.optJSONArray("tags")), refs(o.optJSONArray("performers")), refs(o.optJSONArray("studios")),
        )
    }
}

data class SavedFilter(val name: String, val kind: Kind, val state: FilterState)

object SavedFilters {
    fun load(): List<SavedFilter> = try {
        val a = JSONArray(Prefs.savedFilters)
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            SavedFilter(o.getString("name"), Kind.valueOf(o.getString("kind")), FilterState.of(o.getJSONObject("state")))
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun save(list: List<SavedFilter>) {
        Prefs.savedFilters = JSONArray(list.map {
            JSONObject().put("name", it.name).put("kind", it.kind.name).put("state", it.state.json())
        }).toString()
    }
}

data class Marker(val id: String, val title: String, val seconds: Double, val image: String?)

data class SceneDetail(
    val id: String,
    val title: String,
    /** The title as stored in Stash; [title] falls back to the file name when this is blank. */
    val rawTitle: String,
    val details: String,
    val date: String,
    val rating100: Int?,
    val resumeTime: Double,
    val duration: Double,
    val width: Int,
    val height: Int,
    val fileInfo: String,
    val poster: String?,
    val studio: Ref?,
    val performers: List<Item>,
    val tags: List<Ref>,
    val groups: List<Ref>,
    /** Each author's position for this scene, kept when the author list is edited. */
    val groupIndex: Map<String, Int?>,
    val galleries: List<Ref>,
    val markers: List<Marker>,
)

data class EntityDetail(val title: String, val image: String?, val facts: List<String>, val text: String, val favorite: Boolean)

// ---------------------------------------------------------------------------
// Formatting helpers
// ---------------------------------------------------------------------------

fun fmtDuration(sec: Double): String {
    val t = sec.toLong().coerceAtLeast(0)
    val h = t / 3600
    val m = (t % 3600) / 60
    val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun resLabel(w: Int, h: Int): String {
    val r = minOf(w, h)
    return when {
        r <= 0 -> ""
        r >= 2160 -> "4K"
        r >= 1440 -> "1440p"
        r >= 1080 -> "1080p"
        r >= 720 -> "720p"
        r >= 480 -> "480p"
        else -> "${r}p"
    }
}

fun plural(n: Int, word: String): String = "${fmtCount(n)} $word${if (n == 1) "" else "s"}"
fun scenes(n: Int): String = plural(n, "scene")

fun fmtCount(n: Int): String = "%,d".format(n)

fun fmtSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toDouble())
    else -> "$bytes B"
}

private fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k, "")
private fun JSONObject.obj(k: String): JSONObject? = if (isNull(k)) null else optJSONObject(k)
private fun JSONObject.arr(k: String): List<JSONObject> {
    val a = optJSONArray(k) ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
}

private fun stripExt(name: String): String = name.substringBeforeLast('.', name)
private fun joinDots(vararg parts: String): String = parts.filter { it.isNotBlank() }.joinToString(" · ")

// ---------------------------------------------------------------------------
// Queries
// ---------------------------------------------------------------------------

object Repo {
    val sorts: Map<Kind, List<Pair<String, String>>> = mapOf(
        Kind.SCENE to listOf(
            "created_at" to "Added", "date" to "Date", "title" to "Title", "duration" to "Length",
            "rating" to "Rating", "last_played_at" to "Last played", "play_count" to "Plays",
            "resolution" to "Resolution", "filesize" to "Size", "random" to "Random",
        ),
        Kind.PERFORMER to listOf(
            "name" to "Name", "scenes_count" to "Scenes", "created_at" to "Added", "rating" to "Rating", "random" to "Random",
        ),
        Kind.STUDIO to listOf("name" to "Name", "scenes_count" to "Scenes", "created_at" to "Added", "rating" to "Rating"),
        Kind.GROUP to listOf("name" to "Name", "date" to "Date", "created_at" to "Added", "rating" to "Rating", "random" to "Random"),
        Kind.TAG to listOf("name" to "Name", "scenes_count" to "Scenes", "created_at" to "Added"),
        Kind.MARKER to listOf("created_at" to "Added", "title" to "Title", "seconds" to "Time", "random" to "Random"),
        Kind.GALLERY to listOf(
            "created_at" to "Added", "date" to "Date", "title" to "Title", "images_count" to "Images",
            "rating" to "Rating", "random" to "Random",
        ),
        Kind.IMAGE to listOf("created_at" to "Added", "title" to "Title", "rating" to "Rating", "random" to "Random"),
        Kind.AUDIO to listOf("created_at" to "Added", "title" to "Title", "duration" to "Length", "random" to "Random"),
    )

    /** Sorts that read naturally ascending by default. */
    fun defaultDesc(sort: String): Boolean = sort !in setOf("name", "title", "seconds")

    fun defaultState(kind: Kind): FilterState {
        val s = sorts.getValue(kind).first().first
        return FilterState(sort = s, desc = defaultDesc(s))
    }

    private val fields: Map<Kind, String> = mapOf(
        Kind.SCENE to "id title date resume_time play_count files{basename width height duration size} paths{screenshot} studio{name}",
        Kind.PERFORMER to "id name disambiguation favorite image_path scene_count",
        Kind.STUDIO to "id name favorite image_path scene_count",
        Kind.GROUP to "id name date front_image_path scene_count",
        Kind.TAG to "id name favorite image_path scene_count",
        Kind.MARKER to "id title seconds screenshot primary_tag{name} scene{id title files{basename}}",
        Kind.GALLERY to "id title date image_count paths{cover} files{basename} folder{path} studio{name}",
        Kind.IMAGE to "id title paths{thumbnail image} visual_files{... on ImageFile{basename} ... on VideoFile{basename}}",
        Kind.AUDIO to "id title album has_cover files{basename duration} paths{cover stream}",
    )

    private fun multi(ids: List<String>, modifier: String, depth: Boolean = false): JSONObject =
        JSONObject().put("value", JSONArray(ids)).put("modifier", modifier).apply { if (depth) put("depth", 0) }

    private fun parentFilter(target: Kind, parent: Ref, o: JSONObject) {
        val id = listOf(parent.id)
        when (parent.kind) {
            Kind.PERFORMER -> if (target in setOf(Kind.SCENE, Kind.GALLERY, Kind.IMAGE, Kind.MARKER, Kind.GROUP))
                o.put("performers", multi(id, "INCLUDES_ALL"))
            Kind.STUDIO -> if (target in setOf(Kind.SCENE, Kind.GALLERY, Kind.IMAGE, Kind.PERFORMER, Kind.GROUP))
                o.put("studios", multi(id, "INCLUDES", true))
            Kind.TAG -> if (target != Kind.TAG && target != Kind.AUDIO)
                o.put("tags", multi(id, "INCLUDES_ALL", true))
            Kind.GROUP -> if (target == Kind.SCENE) o.put("groups", multi(id, "INCLUDES_ALL", true))
            Kind.GALLERY -> if (target == Kind.IMAGE) o.put("galleries", multi(id, "INCLUDES_ALL"))
            else -> {}
        }
    }

    private fun objectFilter(kind: Kind, st: FilterState, parent: Ref?): JSONObject {
        val o = JSONObject()
        if (parent != null) parentFilter(kind, parent, o)
        val taggable = kind != Kind.TAG && kind != Kind.AUDIO
        if (st.tags.isNotEmpty() && taggable && parent?.kind != Kind.TAG) {
            o.put("tags", multi(st.tags.map { it.id }, "INCLUDES_ALL", true))
        }
        val media = kind == Kind.SCENE || kind == Kind.GALLERY || kind == Kind.IMAGE
        if (st.performers.isNotEmpty() && (media || kind == Kind.MARKER) && parent?.kind != Kind.PERFORMER) {
            o.put("performers", multi(st.performers.map { it.id }, "INCLUDES_ALL"))
        }
        if (st.studios.isNotEmpty() && (media || kind == Kind.GROUP) && parent?.kind != Kind.STUDIO) {
            o.put("studios", multi(st.studios.map { it.id }, "INCLUDES", true))
        }
        if (st.minRating > 0 && (media || kind == Kind.PERFORMER || kind == Kind.STUDIO || kind == Kind.GROUP)) {
            o.put("rating100", JSONObject().put("value", st.minRating * 20 - 1).put("modifier", "GREATER_THAN"))
        }
        if (kind == Kind.SCENE) {
            val below = when (st.minRes) {
                720 -> "WEB_HD"
                1080 -> "STANDARD_HD"
                2160 -> "QUAD_HD"
                else -> null
            }
            if (below != null) o.put("resolution", JSONObject().put("value", below).put("modifier", "GREATER_THAN"))
            if (st.unwatched) o.put("play_count", JSONObject().put("value", 0).put("modifier", "EQUALS"))
            if (st.hasMarkers) o.put("has_markers", "true")
            if (st.inProgress) o.put("resume_time", JSONObject().put("value", 0).put("modifier", "GREATER_THAN"))
        }
        if (st.favorites) {
            when (kind) {
                Kind.PERFORMER -> o.put("filter_favorites", true)
                Kind.STUDIO, Kind.TAG -> o.put("favorite", true)
                Kind.SCENE, Kind.GALLERY, Kind.IMAGE -> o.put("performer_favorite", true)
                else -> {}
            }
        }
        return o
    }

    private fun parse(kind: Kind, o: JSONObject): Item {
        val id = o.str("id")
        return when (kind) {
            Kind.SCENE -> {
                val f = o.arr("files").firstOrNull()
                val dur = f?.optDouble("duration", 0.0) ?: 0.0
                val resume = o.optDouble("resume_time", 0.0).let { if (it.isNaN()) 0.0 else it }
                Item(
                    kind, id,
                    o.str("title").ifBlank { stripExt(f?.str("basename").orEmpty()) }.ifBlank { "Scene $id" },
                    joinDots(o.obj("studio")?.str("name").orEmpty(), resLabel(f?.optInt("width") ?: 0, f?.optInt("height") ?: 0)),
                    Stash.url(o.obj("paths")?.str("screenshot")),
                    badge = if (dur > 0) fmtDuration(dur) else "",
                    progress = if (dur > 0 && resume > 0) (resume / dur).toFloat().coerceIn(0f, 1f) else 0f,
                    seconds = dur,
                    studio = o.obj("studio")?.str("name").orEmpty(),
                    res = resLabel(f?.optInt("width") ?: 0, f?.optInt("height") ?: 0),
                    size = f?.optLong("size") ?: 0,
                    date = o.str("date"),
                )
            }
            Kind.PERFORMER -> Item(
                kind, id, o.str("name"),
                joinDots(o.str("disambiguation"), scenes(o.optInt("scene_count"))),
                Stash.img(o.str("image_path")), favorite = o.optBoolean("favorite"),
            )
            Kind.STUDIO -> Item(
                kind, id, o.str("name"), scenes(o.optInt("scene_count")),
                Stash.img(o.str("image_path")), favorite = o.optBoolean("favorite"),
            )
            Kind.GROUP -> Item(
                kind, id, o.str("name"), joinDots(o.str("date").take(4), scenes(o.optInt("scene_count"))),
                Stash.img(o.str("front_image_path")),
            )
            Kind.TAG -> Item(
                kind, id, o.str("name"), scenes(o.optInt("scene_count")),
                Stash.img(o.str("image_path")), favorite = o.optBoolean("favorite"),
            )
            Kind.MARKER -> {
                val sc = o.obj("scene")
                val sceneTitle = sc?.str("title").orEmpty()
                    .ifBlank { stripExt(sc?.arr("files")?.firstOrNull()?.str("basename").orEmpty()) }
                val secs = o.optDouble("seconds", 0.0)
                Item(
                    kind, id,
                    o.str("title").ifBlank { o.obj("primary_tag")?.str("name").orEmpty() }.ifBlank { "Marker" },
                    sceneTitle, Stash.url(o.str("screenshot")),
                    badge = fmtDuration(secs), sceneId = sc?.str("id"), seconds = secs,
                )
            }
            Kind.GALLERY -> Item(
                kind, id,
                o.str("title")
                    .ifBlank { stripExt(o.arr("files").firstOrNull()?.str("basename").orEmpty()) }
                    .ifBlank { o.obj("folder")?.str("path").orEmpty().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\') }
                    .ifBlank { "Gallery $id" },
                joinDots(o.obj("studio")?.str("name").orEmpty(), plural(o.optInt("image_count"), "image")),
                Stash.url(o.obj("paths")?.str("cover")),
            )
            Kind.IMAGE -> {
                val p = o.obj("paths")
                Item(
                    kind, id,
                    o.str("title").ifBlank { stripExt(o.arr("visual_files").firstOrNull()?.str("basename").orEmpty()) },
                    image = Stash.url(p?.str("thumbnail")), full = Stash.url(p?.str("image")),
                )
            }
            Kind.AUDIO -> {
                val f = o.arr("files").firstOrNull()
                val dur = f?.optDouble("duration", 0.0) ?: 0.0
                val p = o.obj("paths")
                Item(
                    kind, id,
                    o.str("title").ifBlank { stripExt(f?.str("basename").orEmpty()) },
                    o.str("album"),
                    if (o.optBoolean("has_cover")) Stash.url(p?.str("cover")) else null,
                    badge = if (dur > 0) fmtDuration(dur) else "",
                    seconds = dur, full = Stash.url(p?.str("stream")),
                )
            }
        }
    }

    suspend fun list(kind: Kind, st: FilterState, parent: Ref?, page: Int, perPage: Int = 40, seed: Int = 0): Page {
        val sort = st.sort.ifBlank { sorts.getValue(kind).first().first }
        val f = JSONObject()
            .put("page", page).put("per_page", perPage)
            .put("sort", if (sort == "random") "random_$seed" else sort)
            .put("direction", if (st.desc) "DESC" else "ASC")
        if (st.q.isNotBlank()) f.put("q", st.q.trim())
        val q = "query(\$f:FindFilterType,\$o:${kind.filterType}){${kind.find}(filter:\$f,${kind.filterArg}:\$o)" +
            "{count ${kind.list}{${fields.getValue(kind)}}}}"
        val r = Stash.gql(q, JSONObject().put("f", f).put("o", objectFilter(kind, st, parent))).getJSONObject(kind.find)
        return Page(r.optInt("count"), r.arr(kind.list).map { parse(kind, it) })
    }

    /** Item totals for the drawer. Audio is a fork feature, so it is probed separately. */
    suspend fun counts(): Map<Kind, Int> {
        val d = Stash.gql(
            "{stats{scene_count image_count gallery_count performer_count studio_count group_count tag_count}" +
                " findSceneMarkers(filter:{per_page:0}){count}}"
        )
        val s = d.getJSONObject("stats")
        val m = mutableMapOf(
            Kind.SCENE to s.optInt("scene_count"), Kind.IMAGE to s.optInt("image_count"),
            Kind.GALLERY to s.optInt("gallery_count"), Kind.PERFORMER to s.optInt("performer_count"),
            Kind.STUDIO to s.optInt("studio_count"), Kind.GROUP to s.optInt("group_count"),
            Kind.TAG to s.optInt("tag_count"),
            Kind.MARKER to (d.obj("findSceneMarkers")?.optInt("count") ?: 0),
        )
        try {
            m[Kind.AUDIO] = Stash.gql("{findAudios(filter:{per_page:0}){count}}").getJSONObject("findAudios").optInt("count")
        } catch (e: StashException) {
            if (e.unauthorized || e.network) throw e
        }
        return m
    }

    suspend fun version(): String = Stash.gql("{version{version}}").getJSONObject("version").str("version")

    suspend fun scene(id: String): SceneDetail {
        val o = Stash.gql(
            "query(\$id:ID!){findScene(id:\$id){id title details date rating100 resume_time director" +
                " files{basename width height duration video_codec size} paths{screenshot}" +
                " studio{id name} performers{id name image_path} tags{id name}" +
                " groups{group{id name} scene_index} galleries{id title files{basename} folder{path}}" +
                " scene_markers{id title seconds screenshot primary_tag{name}}}}",
            JSONObject().put("id", id),
        ).obj("findScene") ?: throw StashException("This scene no longer exists")
        val f = o.arr("files").firstOrNull()
        val w = f?.optInt("width") ?: 0
        val h = f?.optInt("height") ?: 0
        return SceneDetail(
            id = id,
            title = o.str("title").ifBlank { stripExt(f?.str("basename").orEmpty()) }.ifBlank { "Scene $id" },
            rawTitle = o.str("title"),
            details = o.str("details"),
            date = o.str("date"),
            rating100 = if (o.isNull("rating100")) null else o.optInt("rating100"),
            resumeTime = o.optDouble("resume_time", 0.0).let { if (it.isNaN()) 0.0 else it },
            duration = f?.optDouble("duration", 0.0) ?: 0.0,
            width = w, height = h,
            fileInfo = joinDots(
                resLabel(w, h), f?.str("video_codec").orEmpty().uppercase(),
                f?.optLong("size")?.takeIf { it > 0 }?.let { fmtSize(it) }.orEmpty(),
            ),
            poster = Stash.url(o.obj("paths")?.str("screenshot")),
            studio = o.obj("studio")?.let { Ref(Kind.STUDIO, it.str("id"), it.str("name")) },
            performers = o.arr("performers").map {
                Item(Kind.PERFORMER, it.str("id"), it.str("name"), image = Stash.img(it.str("image_path")))
            },
            tags = o.arr("tags").map { Ref(Kind.TAG, it.str("id"), it.str("name")) },
            groups = o.arr("groups").mapNotNull { it.obj("group") }.map { Ref(Kind.GROUP, it.str("id"), it.str("name")) },
            groupIndex = o.arr("groups").mapNotNull { g ->
                g.obj("group")?.str("id")?.let { it to (if (g.isNull("scene_index")) null else g.optInt("scene_index")) }
            }.toMap(),
            galleries = o.arr("galleries").map {
                Ref(
                    Kind.GALLERY, it.str("id"),
                    it.str("title").ifBlank { stripExt(it.arr("files").firstOrNull()?.str("basename").orEmpty()) }
                        .ifBlank { "Gallery" },
                )
            },
            markers = o.arr("scene_markers").map {
                Marker(
                    it.str("id"),
                    it.str("title").ifBlank { it.obj("primary_tag")?.str("name").orEmpty() },
                    it.optDouble("seconds", 0.0), Stash.url(it.str("screenshot")),
                )
            }.sortedBy { it.seconds },
        )
    }

    suspend fun entity(ref: Ref): EntityDetail {
        val v = JSONObject().put("id", ref.id)
        return when (ref.kind) {
            Kind.PERFORMER -> {
                val o = Stash.gql(
                    "query(\$id:ID!){findPerformer(id:\$id){name disambiguation image_path favorite details country birthdate scene_count gallery_count image_count}}", v
                ).obj("findPerformer") ?: throw StashException("Not found")
                EntityDetail(
                    o.str("name"), Stash.img(o.str("image_path")),
                    listOf(
                        o.str("disambiguation"), o.str("country"),
                        o.str("birthdate").let { if (it.isBlank()) "" else "Born $it" },
                        scenes(o.optInt("scene_count")),
                    ).filter { it.isNotBlank() },
                    o.str("details"), o.optBoolean("favorite"),
                )
            }
            Kind.STUDIO -> {
                val o = Stash.gql(
                    "query(\$id:ID!){findStudio(id:\$id){name image_path favorite details scene_count parent_studio{name}}}", v
                ).obj("findStudio") ?: throw StashException("Not found")
                EntityDetail(
                    o.str("name"), Stash.img(o.str("image_path")),
                    listOf(
                        o.obj("parent_studio")?.str("name")?.let { "Part of $it" }.orEmpty(),
                        scenes(o.optInt("scene_count")),
                    ).filter { it.isNotBlank() },
                    o.str("details"), o.optBoolean("favorite"),
                )
            }
            Kind.TAG -> {
                val o = Stash.gql(
                    "query(\$id:ID!){findTag(id:\$id){name image_path favorite description scene_count}}", v
                ).obj("findTag") ?: throw StashException("Not found")
                EntityDetail(
                    o.str("name"), Stash.img(o.str("image_path")), listOf(scenes(o.optInt("scene_count"))),
                    o.str("description"), o.optBoolean("favorite"),
                )
            }
            Kind.GROUP -> {
                val o = Stash.gql(
                    "query(\$id:ID!){findGroup(id:\$id){name front_image_path synopsis date duration director scene_count studio{name}}}", v
                ).obj("findGroup") ?: throw StashException("Not found")
                EntityDetail(
                    o.str("name"), Stash.img(o.str("front_image_path")),
                    listOf(
                        o.obj("studio")?.str("name").orEmpty(), o.str("date"),
                        o.optInt("duration").let { if (it > 0) fmtDuration(it.toDouble()) else "" },
                        o.str("director").let { if (it.isBlank()) "" else "Directed by $it" },
                        scenes(o.optInt("scene_count")),
                    ).filter { it.isNotBlank() },
                    o.str("synopsis"), false,
                )
            }
            else -> EntityDetail(ref.name, null, emptyList(), "", false)
        }
    }

    suspend fun saveActivity(sceneId: String, resume: Double, played: Double) {
        Stash.gql(
            "mutation(\$id:ID!,\$r:Float,\$p:Float){sceneSaveActivity(id:\$id,resume_time:\$r,playDuration:\$p)}",
            JSONObject().put("id", sceneId).put("r", resume).put("p", played),
        )
    }

    suspend fun addPlay(sceneId: String) {
        Stash.gql("mutation(\$id:ID!){sceneAddPlay(id:\$id){count}}", JSONObject().put("id", sceneId))
    }

    /**
     * Changes scene metadata. [fields] holds only the SceneUpdateInput fields being changed,
     * so everything else on the scene is left as it is.
     */
    suspend fun updateScene(sceneId: String, fields: JSONObject) {
        fields.put("id", sceneId)
        Stash.gql("mutation(\$i:SceneUpdateInput!){sceneUpdate(input:\$i){id}}", JSONObject().put("i", fields))
    }

    suspend fun rate(sceneId: String, rating100: Int?) {
        Stash.gql(
            "mutation(\$i:SceneUpdateInput!){sceneUpdate(input:\$i){id}}",
            JSONObject().put("i", JSONObject().put("id", sceneId).put("rating100", rating100 ?: JSONObject.NULL)),
        )
    }
}
