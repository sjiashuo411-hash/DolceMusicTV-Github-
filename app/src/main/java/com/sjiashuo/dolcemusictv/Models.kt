package com.sjiashuo.dolcemusictv

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.util.concurrent.Executors

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val duration: Long,
    val path: String
) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    val folder: String get() = File(path).parentFile?.name ?: "未知文件夹"
}

fun fmtTime(ms: Long): String {
    if (ms <= 0) return "00:00"
    val s = ms / 1000
    return String.format("%02d:%02d", s / 60, s % 60)
}

/** 本地偏好:收藏 / 播放次数 / 最近播放 / 歌单 / 是否已扫描 / 背景 / 歌词字号 */
object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("dolce_tv", Context.MODE_PRIVATE)

    fun scanned(c: Context) = prefs(c).getBoolean("scanned", false)
    fun setScanned(c: Context) = prefs(c).edit().putBoolean("scanned", true).apply()

    fun favourites(c: Context): MutableSet<Long> =
        (prefs(c).getStringSet("fav", emptySet()) ?: emptySet()).mapNotNull { it.toLongOrNull() }.toMutableSet()

    fun toggleFav(c: Context, id: Long): Boolean {
        val set = favourites(c)
        val added = if (set.contains(id)) { set.remove(id); false } else { set.add(id); true }
        prefs(c).edit().putStringSet("fav", set.map { it.toString() }.toSet()).apply()
        return added
    }

    fun playCount(c: Context, id: Long) = prefs(c).getInt("count_$id", 0)
    fun bumpPlay(c: Context, id: Long) {
        val p = prefs(c)
        val recent = recentIds(c).toMutableList()
        recent.remove(id); recent.add(0, id)
        p.edit().putInt("count_$id", playCount(c, id) + 1)
            .putString("recent", recent.take(100).joinToString(",")).apply()
    }

    fun recentIds(c: Context): List<Long> =
        (prefs(c).getString("recent", "") ?: "").split(",").mapNotNull { it.toLongOrNull() }

    // 歌单:name -> ids,每行一条 name\tid,id,id
    fun playlists(c: Context): LinkedHashMap<String, MutableList<Long>> {
        val map = LinkedHashMap<String, MutableList<Long>>()
        val raw = prefs(c).getString("playlists", "") ?: ""
        for (line in raw.split("\n")) {
            if (line.isBlank()) continue
            val parts = line.split("\t")
            val ids = if (parts.size > 1) parts[1].split(",").mapNotNull { it.toLongOrNull() }.toMutableList()
                      else mutableListOf()
            map[parts[0]] = ids
        }
        return map
    }

    fun savePlaylists(c: Context, map: Map<String, List<Long>>) {
        val raw = map.entries.joinToString("\n") { it.key + "\t" + it.value.joinToString(",") }
        prefs(c).edit().putString("playlists", raw).apply()
    }

    fun background(c: Context) = prefs(c).getString("bg", "white") ?: "white"
    fun setBackground(c: Context, v: String) = prefs(c).edit().putString("bg", v).apply()

    fun saveLast(c: Context, songId: Long, pos: Int, queueIds: List<Long>) {
        prefs(c).edit().putLong("last_id", songId).putInt("last_pos", pos)
            .putString("last_queue", queueIds.joinToString(",")).apply()
    }
    fun lastId(c: Context) = prefs(c).getLong("last_id", -1L)
    fun lastPos(c: Context) = prefs(c).getInt("last_pos", 0)
    fun lastQueue(c: Context): List<Long> =
        (prefs(c).getString("last_queue", "") ?: "").split(",").mapNotNull { it.toLongOrNull() }
    fun lastTitle(c: Context) = prefs(c).getString("last_title", null)
    fun saveLastTitle(c: Context, title: String, artist: String) {
        prefs(c).edit().putString("last_title", title).putString("last_artist", artist).apply()
    }
    fun lastArtist(c: Context) = prefs(c).getString("last_artist", null)

    fun lyricSize(c: Context) = prefs(c).getFloat("lyric_size", 21f)
    fun setLyricSize(c: Context, v: Float) = prefs(c).edit().putFloat("lyric_size", v).apply()
}

