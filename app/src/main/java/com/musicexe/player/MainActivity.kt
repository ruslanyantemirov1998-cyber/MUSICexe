package com.musicexe.player

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.Build
import android.graphics.BitmapFactory
import android.util.Base64
import android.widget.SeekBar
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private const val BG = 0xFF171821.toInt()
private const val PANEL = 0xFF292B39.toInt()
private const val PANEL2 = 0xFF353746.toInt()
private const val LIME = 0xFFB8F36B.toInt()
private const val MUTED = 0xFFA8A9BC.toInt()

data class Track(val uri: String, val title: String, val artist: String, val album: String, val duration: Long, val plays: Int = 0, val liked: Boolean = false, val genre: String = "", val skips: Int = 0, val artwork: String = "")

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("music_exe", MODE_PRIVATE) }
    private val tracks = mutableListOf<Track>()
    private val playlists = linkedMapOf<String, MutableList<String>>()
    private var current = -1
    private var page = "Волна"
    private var player: MediaPlayer? = null
    private var equalizerPreset = "Ретро-поп"
    private var receiverRegistered = false
    private val playbackReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == PlaybackService.ACTION_STATE) {
                if (intent.getBooleanExtra("skip", false) && current in tracks.indices) { tracks[current] = tracks[current].copy(skips = tracks[current].skips + 1); saveData() }
                playing = intent.getBooleanExtra("playing", false)
                val idx = intent.getIntExtra("index", current)
                if (idx in tracks.indices && idx != current) {
                    current = idx
                    tracks[idx] = tracks[idx].copy(plays = tracks[idx].plays + 1)
                    saveData()
                }
                updateMini()
            }
        }
    }
    private var playing = false
    private var mini: LinearLayout? = null
    private var body: LinearLayout? = null
    private var root: LinearLayout? = null
    private var vinylAnimator: ObjectAnimator? = null
    private var searchText = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadData()
        equalizerPreset = prefs.getString("eq_preset", "Ретро-поп") ?: "Ретро-поп"
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 71)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(playbackReceiver, IntentFilter(PlaybackService.ACTION_STATE), RECEIVER_NOT_EXPORTED)
        else { registerReceiver(playbackReceiver, IntentFilter(PlaybackService.ACTION_STATE)) }
        receiverRegistered = true
        buildShell()
        render()
    }

    private fun loadData() {
        val arr = JSONArray(prefs.getString("tracks", "[]"))
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            tracks.add(Track(o.getString("uri"), o.optString("title", "Unknown track"), o.optString("artist", "Unknown artist"), o.optString("album", ""), o.optLong("duration"), o.optInt("plays"), o.optBoolean("liked"), o.optString("genre", ""), o.optInt("skips"), o.optString("artwork", "")))
        }
        val p = JSONObject(prefs.getString("playlists", "{}"))
        p.keys().forEach { key ->
            val list = mutableListOf<String>(); val a = p.getJSONArray(key)
            for (i in 0 until a.length()) list.add(a.getString(i))
            playlists[key] = list
        }
        current = prefs.getInt("current", -1).coerceIn(-1, tracks.size - 1)
    }

    private fun saveData() {
        val arr = JSONArray()
        tracks.forEach { t -> arr.put(JSONObject().put("uri", t.uri).put("title", t.title).put("artist", t.artist).put("album", t.album).put("duration", t.duration).put("plays", t.plays).put("liked", t.liked).put("genre", t.genre).put("skips", t.skips).put("artwork", t.artwork)) }
        val p = JSONObject(); playlists.forEach { (k, v) -> p.put(k, JSONArray(v)) }
        prefs.edit().putString("tracks", arr.toString()).putString("playlists", p.toString()).putInt("current", current).apply()
    }

    private fun buildShell() {
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG); setPadding(dp(16), dp(12), dp(16), dp(8)) }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(5), 0, dp(12)) }
        val logo = TextView(this).apply { text = "◉  MUSIC.exe"; textSize = 23f; setTextColor(LIME); typeface = Typeface.create("sans-serif-black", Typeface.BOLD) }
        header.addView(logo, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(label("Y2K PLAYER", 10, MUTED, true))
        root!!.addView(header)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(body)
        root!!.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        mini = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10)); setBackground(round(PANEL2, 15)); visibility = View.GONE; setOnClickListener { showFullPlayer() } }
        root!!.addView(mini)
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(9), 0, dp(2)) }
        listOf("Волна" to "◉", "Моя музыка" to "♫", "Поиск" to "⌕", "Плейлисты" to "▤").forEach { (name, glyph) ->
            val item = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(4), dp(4), dp(4), dp(2)); setOnClickListener { page = name; render() } }
            item.addView(label(glyph, 20, if (page == name) LIME else MUTED, true))
            item.addView(label(name, 10, if (page == name) LIME else MUTED, page == name))
            nav.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root!!.addView(nav)
        setContentView(root)
    }

    private fun render() {
        body?.removeAllViews()
        when (page) {
            "Волна" -> wavePage()
            "Моя музыка" -> libraryPage()
            "Поиск" -> searchPage()
            "Плейлисты" -> playlistsPage()
        }
        updateMini()
    }

    private fun wavePage() {
        heading("Моя волна", "ТВОЯ МУЗЫКАЛЬНАЯ ЧАСТОТА")
        button("♫  Эквалайзер · $equalizerPreset") { showEqualizer() }
        card {
            addView(label("✦  ПЕРСОНАЛЬНАЯ ПОДБОРКА", 11, LIME, true))
            addView(label("Музыка под твой вкус", 23, Color.WHITE, true))
            addView(label(waveDescription(), 13, MUTED, false))
            button("▶  Запустить мою волну") { val rec = recommendations(); if (rec.isNotEmpty()) playTrack(tracks.indexOf(rec.first())) else importMusic() }
        }
        section("РЕКОМЕНДУЕМ ТЕБЕ")
        val rec = recommendations()
        if (rec.isEmpty()) empty("Добавь MP3 и поставь лайки — волна начнёт изучать твои предпочтения.")
        else rec.take(12).forEach { trackRow(it) }
        section("НЕДАВНО ДОБАВЛЕНО")
        tracks.takeLast(4).reversed().forEach { trackRow(it) }
        if (tracks.isEmpty()) button("＋  Добавить MP3") { importMusic() }
    }

    private fun libraryPage() {
        heading("Моя музыка", "ТВОЯ КОЛЛЕКЦИЯ")
        button("＋  Импортировать MP3") { importMusic() }
        button("♫  Эквалайзер · $equalizerPreset") { showEqualizer() }
        section("ИЗБРАННОЕ")
        val fav = tracks.filter { it.liked }
        if (fav.isEmpty()) empty("Здесь появятся треки, которым ты поставишь лайк.") else fav.forEach { trackRow(it) }
        section("ВСЕ ТРЕКИ · ${tracks.size}")
        if (tracks.isEmpty()) empty("Пока пусто. Загрузи музыку с телефона.") else tracks.forEach { trackRow(it) }
    }

    private fun searchPage() {
        heading("Поиск", "НАЙДИ СВОЙ ЗВУК")
        val input = EditText(this).apply { setSingleLine(); hint = "Название, исполнитель..."; setHintTextColor(MUTED); setTextColor(Color.WHITE); textSize = 15f; setPadding(dp(14), dp(10), dp(14), dp(10)); setBackground(round(PANEL2, 12)); setText(searchText); addTextChangedListener(SimpleWatcher { searchText = it; showSearchResults() }) }
        body?.addView(input, LinearLayout.LayoutParams(-1, dp(48)))
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; tag = "searchResults" }
        body?.addView(results)
        fillSearchResults(results)
    }

    private fun showSearchResults() { (body?.findViewWithTag<LinearLayout>("searchResults"))?.let { fillSearchResults(it) } }
    private fun fillSearchResults(container: LinearLayout) {
        container.removeAllViews()
        val q = searchText.trim().lowercase(Locale.getDefault())
        val found = tracks.filter { q.isEmpty() || it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q) }
        if (found.isEmpty()) container.addView(label("Ничего не найдено в локальной медиатеке.", 13, MUTED, false).apply { setPadding(0, dp(18), 0, 0) })
        else found.forEach { trackRow(it, container) }
        button("＋  Импортировать MP3") { importMusic() }.also { container.addView(it) }
    }

    private fun playlistsPage() {
        heading("Плейлисты", "ТВОИ МУЗЫКАЛЬНЫЕ МИКСЫ")
        button("＋  Создать плейлист") { createPlaylist() }
        if (playlists.isEmpty()) empty("Создай первый плейлист и добавляй в него любимые треки.")
        playlists.forEach { (name, uris) ->
            card {
                addView(label("♫  $name", 18, Color.WHITE, true))
                addView(label("${uris.size} трек(ов)", 12, MUTED, false))
                button("Открыть плейлист") { showPlaylist(name) }
            }
        }
    }

    private fun showPlaylist(name: String) {
        val uris = playlists[name] ?: return
        body?.removeAllViews(); heading(name, "ПЛЕЙЛИСТ")
        uris.mapNotNull { uri -> tracks.find { it.uri == uri } }.forEach { trackRow(it) }
        if (uris.isEmpty()) empty("Плейлист пока пуст. Добавь треки через меню трека.")
    }

    private fun createPlaylist() {
        val edit = EditText(this).apply { hint = "Название плейлиста"; setTextColor(Color.WHITE); setHintTextColor(MUTED) }
        AlertDialog.Builder(this).setTitle("Новый плейлист").setView(edit).setNegativeButton("Отмена", null).setPositiveButton("Создать") { _, _ ->
            val name = edit.text.toString().trim(); if (name.isNotEmpty() && !playlists.containsKey(name)) { playlists[name] = mutableListOf(); saveData(); render() }
        }.show()
    }

    private fun addToPlaylist(track: Track) {
        if (playlists.isEmpty()) { createPlaylist(); return }
        val names = playlists.keys.toTypedArray()
        AlertDialog.Builder(this).setTitle("Добавить в плейлист").setItems(names) { _, which -> playlists[names[which]]?.let { if (!it.contains(track.uri)) it.add(track.uri) }; saveData(); toast("Добавлено в ${names[which]}") }.show()
    }

    private fun trackRow(t: Track, parent: LinearLayout? = body) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(10), dp(8), dp(10)); setBackground(round(PANEL, 12)); setOnClickListener { playTrack(tracks.indexOfFirst { it.uri == t.uri }) } }
        val cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            val bytes = t.artwork.takeIf { it.isNotBlank() }?.let { try { Base64.decode(it, Base64.DEFAULT) } catch (_: Exception) { null } }
            if (bytes != null) setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) else { setImageResource(android.R.drawable.ic_media_play); setBackground(round(0xFF414458.toInt(), 9)) }
        }
        row.addView(cover, LinearLayout.LayoutParams(dp(44), dp(44)))
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, dp(4), 0) }
        info.addView(label(t.title, 14, Color.WHITE, true)); info.addView(label(t.artist, 12, MUTED, false))
        row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        val like = TextView(this).apply { text = if (t.liked) "♥" else "♡"; textSize = 22f; setTextColor(LIME); setPadding(dp(7), dp(5), dp(7), dp(5)); setOnClickListener { toggleLike(t); render() } }
        row.addView(like)
        val more = TextView(this).apply { text = "⋮"; textSize = 22f; setTextColor(MUTED); setPadding(dp(8), dp(5), dp(5), dp(5)); setOnClickListener { AlertDialog.Builder(this@MainActivity).setItems(arrayOf("Добавить в плейлист", "Удалить из медиатеки")) { _, which -> if (which == 0) addToPlaylist(t) else { if (current >= 0 && tracks[current].uri == t.uri) stopPlayback(); tracks.removeAll { it.uri == t.uri }; saveData(); render() } }.show() } }
        row.addView(more)
        parent?.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
    }

    private fun toggleLike(t: Track) { val i = tracks.indexOfFirst { it.uri == t.uri }; if (i >= 0) tracks[i] = tracks[i].copy(liked = !tracks[i].liked); saveData() }

    private fun recommendations(): List<Track> {
        if (tracks.isEmpty()) return emptyList()
        val likedArtists = tracks.filter { it.liked }.groupingBy { it.artist }.eachCount()
        val playedArtists = tracks.groupingBy { it.artist }.fold(0) { acc, t -> acc + t.plays }
        val likedGenres = tracks.filter { it.liked && it.genre.isNotBlank() }.groupingBy { it.genre }.eachCount()
        val topGenre = likedGenres.maxByOrNull { it.value }?.key
        return tracks.sortedWith(compareByDescending<Track> {
            (likedArtists[it.artist] ?: 0) * 7 + (playedArtists[it.artist] ?: 0) * 2 +
                (if (topGenre != null && it.genre.equals(topGenre, true)) 5 else 0) +
                (if (it.plays > 0) 2 else 0) - it.skips * 4
        }.thenByDescending { it.liked })
    }

    private fun waveDescription(): String {
        val fav = tracks.filter { it.liked }
        if (fav.isEmpty()) return "Слушай музыку, сохраняй любимое — алгоритм постепенно поймёт твои предпочтения."
        val artist = fav.groupingBy { it.artist }.eachCount().maxByOrNull { it.value }?.key ?: "твоих любимых артистов"
        val genre = fav.filter { it.genre.isNotBlank() }.groupingBy { it.genre }.eachCount().maxByOrNull { it.value }?.key
        return "Больше музыки в духе $artist${genre?.let { " · жанр $it" } ?: ""}. Пропуски снижают рейтинг треков, повторы и лайки повышают его."
    }

    private fun importMusic() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "audio/*"; putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true) }
        startActivityForResult(intent, 41)
    }

    @Deprecated("Deprecated in Android API but works across supported devices")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 41 || resultCode != Activity.RESULT_OK || data == null) return
        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip -> for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri) } ?: data.data?.let { uris.add(it) }
        var added = 0
        uris.forEach { uri ->
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (tracks.none { it.uri == uri.toString() }) {
                    val mmr = MediaMetadataRetriever(); mmr.setDataSource(this, uri)
                    val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Unknown track"
                    val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "Unknown artist"
                    val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: ""
                    val duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    val genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE) ?: ""
                    val artworkBytes = mmr.embeddedPicture?.takeIf { it.size <= 512_000 }
                    val artwork = artworkBytes?.let { Base64.encodeToString(it, Base64.NO_WRAP) } ?: ""
                    mmr.release(); tracks.add(Track(uri.toString(), title, artist, album, duration, genre = genre, artwork = artwork)); added++
                }
            } catch (_: Exception) { }
        }
        saveData(); render(); toast("Добавлено треков: $added")
    }

    private fun playTrack(index: Int) {
        if (index !in tracks.indices) return
        current = index
        val t = tracks[index]
        tracks[index] = t.copy(plays = t.plays + 1)
        saveData()
        val intent = Intent(this, PlaybackService::class.java).apply {
            action = PlaybackService.ACTION_PLAY
            putExtra("uri", t.uri); putExtra("title", t.title); putExtra("artist", t.artist)
            putExtra("album", t.album); putExtra("index", index)
            putStringArrayListExtra("queue", ArrayList(tracks.map { it.uri }))
            putStringArrayListExtra("titles", ArrayList(tracks.map { it.title }))
            putStringArrayListExtra("artists", ArrayList(tracks.map { it.artist }))
            putStringArrayListExtra("albums", ArrayList(tracks.map { it.album }))
            putStringArrayListExtra("artworks", ArrayList(tracks.map { it.artwork }))
            putExtra("artwork", t.artwork)
            putExtra("preset", equalizerPreset)
        }
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        playing = true; updateMini()
    }

    private fun stopPlayback() { startService(Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_STOP)); playing = false }
    private fun nextTrack() {
        if (tracks.isNotEmpty()) startService(Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_NEXT))
    }
    private fun togglePlayback() {
        startService(Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_TOGGLE))
        playing = !playing; updateMini()
    }

    private fun showEqualizer() {
        val presets = arrayOf("Ретро-поп", "Y2K Bass", "Eurodance", "Vocal 2000s", "Rock", "Flat")
        AlertDialog.Builder(this).setTitle("Эквалайзер · 2000s").setSingleChoiceItems(presets, presets.indexOf(equalizerPreset).coerceAtLeast(0)) { d, which ->
            equalizerPreset = presets[which]; prefs.edit().putString("eq_preset", equalizerPreset).apply(); startService(Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_EQ).putExtra("preset", equalizerPreset)); saveData(); d.dismiss(); render()
        }.setNegativeButton("Закрыть", null).show()
    }

    override fun onDestroy() { if (receiverRegistered) unregisterReceiver(playbackReceiver); super.onDestroy() }

    private fun updateMini() {
        val bar = mini ?: return
        bar.removeAllViews()
        if (current !in tracks.indices) { bar.visibility = View.GONE; return }
        bar.visibility = View.VISIBLE
        val t = tracks[current]
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(label(t.title, 13, Color.WHITE, true)); info.addView(label(t.artist, 11, MUTED, false))
        bar.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(actionText(if (playing) "Ⅱ" else "▶") { togglePlayback() })
        bar.addView(actionText("»") { nextTrack() })
    }

    private fun showFullPlayer() {
        if (current !in tracks.indices) return
        val dialog = android.app.Dialog(this); val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(24), dp(25), dp(24), dp(25)); setBackgroundColor(BG) }
        panel.addView(label("MUSIC.exe  /  NOW PLAYING", 11, LIME, true))
        val coverBytes = tracks[current].artwork.takeIf { it.isNotBlank() }?.let { try { Base64.decode(it, Base64.DEFAULT) } catch (_: Exception) { null } }
        val cover = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; if (coverBytes != null) setImageBitmap(BitmapFactory.decodeByteArray(coverBytes, 0, coverBytes.size)) else setImageResource(android.R.drawable.ic_media_play); background = round(PANEL2, 18) }
        panel.addView(cover, LinearLayout.LayoutParams(dp(170), dp(170)).apply { topMargin = dp(18); gravity = Gravity.CENTER })
        val vinyl = TextView(this).apply { text = "◉"; textSize = 210f; gravity = Gravity.CENTER; setTextColor(0xFFBFC1CC.toInt()); setBackground(round(0xFF252633.toInt(), 200)) }
        panel.addView(vinyl, LinearLayout.LayoutParams(dp(280), dp(280)).apply { topMargin = dp(35); bottomMargin = dp(28); gravity = Gravity.CENTER })
        val animator = ObjectAnimator.ofFloat(vinyl, View.ROTATION, 0f, 360f).apply { duration = 5000; repeatCount = ObjectAnimator.INFINITE; interpolator = LinearInterpolator() }
        val coverAnimator = ObjectAnimator.ofPropertyValuesHolder(cover, PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.035f), PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.035f)).apply { duration = 1800; repeatCount = ObjectAnimator.INFINITE; repeatMode = ObjectAnimator.REVERSE }
        if (playing) { animator.start(); coverAnimator.start() }
        panel.addView(label(tracks[current].title, 22, Color.WHITE, true)); panel.addView(label(tracks[current].artist, 14, MUTED, false))
        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(30), 0, dp(15)) }
        controls.addView(actionText("|◀") { if (current > 0) playTrack(current - 1); dialog.dismiss() })
        controls.addView(actionText(if (playing) "Ⅱ" else "▶") { togglePlayback(); if (playing && !animator.isStarted) { animator.start(); coverAnimator.start() }; if (!playing) { animator.pause(); coverAnimator.pause() } })
        controls.addView(actionText("▶| ") { nextTrack(); dialog.dismiss() })
        panel.addView(controls); panel.addView(button("Закрыть") { dialog.dismiss() })
        dialog.setContentView(panel); dialog.window?.setBackgroundDrawableResource(android.R.color.transparent); dialog.window?.setLayout(-1, -1)
        dialog.setOnDismissListener { animator.cancel(); coverAnimator.cancel() }; dialog.show(); dialog.window?.setLayout(-1, -1)
    }

    private fun heading(title: String, subtitle: String) { body?.addView(label(title, 28, Color.WHITE, true)); body?.addView(label(subtitle, 10, LIME, true).apply { setPadding(0, dp(2), 0, dp(15)) }) }
    private fun section(s: String) { body?.addView(label(s, 11, LIME, true).apply { setPadding(0, dp(18), 0, dp(9)) }) }
    private fun empty(s: String) { card { addView(label(s, 13, MUTED, false)) } }
    private fun card(build: LinearLayout.() -> Unit) { val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(15), dp(15), dp(15), dp(15)); setBackground(round(PANEL, 16)); build() }; body?.addView(c, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }) }
    private fun button(text: String, action: () -> Unit): TextView = TextView(this).apply { this.text = text; textSize = 14f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setTextColor(0xFF20251B.toInt()); setPadding(dp(14), dp(13), dp(14), dp(13)); setBackground(round(LIME, 12)); setOnClickListener { action() }; layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) } }
    private fun label(text: String, size: Int, color: Int, bold: Boolean): TextView = TextView(this).apply { this.text = text; textSize = size.toFloat(); setTextColor(color); if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD); setPadding(0, dp(2), 0, dp(2)) }
    private fun actionText(text: String, action: () -> Unit): TextView = TextView(this).apply { this.text = text; textSize = 22f; setTextColor(LIME); gravity = Gravity.CENTER; setPadding(dp(12), dp(4), dp(12), dp(4)); setOnClickListener { action() } }
    private fun round(color: Int, radius: Int) = android.graphics.drawable.GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}

private class SimpleWatcher(val changed: (String) -> Unit) : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { changed(s?.toString() ?: "") }
    override fun afterTextChanged(s: android.text.Editable?) {}
}
