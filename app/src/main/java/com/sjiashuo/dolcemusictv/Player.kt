package com.sjiashuo.dolcemusictv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player as ExoPlayerInterface
import androidx.media3.exoplayer.ExoPlayer
import kotlin.random.Random

/**
 * 全局播放器(ExoPlayer 解码,和手机版一致,支持 FLAC 等系统 MediaPlayer 播不了的格式):
 * 队列 / 随机 / 循环 / 快退快进15秒,界面通过 listener 刷新。
 */
object Player {
    enum class Repeat { OFF, ALL, ONE }

    var queue: List<Song> = emptyList()
        private set
    var index: Int = -1
        private set
    var shuffle: Boolean = false
        set(value) {
            field = value
            exo?.shuffleModeEnabled = value
        }
    var repeat: Repeat = Repeat.ALL
        private set

    val current: Song? get() = queue.getOrNull(index)
    val isPlaying: Boolean get() = exo?.isPlaying == true
    val position: Int get() = (exo?.currentPosition ?: 0L).toInt()
    val duration: Int get() = (exo?.duration ?: 0L).let { if (it < 0) 0 else it.toInt() }

    private var exo: ExoPlayer? = null
    private var appCtx: Context? = null
    private var consecutiveErrors = 0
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

    private fun ensurePlayer(c: Context): ExoPlayer {
        appCtx = c.applicationContext
        exo?.let { return it }
        val p = ExoPlayer.Builder(c.applicationContext)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        p.addListener(object : ExoPlayerInterface.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = notifyChange()
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                index = p.currentMediaItemIndex
                current?.let { song ->
                    appCtx?.let { ctx ->
                        Store.bumpPlay(ctx, song.id)
                        Store.saveLast(ctx, song.id, 0, queue.map { it.id })
                        Store.saveLastTitle(ctx, song.title, song.artist)
                    }
                }
                notifyChange()
            }
            override fun onPlayerError(error: PlaybackException) {
                consecutiveErrors++
                val song = current
                appCtx?.let { ctx ->
                    Toast.makeText(
                        ctx,
                        "无法播放${song?.title?.let { "《$it》" } ?: ""}，已跳过",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                // 连续出错就停下,别把整个队列刷一遍
                if (consecutiveErrors >= 3 || queue.size <= 1) {
                    p.pause()
                    notifyChange()
                } else {
                    next(auto = true)
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == ExoPlayerInterface.STATE_READY) consecutiveErrors = 0
                notifyChange()
            }
        })
        exo = p
        return p
    }

    fun playList(c: Context, songs: List<Song>, start: Int, shuffleFirst: Boolean = false) {
        if (songs.isEmpty()) return
        queue = songs
        val p = ensurePlayer(c)
        shuffle = shuffleFirst
        index = if (shuffleFirst) Random.nextInt(songs.size)
                else start.coerceIn(0, songs.size - 1)
        consecutiveErrors = 0
        p.setMediaItems(songs.map { MediaItem.fromUri(it.uri) }, index, 0L)
        p.repeatMode = repeatMode()
        p.prepare()
        p.play()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        notifyChange()
    }

    private fun repeatMode(): Int = when (repeat) {
        Repeat.ALL -> ExoPlayerInterface.REPEAT_MODE_ALL
        Repeat.ONE -> ExoPlayerInterface.REPEAT_MODE_ONE
        Repeat.OFF -> ExoPlayerInterface.REPEAT_MODE_OFF
    }

    fun toggle(c: Context) {
        val p = exo
        if (p == null) {
            if (queue.isNotEmpty()) playList(c, queue, index.coerceAtLeast(0))
            return
        }
        if (p.isPlaying) p.pause() else p.play()
        notifyChange()
    }

    fun next(auto: Boolean = false) {
        val p = exo ?: return
        if (queue.isEmpty()) return
        p.seekToNextMediaItem()
        p.play()
        index = p.currentMediaItemIndex
        notifyChange()
    }

    fun prev() {
        val p = exo ?: return
        if (queue.isEmpty()) return
        p.seekToPreviousMediaItem()
        p.play()
        index = p.currentMediaItemIndex
        notifyChange()
    }

    fun seekBy(deltaMs: Int) = seekTo((position + deltaMs).coerceIn(0, duration.coerceAtLeast(0)))
    fun seekTo(ms: Int) {
        exo?.seekTo(ms.toLong())
        notifyChange()
    }

    fun cycleRepeat(): Repeat {
        repeat = when (repeat) {
            Repeat.ALL -> Repeat.ONE
            Repeat.ONE -> Repeat.OFF
            Repeat.OFF -> Repeat.ALL
        }
        exo?.repeatMode = repeatMode()
        notifyChange()
        return repeat
    }
}
