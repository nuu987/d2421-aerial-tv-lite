package app.orchard.tv.lite

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.TimeZone

enum class WallpaperKind { Builtin, Photo }

class Wallpaper(val id: String, val kind: WallpaperKind, val title: String, val caption: String? = null)

/** The full app's screensaver kinds that Lite has (no system screensaver: Lite is no DreamService). */
enum class ScreensaverMode(val key: String) {
    Photos("photos"), Clock("clock"), Videos("videos");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Photos
    }
}

/**
 * What is behind Home, as the full app's wallpaper/Wallpapers.kt with its ids, so the phone page
 * works the same: Bing's photo of the day ("daily:latest" follows the newest; the last eight are
 * kept), Aerial's built-in pictures ("grad:<key>"), the owner's photos from the phone
 * ("photo:<id>"; "photos:rotate" shows a different one each day). Lite has no moving wallpapers.
 *
 * Home's backdrop is baked once per picture at the screen's size, shaded, kept on disk; its frosted
 * copy makes the glass. Main thread for state; [load] and the fetches run on a background thread.
 */
object Wallpapers {
    const val ROTATE_PHOTOS = "photos:rotate"
    const val VIDEOS = "videos:mine"
    private const val FOLLOW = "follow"
    private const val FALLBACK = "hills_dusk"
    const val DEFAULT_ID = "grad:$FALLBACK"

    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var photoDir: File

    var selectedId = DEFAULT_ID; private set
    @Volatile var items: List<Wallpaper> = emptyList(); private set
    /** Null: the screensaver follows the wallpaper. */
    private var chosenScreensaver: ScreensaverMode? = null

    val screensaverFollows: Boolean get() = chosenScreensaver == null

