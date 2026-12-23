package com.sjiashuo.dolcemusictv

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.util.concurrent.Executors

class MainActivity : BaseActivity() {

    private enum class Mode { ARTISTS, ALBUMS, FOLDERS, ALL, RANK, RECENT, PLAYLISTS, FAV, GROUP }
    private enum class Sort { TITLE, ARTIST, ALBUM, DURATION }

    private var allSongs: List<Song> = emptyList()
    private var mode = Mode.ALL
    private var groupTitle = ""
    private var groupSongs: List<Song> = emptyList()
    private var shown: List<Song> = emptyList()          // 当前列表(歌曲模式)
    private var groups: List<Pair<String, List<Song>>> = emptyList() // 分组模式
    private var sort = Sort.TITLE
    private var batchMode = false
    private val checked = mutableSetOf<Long>()
    private var seeking = false

    private lateinit var list: ListView
    private lateinit var adapter: RowAdapter
    private val playerListener: () -> Unit = { refreshMini() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        list = findViewById(R.id.list)
        roundCorners(findViewById(R.id.header_cover), 14f)
        roundCorners(findViewById(R.id.mini_cover), 8f)
        adapter = RowAdapter()
        list.adapter = adapter
        bindNav(); bindHeader(); bindMini(); bindSearch()
        Player.addListener(playerListener)
        // Dolce 特色:先扫描才有歌曲,没扫过只显示空状态
        if (Store.scanned(this) && hasPermission()) loadLibrary()
        else showEmpty()
        applyBackground(Player.current)
        refreshMini()
        consumeCrashLog()?.let { log ->
            AlertDialog.Builder(this).setTitle("上次闪退日志")
                .setMessage(log.take(1500))
                .setPositiveButton("知道了", null).show()
        }
    }

    override fun onDestroy() { Player.removeListener(playerListener); super.onDestroy() }
    override fun onResume() { super.onResume(); refreshMini(); adapter.notifyDataSetChanged() }

    // ---------- 权限与扫描 ----------
    private fun hasPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
                   else Manifest.permission.READ_EXTERNAL_STORAGE
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun scan() {
        if (!hasPermission()) {
            val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
                       else Manifest.permission.READ_EXTERNAL_STORAGE
            requestPermissions(arrayOf(perm), 1)
            return
        }
        Toast.makeText(this, "正在扫描音乐…", Toast.LENGTH_SHORT).show()
        Executors.newSingleThreadExecutor().execute {
            val songs = Library.scan(this)
            runOnUiThread {
                allSongs = songs
                Store.setScanned(this)
                Toast.makeText(this, "扫描完成：${songs.size} 首", Toast.LENGTH_SHORT).show()
                setMode(Mode.ALL)
            }
        }
    }

    private fun loadLibrary() {
        Executors.newSingleThreadExecutor().execute {
            val songs = Library.scan(this)
            runOnUiThread { allSongs = songs; setMode(intentMode()) }
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code == 1 && res.firstOrNull() == PackageManager.PERMISSION_GRANTED) scan()
        else Toast.makeText(this, "没有音乐权限，扫不到歌曲", Toast.LENGTH_LONG).show()
    }

