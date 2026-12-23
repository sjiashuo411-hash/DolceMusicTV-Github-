package com.sjiashuo.dolcemusictv

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import kotlin.random.Random

/** 全局播放器:队列 / 随机 / 循环 / 快退快进15秒,界面通过 listener 刷新 */
object Player {
    enum class Repeat { OFF, ALL, ONE }

    var queue: List<Song> = emptyList()
        private set
    var index: Int = -1
        private set
    var shuffle: Boolean = false
    var repeat: Repeat = Repeat.ALL

    val current: Song? get() = queue.getOrNull(index)
    val isPlaying: Boolean get() = mp?.isPlaying == true
    val position: Int get() = try { mp?.currentPosition ?: 0 } catch (e: Exception) { 0 }
    val duration: Int get() = try { mp?.duration ?: 0 } catch (e: Exception) { 0 }

    private var mp: MediaPlayer? = null
    private var appCtx: Context? = null
    private val listeners = mutableSetOf<() -> Unit>()
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            notifyChange()
            handler.postDelayed(this, 500)
        }
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private fun notifyChange() { listeners.toList().forEach { it() } }

    fun playList(c: Context, songs: List<Song>, start: Int, shuffleFirst: Boolean = false) {
        if (songs.isEmpty()) return
        queue = songs
        shuffle = shuffleFirst
        index = if (shuffleFirst) Random.nextInt(songs.size) else start.coerceIn(0, songs.size - 1)
        startCurrent(c)
    }

    private fun startCurrent(c: Context) {
        val song = current ?: return
        appCtx = c.applicationContext
        try {
            mp?.release()
            mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                )
                setDataSource(c, song.uri)
                setOnPreparedListener { it.start(); notifyChange() }
                setOnCompletionListener { onComplete() }
                setOnErrorListener { _, _, _ -> next(auto = true); true }
                prepareAsync()
            }
            Store.bumpPlay(c, song.id)
            Store.saveLast(c, song.id, 0, queue.map { it.id })
            Store.saveLastTitle(c, song.title, song.artist)
        } catch (e: Exception) { /* 文件损坏时跳过由 onError 处理 */ }
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        notifyChange()
    }

    private fun onComplete() {
        when (repeat) {
            Repeat.ONE -> appCtx?.let { startCurrent(it) }
            Repeat.ALL -> next(auto = true)
            Repeat.OFF -> if (index < queue.size - 1 || shuffle) next(auto = true) else notifyChange()
        }
    }

    fun toggle(c: Context) {
        val p = mp
        if (p == null) {
            if (queue.isNotEmpty()) { if (index < 0) index = 0; startCurrent(c) }
            return
        }
        if (p.isPlaying) p.pause() else p.start()
        notifyChange()
    }

    fun next(auto: Boolean = false) {
        if (queue.isEmpty()) return
        index = if (shuffle && queue.size > 1) {
            var n = Random.nextInt(queue.size)
            if (n == index) n = (n + 1) % queue.size
            n
        } else (index + 1) % queue.size
        appCtx?.let { startCurrent(it) }
    }

    fun prev() {
        if (queue.isEmpty()) return
        if (position > 3000) { seekTo(0); return }
        index = (index - 1 + queue.size) % queue.size
        appCtx?.let { startCurrent(it) }
    }

    fun seekBy(deltaMs: Int) = seekTo((position + deltaMs).coerceIn(0, duration.coerceAtLeast(0)))
    fun seekTo(ms: Int) {
        try { mp?.seekTo(ms) } catch (e: Exception) { }
        notifyChange()
    }

    fun cycleRepeat(): Repeat {
        repeat = when (repeat) {
            Repeat.ALL -> Repeat.ONE
            Repeat.ONE -> Repeat.OFF
            Repeat.OFF -> Repeat.ALL
        }
        notifyChange()
        return repeat
    }
}
