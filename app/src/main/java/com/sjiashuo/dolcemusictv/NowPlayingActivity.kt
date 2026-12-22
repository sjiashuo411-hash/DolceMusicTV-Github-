package com.sjiashuo.dolcemusictv

import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.widget.*

class NowPlayingActivity : BaseActivity() {

    private var lyrics: List<LyricLine> = emptyList()
    private var lyricViews: List<TextView> = emptyList()
    private var currentLine = -1
    private var shownSongId = -1L
    private var seeking = false
    private val playerListener: () -> Unit = { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_now_playing)
        roundCorners(findViewById(R.id.np_cover), 20f)
        bindControls()
        Player.addListener(playerListener)
        refresh()
    }

    override fun onDestroy() { Player.removeListener(playerListener); super.onDestroy() }

    private fun bindControls() {
        findViewById<Button>(R.id.np_play).setOnClickListener { Player.toggle(this) }
        findViewById<Button>(R.id.np_prev).setOnClickListener { Player.prev() }
        findViewById<Button>(R.id.np_next).setOnClickListener { Player.next() }
        findViewById<Button>(R.id.np_rew).setOnClickListener { Player.seekBy(-15_000) }
        findViewById<Button>(R.id.np_fwd).setOnClickListener { Player.seekBy(15_000) }
        findViewById<Button>(R.id.np_shuffle).setOnClickListener {
            Player.shuffle = !Player.shuffle
            Toast.makeText(this, if (Player.shuffle) "随机播放开" else "随机播放关",
                Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.np_queue).setOnClickListener {
            if (Player.queue.isEmpty()) return@setOnClickListener
            val names = Player.queue.mapIndexed { i, s ->
                (if (i == Player.index) "▶ " else "") + "${s.title} - ${s.artist}"
            }.toTypedArray()
            AlertDialog.Builder(this).setTitle("播放队列").setItems(names) { _, i ->
                Player.playList(this, Player.queue, i)
            }.show()
        }
        findViewById<Button>(R.id.btn_font_up).setOnClickListener { changeFont(2f) }
        findViewById<Button>(R.id.btn_font_down).setOnClickListener { changeFont(-2f) }
        val seek = findViewById<SeekBar>(R.id.np_seek)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser && Player.duration > 0)
                    findViewById<TextView>(R.id.np_pos).text =
                        fmtTime(Player.duration.toLong() * p / 1000)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { seeking = true }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                seeking = false
                if (Player.duration > 0) Player.seekTo(Player.duration * (sb?.progress ?: 0) / 1000)
            }
        })
    }

    private fun changeFont(delta: Float) {
        val size = (Store.lyricSize(this) + delta).coerceIn(14f, 34f)
        Store.setLyricSize(this, size)
        buildLyrics(keepLine = true)
    }

    private fun refresh() {
        val song = Player.current ?: run { finish(); return }
        findViewById<Button>(R.id.np_play).text = if (Player.isPlaying) "⏸" else "▶"
        findViewById<TextView>(R.id.np_dur).text = fmtTime(Player.duration.toLong())
        if (!seeking) {
            findViewById<TextView>(R.id.np_pos).text = fmtTime(Player.position.toLong())
            val d = Player.duration
            findViewById<SeekBar>(R.id.np_seek).progress =
                if (d > 0) Player.position * 1000 / d else 0
        }
        if (song.id != shownSongId) {
            shownSongId = song.id
            findViewById<TextView>(R.id.np_title).text = song.title
            findViewById<TextView>(R.id.np_artist).text = "${song.artist} - ${song.album}"
            Covers.load(song, findViewById(R.id.np_cover), big = true)
            val bg = findViewById<ImageView>(R.id.np_bg)
            when (Store.background(this)) {
                "blue" -> bg.setImageResource(R.drawable.bg_dolce_blue)
                "girl" -> bg.setImageResource(R.drawable.bg_dolce_girl)
                else -> Covers.bitmap(song, 640) { bmp ->
                    if (shownSongId == song.id) {
                        if (bmp != null) bg.setImageBitmap(Covers.blurred(bmp))
                        else bg.setImageResource(R.drawable.bg_soft)
                    }
                }
            }
            lyrics = Lyrics.load(song)
            currentLine = -1
            buildLyrics(keepLine = false)
        }
        updateLyricHighlight()
    }

    private fun buildLyrics(keepLine: Boolean) {
        val box = findViewById<LinearLayout>(R.id.lyric_box)
        box.removeAllViews()
        val base = Store.lyricSize(this)
        if (lyrics.isEmpty()) {
            val tv = TextView(this).apply {
                text = "暂无歌词\n把同名 .lrc 文件放在歌曲旁边即可显示"
                textSize = base; setTextColor(0xCCFFFFFF.toInt()); gravity = Gravity.CENTER
            }
            box.addView(tv)
            lyricViews = emptyList()
            return
        }
        lyricViews = lyrics.map { line ->
            TextView(this).apply {
                text = line.text
                textSize = base
                setTextColor(0x99FFFFFF.toInt())
                gravity = Gravity.CENTER
                setPadding(24, 10, 24, 10)
            }.also { box.addView(it) }
        }
        if (keepLine) { val keep = currentLine; currentLine = -1; highlight(keep) }
    }

    private fun updateLyricHighlight() {
        if (lyrics.isEmpty()) return
        val pos = Player.position.toLong()
        var idx = -1
        for (i in lyrics.indices) if (lyrics[i].timeMs <= pos) idx = i else break
        if (idx != currentLine) highlight(idx)
    }

    private fun highlight(idx: Int) {
        currentLine = idx
        val base = Store.lyricSize(this)
        lyricViews.forEachIndexed { i, tv ->
            if (i == idx) {
                tv.textSize = base + 5f
                tv.setTextColor(0xFFFFFFFF.toInt())
                tv.typeface = Typeface.DEFAULT_BOLD
            } else {
                tv.textSize = base
                tv.setTextColor(0x99FFFFFF.toInt())
                tv.typeface = Typeface.DEFAULT
            }
        }
        if (idx >= 0) {
            val scroll = findViewById<ScrollView>(R.id.lyric_scroll)
            val target = lyricViews.getOrNull(idx) ?: return
            scroll.post {
                val y = target.top - scroll.height / 2 + target.height / 2
                scroll.smoothScrollTo(0, y.coerceAtLeast(0))
            }
        }
    }

    override fun onKeyDown(code: Int, event: KeyEvent?): Boolean {
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { Player.toggle(this); return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { Player.next(); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { Player.prev(); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { Player.seekBy(-15_000); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { Player.seekBy(15_000); return true }
        }
        return super.onKeyDown(code, event)
    }
}