    // ---------- 导航 ----------
    private fun bindNav() {
        findViewById<Button>(R.id.nav_artist).setOnClickListener { setMode(Mode.ARTISTS) }
        findViewById<Button>(R.id.nav_album).setOnClickListener { setMode(Mode.ALBUMS) }
        findViewById<Button>(R.id.nav_folder).setOnClickListener { setMode(Mode.FOLDERS) }
        findViewById<Button>(R.id.nav_all).setOnClickListener { setMode(Mode.ALL) }
        findViewById<Button>(R.id.nav_rank).setOnClickListener { setMode(Mode.RANK) }
        findViewById<Button>(R.id.nav_recent).setOnClickListener { setMode(Mode.RECENT) }
        findViewById<Button>(R.id.nav_playlists).setOnClickListener { setMode(Mode.PLAYLISTS) }
        findViewById<Button>(R.id.nav_fav).setOnClickListener { setMode(Mode.FAV) }
        findViewById<Button>(R.id.btn_new_playlist).setOnClickListener { createPlaylist() }
        findViewById<Button>(R.id.btn_back).setOnClickListener { goBack() }
        findViewById<Button>(R.id.btn_scan).setOnClickListener { scan() }
        findViewById<Button>(R.id.btn_empty_scan).setOnClickListener { scan() }
        findViewById<Button>(R.id.btn_locate).setOnClickListener { locateCurrent() }
        findViewById<Button>(R.id.btn_settings).setOnClickListener { settingsDialog() }
    }

    private fun intentMode(): Mode = when (intent.getStringExtra("mode")) {
        "playlists" -> Mode.PLAYLISTS
        "artists" -> Mode.ARTISTS
        "folders" -> Mode.FOLDERS
        "fav" -> Mode.FAV
        else -> Mode.ALL
    }

    private fun navButtons(): Map<Mode, Int> = mapOf(
        Mode.ARTISTS to R.id.nav_artist, Mode.ALBUMS to R.id.nav_album,
        Mode.FOLDERS to R.id.nav_folder, Mode.ALL to R.id.nav_all,
        Mode.RANK to R.id.nav_rank, Mode.RECENT to R.id.nav_recent,
        Mode.PLAYLISTS to R.id.nav_playlists, Mode.FAV to R.id.nav_fav
    )

    private fun setMode(m: Mode) {
        mode = m; batchMode = false; checked.clear(); updateBatchBtn()
        navButtons().forEach { (k, id) -> findViewById<Button>(id).isSelected = (k == m) }
        val fav = Store.favourites(this)
        when (m) {
            Mode.ARTISTS -> showGroups("艺术家", allSongs.groupBy { it.artist })
            Mode.ALBUMS -> showGroups("专辑", allSongs.groupBy { it.album })
            Mode.FOLDERS -> showGroups("文件夹", allSongs.groupBy { it.folder })
            Mode.PLAYLISTS -> {
                val map = Store.playlists(this)
                val byId = allSongs.associateBy { it.id }
                showGroups("歌单", map.mapValues { (_, ids) -> ids.mapNotNull { byId[it] } })
            }
            Mode.ALL -> showSongs("所有歌曲", sorted(allSongs))
            Mode.FAV -> showSongs("我喜欢的", sorted(allSongs.filter { fav.contains(it.id) }))
            Mode.RANK -> showSongs("听歌排行",
                allSongs.filter { Store.playCount(this, it.id) > 0 }
                    .sortedByDescending { Store.playCount(this, it.id) })
            Mode.RECENT -> {
                val byId = allSongs.associateBy { it.id }
                showSongs("最近播放", Store.recentIds(this).mapNotNull { byId[it] })
            }
            Mode.GROUP -> showSongs(groupTitle, sorted(groupSongs))
        }
    }

    private fun sorted(songs: List<Song>): List<Song> = when (sort) {
        Sort.TITLE -> songs.sortedBy { it.title.lowercase() }
        Sort.ARTIST -> songs.sortedBy { it.artist.lowercase() }
        Sort.ALBUM -> songs.sortedBy { it.album.lowercase() }
        Sort.DURATION -> songs.sortedBy { it.duration }
    }

    private fun showGroups(title: String, map: Map<String, List<Song>>) {
        groups = map.entries.sortedBy { it.key.lowercase() }.map { it.key to it.value }
        shown = emptyList()
        setHeader(title, "本地：${groups.size} 组 · ${allSongs.size} 首",
            groups.firstOrNull()?.second?.firstOrNull())
        adapter.notifyDataSetChanged()
        updateEmpty()
    }

