package com.sjiashuo.dolcemusictv

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** 首页:五张大卡片(继续播放/全部随机/播放列表/艺术家/文件夹)+ 底部播放条,白色背景 */
class HomeActivity : BaseActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val clockTick = object : Runnable {
        override fun run() {
            findViewById<TextView>(R.id.home_clock).text =
                SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            handler.postDelayed(this, 20_000)
        }
    }
    private val playerListener: () -> Unit = { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        roundCorners(findViewById(R.id.home_cover), 8f)
        Player.addListener(playerListener)
        handler.post(clockTick)

        findViewById<LinearLayout>(R.id.card_continue).setOnClickListener { continuePlay() }
        findViewById<LinearLayout>(R.id.card_shuffle).setOnClickListener { shuffleAll() }
        findViewById<LinearLayout>(R.id.card_playlists).setOnClickListener { openLibrary("playlists") }
        findViewById<LinearLayout>(R.id.card_artists).setOnClickListener { openLibrary("artists") }
        findViewById<LinearLayout>(R.id.card_folders).setOnClickListener { openLibrary("folders") }
        findViewById<LinearLayout>(R.id.home_nowbar).setOnClickListener {
            if (Player.current != null)
                startActivity(Intent(this, NowPlayingActivity::class.java))
            else continuePlay()
        }
        findViewById<Button>(R.id.home_settings).setOnClickListener { settingsDialog() }
        findViewById<LinearLayout>(R.id.card_continue).requestFocus()
        refresh()
    }

    override fun onDestroy() {
        Player.removeListener(playerListener)
        handler.removeCallbacks(clockTick)
        super.onDestroy()
    }

    override fun onResume() { super.onResume(); refresh() }

    override fun onPause() {
        super.onPause()
        Player.current?.let {
            Store.saveLast(this, it.id, Player.position, Player.queue.map { s -> s.id })
        }
    }

    private fun refresh() {
        val song = Player.current
        val lastTitle = Store.lastTitle(this)
        val lastArtist = Store.lastArtist(this)
        findViewById<TextView>(R.id.card_continue_sub).text = when {
            song != null -> "${song.title} · ${song.artist}"
            lastTitle != null -> "$lastTitle · ${lastArtist ?: ""}"
            else -> "上次听到的歌曲"
        }
        val pos = if (song != null) Player.position else Store.lastPos(this)
        findViewById<TextView>(R.id.card_continue_pos).text =
            if (pos > 0) "上次听到 ${fmtTime(pos.toLong())}" else ""
        findViewById<TextView>(R.id.home_song).text = when {
            song != null -> "${song.title} - ${song.artist}"
            lastTitle != null -> "$lastTitle - ${lastArtist ?: ""}"
            else -> "未在播放"
        }
        if (song != null) Covers.load(song, findViewById(R.id.home_cover))
    }

    private fun hasPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
                   else Manifest.permission.READ_EXTERNAL_STORAGE
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun withLibrary(block: (List<Song>) -> Unit) {
        if (!Store.scanned(this) || !hasPermission()) {
            Toast.makeText(this, "先扫描音乐才能听歌", Toast.LENGTH_SHORT).show()
            openLibrary("all")
            return
        }
        Executors.newSingleThreadExecutor().execute {
            val songs = Library.scan(this)
            runOnUiThread { block(songs) }
        }
    }

    private fun continuePlay() {
        if (Player.current != null) {
            if (!Player.isPlaying) Player.toggle(this)
            startActivity(Intent(this, NowPlayingActivity::class.java))
            return
        }
        withLibrary { songs ->
            if (songs.isEmpty()) {
                Toast.makeText(this, "没有扫到歌曲", Toast.LENGTH_SHORT).show(); return@withLibrary
            }
            val byId = songs.associateBy { it.id }
            val queue = Store.lastQueue(this).mapNotNull { byId[it] }
                .ifEmpty { songs }
            val idx = queue.indexOfFirst { it.id == Store.lastId(this) }
                .let { if (it >= 0) it else 0 }
            Player.playList(this, queue, idx)
            val pos = Store.lastPos(this)
            if (pos > 0) handler.postDelayed({ Player.seekTo(pos) }, 600)
            startActivity(Intent(this, NowPlayingActivity::class.java))
        }
    }

    private fun shuffleAll() = withLibrary { songs ->
        if (songs.isEmpty()) {
            Toast.makeText(this, "没有扫到歌曲", Toast.LENGTH_SHORT).show(); return@withLibrary
        }
        Player.playList(this, songs, 0, shuffleFirst = true)
        startActivity(Intent(this, NowPlayingActivity::class.java))
    }

    private fun openLibrary(mode: String) {
        startActivity(Intent(this, MainActivity::class.java).putExtra("mode", mode))
    }

    private fun settingsDialog() {
        val items = arrayOf("扫描音乐", "全部歌曲", "我喜欢的", "BUG 反馈（邮件）", "关于 Dolce Music TV")
        AlertDialog.Builder(this).setTitle("设置").setItems(items) { _, i ->
            when (i) {
                0, 1 -> openLibrary("all")
                2 -> openLibrary("fav")
                3 -> {
                    val body = "\n\n---\n设备：${Build.MANUFACTURER} ${Build.MODEL}\n" +
                        "系统：Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
                        "应用：Dolce Music TV 2.0 (4)\n包名：com.sjiashuo.dolcemusictv"
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:sjiashuo411@163.com"))
                        .putExtra(Intent.EXTRA_SUBJECT, "Dolce Music TV 2.0 BUG 反馈")
                        .putExtra(Intent.EXTRA_TEXT, body)
                    try { startActivity(intent) } catch (e: Exception) {
                        Toast.makeText(this, "没找到邮件应用，请发到 sjiashuo411@163.com",
                            Toast.LENGTH_LONG).show()
                    }
                }
                4 -> AlertDialog.Builder(this).setTitle("Dolce Music TV 2.0")
                    .setMessage("本地音乐，不联网，无登录。\nKeep Music Pure.")
                    .setPositiveButton("好", null).show()
            }
        }.show()
    }
}