    /** The full app's rule: a picture wallpaper's screensaver is its photos; Lite has no wallpaper film. */
    val screensaver: ScreensaverMode get() = chosenScreensaver ?: ScreensaverMode.Photos

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        prefs = app.getSharedPreferences("wallpaper", Context.MODE_PRIVATE)
        File(app.filesDir, "daily").deleteRecursively()
        photoDir = File(app.filesDir, "photos").apply { mkdirs() }
        val saved = prefs.getString("selected", DEFAULT_ID) ?: DEFAULT_ID
        selectedId = if (saved.startsWith("daily:")) {
            prefs.edit().putString("selected", DEFAULT_ID).apply()
            DEFAULT_ID
        } else {
            saved
        }
        chosenScreensaver = when (val key = prefs.getString("screensaver", null)) {
            null, FOLLOW -> null
            "aerial" -> {
                prefs.edit().remove("screensaver").apply()
                null
            }
            else -> ScreensaverMode.of(key)
        }
        rebuildList()
    }

    fun select(id: String) {
        selectedId = id
        prefs.edit().putString("selected", id).apply()
    }

    fun chooseScreensaver(mode: ScreensaverMode) {
        chosenScreensaver = mode
        prefs.edit().putString("screensaver", mode.key).apply()
    }

    /** The concrete wallpaper the selection points at today. */
    fun resolve(id: String = selectedId): Wallpaper? = when (id) {
        ROTATE_PHOTOS -> items.filter { it.kind == WallpaperKind.Photo }.sortedBy { it.id }.let { photos ->
            if (photos.isEmpty()) resolve(DEFAULT_ID) else {
                val n = photos.size
                val idx = (((photoSlot() % n) + n) % n).toInt()
                photos[idx]
            }
        }
        else -> items.firstOrNull { it.id == id }
    }

    /** Which turn "My Photos, in turn" is on: the local day, or the count of the chosen minutes (#1314). */
    private fun photoSlot(): Long {
        val now = System.currentTimeMillis()
        return (now + TimeZone.getDefault().getOffset(now)) / 60_000L / LiteSettings.photoMinutes.coerceAtLeast(1)
    }

    /** The turn the backdrop was last baked for, as [photoSlot]. */
    private var bakedSlot = Long.MIN_VALUE

    /** Whether "My Photos, in turn" is due for its next photo; notes the turn as baked when so. */
    fun rotationDue(): Boolean {
        if (selectedId != ROTATE_PHOTOS) return false
        val slot = photoSlot()
        if (slot == bakedSlot) return false
        bakedSlot = slot
        return true
    }

    /** The key the baked backdrop is kept under: the picture, and its file's age. */
    private fun bakeKey(): String {
        val wp = resolve() ?: return "grad:$FALLBACK"
        return wp.id + "@" + (fileFor(wp)?.lastModified() ?: 0)
    }

    fun rebuildList() {
        val zh = Locale.getDefault().language == "zh"
        val builtins = Gradients.presets.map { Wallpaper("grad:${it.key}", WallpaperKind.Builtin, if (zh) it.nameZh else it.nameEn) }
        val photos = (photoDir.listFiles { f -> f.name.endsWith(".jpg") } ?: emptyArray())
            .sortedByDescending { it.lastModified() }
            .map { Wallpaper("photo:${it.name.removeSuffix(".jpg")}", WallpaperKind.Photo, if (zh) "我的照片" else "My Photo") }
        items = builtins + photos
    }

    private fun fileFor(w: Wallpaper): File? = when (w.kind) {
        WallpaperKind.Photo -> File(photoDir, w.id.removePrefix("photo:") + ".jpg")
        else -> null
    }

    /** The full picture at [w]×[h], unshaded. Off the main thread. */
    fun picture(wp: Wallpaper, w: Int, h: Int, whole: Boolean = false): Bitmap? = when (wp.kind) {
        WallpaperKind.Builtin -> Gradients.byKey(wp.id.removePrefix("grad:"))?.let { Gradients.render(it, w, h) }
        else -> fileFor(wp)?.takeIf { it.exists() }?.let { Images.decodeCover(it, w, h, whole = whole && wp.kind == WallpaperKind.Photo) }
    }

    private val thumbs = HashMap<String, Bitmap>()

    /** A 384×216 thumbnail, for Personalize and the phone page. Off the main thread. */
    fun thumbnail(id: String): Bitmap? {
        synchronized(thumbs) { thumbs[id] }?.let { return it }
        val wp = resolve(id) ?: return null
        val b = picture(wp, 384, 216) ?: return null
        synchronized(thumbs) { thumbs[id] = b }
        return b
    }

    /** The photo screensaver's pictures: the owner's photos when there are any, else the built-ins (issue #27). */
    fun saverPictures(): List<Wallpaper> {
        val photos = items.filter { it.kind == WallpaperKind.Photo }
        return photos.ifEmpty { items.filter { it.kind == WallpaperKind.Builtin } }.shuffled()
    }

    // ---- the backdrop ----

    /** Home's backdrop, shaded and baked at the screen's size, and the same picture frosted (before the shading) for the glass. */
    class Backdrop(val home: Bitmap, val frost: Bitmap)

    private fun homeFile() = File(app.filesDir, "backdrop.png")
    private fun frostFile() = File(app.filesDir, "frost.png")

    /** The backdrop of the current choice. Off the main thread. */
    fun load(): Backdrop {
        bakedSlot = photoSlot()
        val key = bakeKey() + "@${Ui.screenW}x${Ui.screenH}"
        val f = homeFile()
        val ff = frostFile()
        if (prefs.getString("baked", null) == key && f.exists() && ff.exists()) {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
                @Suppress("DEPRECATION")
                inDither = true
            }
            val home = BitmapFactory.decodeFile(f.path, opts)
            val frost = BitmapFactory.decodeFile(ff.path)
            if (home != null && frost != null) return Backdrop(home, frost)
        }
        val full = resolve()?.let { picture(it, Ui.screenW, Ui.screenH) }
            ?: Gradients.render(Gradients.byKey(FALLBACK)!!, Ui.screenW, Ui.screenH)
        val frost = Images.frost(full)
        Images.shadeForHome(full)
        runCatching {
            val tmp = File(f.path + ".part")
            FileOutputStream(tmp).use { full.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val ftmp = File(ff.path + ".part")
            FileOutputStream(ftmp).use { frost.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (tmp.renameTo(f) && ftmp.renameTo(ff)) prefs.edit().putString("baked", key).apply()
        }
        val small = full.copy(Bitmap.Config.RGB_565, false)
        full.recycle()
        return Backdrop(small, frost)
    }

    // ---- photos from the phone ----

    /** Stores an uploaded picture, halved until its longer side is under 5120 px, and returns its id. Off the main thread. */
    fun addPhoto(input: InputStream): String? {
        if (photoDir.usableSpace < 256L * 1024 * 1024) return null
        val tmp = File.createTempFile("upload", ".bin", app.cacheDir)
        return try {
            FileOutputStream(tmp).use { input.copyTo(it) }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmp.path, bounds)
            if (bounds.outWidth <= 0) return null
            // Stored upright: the JPEG written below keeps no EXIF, so the turn is applied now (#647).
            val orientation = Images.exifOrientation(tmp)
            // By the longer side, turned or not: by the width alone a tall, narrow picture (a long
            // screenshot, a portrait panorama) was decoded whole, tens of MB on a TV with little memory
            // (issue #1651, Null9797's review).
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (longest / (sample * 2) >= 2560) sample *= 2
            val decoded = BitmapFactory.decodeFile(tmp.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val bmp = Images.upright(decoded, orientation)
            val name = System.currentTimeMillis().toString(36)
            FileOutputStream(File(photoDir, "$name.jpg")).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bmp.recycle()
            synchronized(thumbs) { thumbs.remove(ROTATE_PHOTOS) }
            "photo:$name"
        } finally {
            tmp.delete()
        }
    }

    /** Only a listed photo: the id comes from the phone page (the full app's #57). */
    fun deletePhoto(id: String): Boolean {
        val photo = items.firstOrNull { it.id == id && it.kind == WallpaperKind.Photo } ?: return false
        fileFor(photo)?.delete()
        synchronized(thumbs) { thumbs.remove(id); thumbs.remove(ROTATE_PHOTOS) }
        rebuildList()
        if (selectedId == id) select(DEFAULT_ID)
        return true
    }
}