    private fun showSongs(title: String, songs: List<Song>) {
        shown = applySearch(songs)
        groups = emptyList()
        setHeader(title, "本地：${shown.size} 首", shown.firstOrNull())
        adapter.notifyDataSetChanged()
        updateEmpty()
    }

    private fun setHeader(title: String, sub: String, coverSong: Song?) {
        findViewById<TextView>(R.id.header_title).text = title
        findViewById<TextView>(R.id.header_sub).text = sub
        Covers.load(coverSong, findViewById(R.id.header_cover), big = true)
    }

    private fun updateEmpty() {
        val empty = shown.isEmpty() && groups.isEmpty()
        findViewById<View>(R.id.empty).visibility = if (empty) View.VISIBLE else View.GONE
        list.visibility = if (empty) View.GONE else View.VISIBLE
    }

    private fun showEmpty() {
        shown = emptyList(); groups = emptyList()
        setHeader("所有歌曲", "本地：0 首", null)
        adapter.notifyDataSetChanged(); updateEmpty()
    }

    private fun goBack() {
        if (mode == Mode.GROUP) setMode(Mode.ALL) else if (mode != Mode.ALL) setMode(Mode.ALL)
    }

    // ---------- 顶部按钮 ----------
    private fun bindHeader() {
        findViewById<Button>(R.id.btn_play_all).setOnClickListener {
            if (shown.isNotEmpty()) Player.playList(this, shown, 0)
            else Toast.makeText(this, "这个列表里没有歌曲", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btn_shuffle_all).setOnClickListener {
            if (shown.isNotEmpty()) Player.playList(this, shown, 0, shuffleFirst = true)
            else Toast.makeText(this, "这个列表里没有歌曲", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btn_batch).setOnClickListener {
            if (batchMode && checked.isNotEmpty()) batchFavourite()
            batchMode = !batchMode
            if (!batchMode) checked.clear()
            updateBatchBtn(); adapter.notifyDataSetChanged()
        }
        findViewById<Button>(R.id.btn_sort).setOnClickListener {
            sort = Sort.values()[(sort.ordinal + 1) % Sort.values().size]
            val name = when (sort) {
                Sort.TITLE -> "按标题"; Sort.ARTIST -> "按艺术家"
                Sort.ALBUM -> "按专辑"; Sort.DURATION -> "按时长"
            }
            Toast.makeText(this, "切换排序：$name", Toast.LENGTH_SHORT).show()
            if (groups.isEmpty()) setMode(mode)
        }
        findViewById<Button>(R.id.btn_more).setOnClickListener { moreDialog() }
    }

    private fun updateBatchBtn() {
        findViewById<Button>(R.id.btn_batch).text =
            if (batchMode) "收藏选中(${checked.size})" else "批量选择"
    }

    private fun batchFavourite() {
        val fav = Store.favourites(this)
        checked.forEach { if (!fav.contains(it)) Store.toggleFav(this, it) }
        Toast.makeText(this, "已收藏 ${checked.size} 首", Toast.LENGTH_SHORT).show()
    }

    private fun bindSearch() {
        findViewById<EditText>(R.id.search).addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { if (groups.isEmpty()) setMode(mode) }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
    }

    private fun applySearch(songs: List<Song>): List<Song> {
        val q = findViewById<EditText>(R.id.search).text.toString().trim().lowercase()
        if (q.isEmpty()) return songs
        return songs.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) ||
                it.album.lowercase().contains(q)
        }
    }

    private fun locateCurrent() {
        val cur = Player.current ?: run {
            Toast.makeText(this, "还没有在播放的歌曲", Toast.LENGTH_SHORT).show(); return
        }
        val idx = shown.indexOfFirst { it.id == cur.id }
        if (idx >= 0) { list.setSelection(idx); list.requestFocus() }
        else Toast.makeText(this, "当前歌曲不在这个列表里", Toast.LENGTH_SHORT).show()
    }