object Library {
    fun scan(c: Context): List<Song> {
        val out = mutableListOf<Song>()
        val cols = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATA
        )
        c.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols,
            MediaStore.Audio.Media.IS_MUSIC + "!=0", null,
            MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC"
        )?.use { cur ->
            while (cur.moveToNext()) {
                val dur = cur.getLong(4)
                if (dur < 10_000) continue // 过滤太短的音频,同手机版扫描设置
                out.add(
                    Song(
                        cur.getLong(0),
                        cur.getString(1) ?: "未知标题",
                        (cur.getString(2) ?: "未知艺术家").let { if (it == "<unknown>") "未知艺术家" else it },
                        cur.getString(3) ?: "未知专辑",
                        dur,
                        cur.getString(5) ?: ""
                    )
                )
            }
        }
        return out
    }
}

/** 封面只读歌曲内嵌封面,没有就用默认黑胶图(同手机版规则,不读文件夹图片) */
object Covers {
    private val cache = LruCache<Long, Bitmap>(64)
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    fun load(song: Song?, view: ImageView, big: Boolean = false) {
        if (song == null) { view.setImageResource(R.drawable.default_cover); return }
        view.tag = song.id
        cache.get(song.id)?.let { view.setImageBitmap(it); return }
        view.setImageResource(R.drawable.default_cover)
        pool.execute {
            val bmp = embedded(song, if (big) 900 else 240)
            if (bmp != null) cache.put(song.id, bmp)
            main.post {
                if (view.tag == song.id) {
                    if (bmp != null) view.setImageBitmap(bmp)
                    else view.setImageResource(R.drawable.default_cover)
                }
            }
        }
    }

    fun bitmap(song: Song, size: Int, cb: (Bitmap?) -> Unit) {
        cache.get(song.id)?.let { cb(it); return }
        pool.execute {
            val bmp = embedded(song, size)
            if (bmp != null) cache.put(song.id, bmp)
            main.post { cb(bmp) }
        }
    }

    private fun embedded(song: Song, size: Int): Bitmap? {
        return try {
            val r = MediaMetadataRetriever()
            r.setDataSource(song.path)
            val bytes = r.embeddedPicture
            r.release()
            if (bytes == null) null else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                var sample = 1
                while (opts.outWidth / (sample * 2) >= size) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample })
            }
        } catch (e: Exception) { null }
    }

    /** 简单模糊:缩小再放大 */
    fun blurred(src: Bitmap): Bitmap {
        val small = Bitmap.createScaledBitmap(src, 48, 48, true)
        return Bitmap.createScaledBitmap(small, 480, 480, true)
    }
}

data class LyricLine(val timeMs: Long, val text: String)

object Lyrics {
    /** 同名 .lrc 歌词(同手机版) */
    fun load(song: Song): List<LyricLine> {
        val lrc = File(song.path.substringBeforeLast('.') + ".lrc")
        if (!lrc.exists()) return emptyList()
        val out = mutableListOf<LyricLine>()
        val re = Regex("""\[(\d+):(\d+)(?:[.:](\d+))?]""")
        try {
            for (raw in lrc.readLines()) {
                val matches = re.findAll(raw).toList()
                if (matches.isEmpty()) continue
                val text = raw.replace(re, "").trim()
                if (text.isEmpty()) continue
                for (m in matches) {
                    val min = m.groupValues[1].toLong()
                    val sec = m.groupValues[2].toLong()
                    val frac = m.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0
                    out.add(LyricLine(min * 60_000 + sec * 1000 + frac, text))
                }
            }
        } catch (e: Exception) { return emptyList() }
        return out.sortedBy { it.timeMs }
    }
}