    // ---------- 底部播放条 ----------
    private fun bindMini() {
        findViewById<Button>(R.id.mini_play).setOnClickListener {
            if (Player.current == null && shown.isNotEmpty()) Player.playList(this, shown, 0)
            else Player.toggle(this)
        }
        findViewById<Button>(R.id.mini_prev).setOnClickListener { Player.prev() }
        findViewById<Button>(R.id.mini_next).setOnClickListener { Player.next() }
        findViewById<Button>(R.id.mini_rew).setOnClickListener { Player.seekBy(-15_000) }
        findViewById<Button>(R.id.mini_fwd).setOnClickListener { Player.seekBy(15_000) }
        findViewById<Button>(R.id.mini_repeat).setOnClickListener {
            val r = Player.cycleRepeat()
            Toast.makeText(this, when (r) {
                Player.Repeat.ALL -> "列表循环"; Player.Repeat.ONE -> "单曲循环"
                Player.Repeat.OFF -> "顺序播放"
            }, Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.mini_queue).setOnClickListener { queueDialog() }
        findViewById<Button>(R.id.mini_open).setOnClickListener { openNowPlaying() }
        findViewById<ImageView>(R.id.mini_cover).setOnClickListener { openNowPlaying() }
        val seek = findViewById<SeekBar>(R.id.mini_seek)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser && Player.duration > 0)
                    findViewById<TextView>(R.id.mini_pos).text =
                        fmtTime(Player.duration.toLong() * p / 1000)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { seeking = true }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                seeking = false
                if (Player.duration > 0) Player.seekTo(Player.duration * (sb?.progress ?: 0) / 1000)
            }
        })
    }

    private fun openNowPlaying() {
        if (Player.current == null) {
            Toast.makeText(this, "先选一首歌播放", Toast.LENGTH_SHORT).show(); return
        }
        startActivity(Intent(this, NowPlayingActivity::class.java))
    }

    private var lastCoverId = -1L
    private fun refreshMini() {
        val song = Player.current
        findViewById<TextView>(R.id.mini_title).text = song?.title ?: "未在播放"
        findViewById<TextView>(R.id.mini_artist).text = song?.artist ?: "Dolce Music"
        findViewById<Button>(R.id.mini_play).text = if (Player.isPlaying) "⏸" else "▶"
        findViewById<TextView>(R.id.mini_dur).text = fmtTime(Player.duration.toLong())
        if (!seeking) {
            findViewById<TextView>(R.id.mini_pos).text = fmtTime(Player.position.toLong())
            val d = Player.duration
            findViewById<SeekBar>(R.id.mini_seek).progress =
                if (d > 0) Player.position * 1000 / d else 0
        }
        if (song != null && song.id != lastCoverId) {
            lastCoverId = song.id
            Covers.load(song, findViewById(R.id.mini_cover))
            applyBackground(song)
            adapter.notifyDataSetChanged()
        }
    }

    private fun applyBackground(song: Song?) {
        val bg = findViewById<ImageView>(R.id.bg)
        when (Store.background(this)) {
            "blue" -> bg.setImageResource(R.drawable.bg_dolce_blue)
            "girl" -> bg.setImageResource(R.drawable.bg_dolce_girl)
            "cover" -> if (song != null) Covers.bitmap(song, 480) { bmp ->
                if (bmp != null && Player.current?.id == song.id)
                    bg.setImageBitmap(Covers.blurred(bmp))
                else if (bmp == null) bg.setImageResource(R.drawable.bg_soft)
            }
            else -> bg.setImageResource(R.drawable.bg_soft)
        }
    }

    // ---------- 对话框 ----------
    private fun songMenu(song: Song) {
        val fav = Store.favourites(this).contains(song.id)
        val items = arrayOf(
            if (fav) "取消喜欢" else "加入我喜欢的",
            "加入歌单…", "全屏歌词", "歌曲信息"
        )
        AlertDialog.Builder(this).setTitle(song.title).setItems(items) { _, i ->
            when (i) {
                0 -> { Store.toggleFav(this, song.id); adapter.notifyDataSetChanged()
                       if (mode == Mode.FAV) setMode(Mode.FAV) }
                1 -> addToPlaylist(song)
                2 -> {
                    val idx = shown.indexOfFirst { it.id == song.id }
                    if (Player.current?.id != song.id && idx >= 0)
                        Player.playList(this, shown, idx)
                    openNowPlaying()
                }
                3 -> AlertDialog.Builder(this).setTitle(song.title)
                    .setMessage("艺术家：${song.artist}\n专辑：${song.album}\n时长：${fmtTime(song.duration)}\n路径：${song.path}")
                    .setPositiveButton("好", null).show()
            }
        }.show()
    }

    private fun createPlaylist() {
        val input = EditText(this).apply { hint = "歌单名称" }
        AlertDialog.Builder(this).setTitle("新建歌单").setView(input)
            .setPositiveButton("创建") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) return@setPositiveButton
                val map = Store.playlists(this)
                if (!map.containsKey(name)) { map[name] = mutableListOf(); Store.savePlaylists(this, map) }
                Toast.makeText(this, "已创建歌单：$name", Toast.LENGTH_SHORT).show()
                setMode(Mode.PLAYLISTS)
            }.setNegativeButton("取消", null).show()
    }

    private fun addToPlaylist(song: Song) {
        val map = Store.playlists(this)
        if (map.isEmpty()) {
            Toast.makeText(this, "还没有歌单，先点歌单旁边的 ＋ 新建", Toast.LENGTH_LONG).show(); return
        }
        val names = map.keys.toTypedArray()
        AlertDialog.Builder(this).setTitle("加入歌单").setItems(names) { _, i ->
            val ids = map[names[i]]!!
            if (!ids.contains(song.id)) ids.add(song.id)
            Store.savePlaylists(this, map)
            Toast.makeText(this, "已加入「${names[i]}」", Toast.LENGTH_SHORT).show()
        }.show()
    }

    private fun queueDialog() {
        if (Player.queue.isEmpty()) {
            Toast.makeText(this, "播放队列是空的", Toast.LENGTH_SHORT).show(); return
        }
        val names = Player.queue.mapIndexed { i, s ->
            (if (i == Player.index) "▶ " else "") + "${s.title} - ${s.artist}"
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("播放队列").setItems(names) { _, i ->
            Player.playList(this, Player.queue, i)
        }.show()
    }

    private fun moreDialog() {
        val items = arrayOf("扫描音乐", "背景：白色（默认）", "背景：跟随封面模糊", "背景：Dolce 蓝", "背景：Dolce娘",
            "BUG 反馈（邮件）", "关于 Dolce Music TV")
        AlertDialog.Builder(this).setTitle("更多").setItems(items) { _, i ->
            when (i) {
                0 -> scan()
                1 -> { Store.setBackground(this, "white"); applyBackground(Player.current) }
                2 -> { Store.setBackground(this, "cover"); applyBackground(Player.current) }
                3 -> { Store.setBackground(this, "blue"); applyBackground(Player.current) }
                4 -> { Store.setBackground(this, "girl"); applyBackground(Player.current) }
                5 -> bugFeedback()
                6 -> AlertDialog.Builder(this).setTitle("Dolce Music TV 2.0")
                    .setMessage("Dolce Music 电视版\n本地音乐，不联网，无登录。\nKeep Music Pure.")
                    .setPositiveButton("好", null).show()
            }
        }.show()
    }

    private fun settingsDialog() = moreDialog()

    private fun bugFeedback() {
        val body = "\n\n---\n设备：${Build.MANUFACTURER} ${Build.MODEL}\n" +
            "系统：Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
            "应用：Dolce Music TV 2.0 (1)\n包名：com.sjiashuo.dolcemusictv"
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:sjiashuo411@163.com"))
            .putExtra(Intent.EXTRA_SUBJECT, "Dolce Music TV 2.0 BUG 反馈")
            .putExtra(Intent.EXTRA_TEXT, body)
        try { startActivity(intent) }
        catch (e: Exception) {
            Toast.makeText(this, "没找到邮件应用，请发到 sjiashuo411@163.com", Toast.LENGTH_LONG).show()
        }
    }

    override fun onKeyDown(code: Int, event: KeyEvent?): Boolean {
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { Player.toggle(this); return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { Player.next(); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { Player.prev(); return true }
            KeyEvent.KEYCODE_BACK -> if (mode == Mode.GROUP) { goBack(); return true }
        }
        return super.onKeyDown(code, event)
    }

    // ---------- 列表 ----------
    private inner class RowAdapter : BaseAdapter() {
        override fun getCount() = if (groups.isNotEmpty()) groups.size else shown.size
        override fun getItem(p: Int): Any = if (groups.isNotEmpty()) groups[p] else shown[p]
        override fun getItemId(p: Int) = p.toLong()

        override fun getView(pos: Int, convert: View?, parent: ViewGroup?): View {
            val v = convert ?: layoutInflater.inflate(R.layout.item_song, parent, false)
            val index = v.findViewById<TextView>(R.id.row_index)
            val cover = v.findViewById<ImageView>(R.id.row_cover)
            val title = v.findViewById<TextView>(R.id.row_title)
            val artist = v.findViewById<TextView>(R.id.row_artist)
            val album = v.findViewById<TextView>(R.id.row_album)
            val fav = v.findViewById<TextView>(R.id.row_fav)
            val dur = v.findViewById<TextView>(R.id.row_dur)
            val check = v.findViewById<CheckBox>(R.id.row_check)
            index.text = (pos + 1).toString()

            if (groups.isNotEmpty()) {
                val (name, songs) = groups[pos]
                check.visibility = View.GONE
                title.text = name
                artist.text = "${songs.size} 首"
                album.text = ""
                fav.text = ""
                dur.text = fmtTime(songs.sumOf { it.duration })
                Covers.load(songs.firstOrNull(), cover)
                v.setOnClickListener {
                    groupTitle = name; groupSongs = songs; setMode(Mode.GROUP)
                }
                v.setOnLongClickListener {
                    if (mode == Mode.PLAYLISTS) {
                        AlertDialog.Builder(this@MainActivity).setTitle(name)
                            .setMessage("删除这个歌单？")
                            .setPositiveButton("删除") { _, _ ->
                                val map = Store.playlists(this@MainActivity)
                                map.remove(name); Store.savePlaylists(this@MainActivity, map)
                                setMode(Mode.PLAYLISTS)
                            }.setNegativeButton("取消", null).show()
                        true
                    } else false
                }
            } else {
                val song = shown[pos]
                val isFav = Store.favourites(this@MainActivity).contains(song.id)
                val playing = Player.current?.id == song.id
                title.text = (if (playing) "▶ " else "") + song.title
                artist.text = song.artist +
                    if (mode == Mode.RANK) " · 播放 ${Store.playCount(this@MainActivity, song.id)} 次" else ""
                album.text = song.album
                fav.text = if (isFav) "♥" else "♡"
                dur.text = fmtTime(song.duration)
                Covers.load(song, cover)
                check.visibility = if (batchMode) View.VISIBLE else View.GONE
                check.isChecked = checked.contains(song.id)
                v.setOnClickListener {
                    if (batchMode) {
                        if (checked.contains(song.id)) checked.remove(song.id)
                        else checked.add(song.id)
                        updateBatchBtn(); notifyDataSetChanged()
                    } else {
                        Player.playList(this@MainActivity, shown, pos)
                    }
                }
                v.setOnLongClickListener { songMenu(song); true }
            }
            return v
        }
    }
}
