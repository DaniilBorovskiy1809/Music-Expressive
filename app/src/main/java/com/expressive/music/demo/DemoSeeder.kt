package com.expressive.music.demo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.edit
import androidx.room.withTransaction
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.db.FavoriteEntity
import com.expressive.music.data.db.LyricsEntity
import com.expressive.music.data.db.PlaylistEntity
import com.expressive.music.data.db.PlaylistTrackCrossRef
import com.expressive.music.data.db.SearchHistoryEntity
import com.expressive.music.data.model.Track
import com.expressive.music.data.model.TrackKeys
import com.expressive.music.data.repo.Mappers.toEntity
import com.expressive.music.data.source.LocalSource
import com.expressive.music.di.AppContainer
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Наполняет только демо-сборку (applicationId `com.expressive.music.demo`)
 * синтетической, но правдоподобной медиатекой. Основное приложение этот
 * объект никогда не запускает: вызов защищён BuildConfig.DEMO_BUILD.
 */
object DemoSeeder {

    private const val SEED_PREFS = "expressive_demo_seed"
    private const val SEED_VERSION_KEY = "version"
    private const val SEED_VERSION = 1
    private const val TRACK_DURATION_MS = 200_000L
    private const val SAMPLE_RATE = 16_000

    private data class DemoTrackSpec(
        val title: String,
        val artist: String,
        val album: String,
        val year: String,
        val artIndex: Int = -1,
    )

    private data class DemoAssets(
        val audio: File,
        val covers: List<File>,
    )

    private val specs = listOf(
        DemoTrackSpec("Blinding Lights", "The Weeknd", "After Hours", "2020"),
        DemoTrackSpec("bad guy", "Billie Eilish", "WHEN WE ALL FALL ASLEEP, WHERE DO WE GO?", "2019"),
        DemoTrackSpec("Levitating", "Dua Lipa", "Future Nostalgia", "2020"),
        DemoTrackSpec("As It Was", "Harry Styles", "Harry's House", "2022"),
        DemoTrackSpec("Believer", "Imagine Dragons", "Evolve", "2017"),
        DemoTrackSpec("Shape of You", "Ed Sheeran", "÷", "2017"),
        DemoTrackSpec("Easy On Me", "Adele", "30", "2021"),
        DemoTrackSpec("A Sky Full of Stars", "Coldplay", "Ghost Stories", "2014"),
        DemoTrackSpec("Save Your Tears", "The Weeknd", "After Hours", "2020", artIndex = 0),
        DemoTrackSpec("Kill Bill", "SZA", "SOS", "2022"),
        DemoTrackSpec("Beggin'", "Måneskin", "Chosen", "2017"),
        DemoTrackSpec("The Less I Know The Better", "Tame Impala", "Currents", "2015"),
        DemoTrackSpec("Get Lucky", "Daft Punk", "Random Access Memories", "2013"),
        DemoTrackSpec("Feel It Still", "Portugal. The Man", "Woodstock", "2017"),
        DemoTrackSpec("Sunflower", "Post Malone, Swae Lee", "Spider-Man: Into the Spider-Verse", "2018"),
        DemoTrackSpec("Судно (Борис Рижий)", "Молчат Дома", "Этажи", "2018"),
    )

    private val lyricPools = listOf(
        listOf(
            "City lights are bleeding through the rain",
            "I keep your number running in my head",
            "Every empty street remembers us",
            "Turn the volume up and let it go",
            "We were only chasing something bright",
            "Now the morning finds me on my own",
            "Hold the moment, never let it fade",
            "One more chorus and I'm coming home",
        ),
        listOf(
            "Midnight traffic moving like a wave",
            "Your reflection dancing in the glass",
            "I don't need a reason to be here",
            "Let the bassline carry me away",
            "All the quiet places come alive",
            "We can make a memory tonight",
            "Nothing in the world can slow us down",
            "Keep the fire burning till the dawn",
        ),
        listOf(
            "Paper planes above the avenue",
            "Golden hour caught inside your eyes",
            "Every little thing reminds me now",
            "I would cross the ocean just to know",
            "Tell me that we're gonna be alright",
            "Hold my hand and walk into the light",
            "Somewhere there's a song that knows our names",
            "Turn it up and start it all again",
        ),
        listOf(
            "Снег на проводах и пустой перрон",
            "Город спит, а мы идём домой",
            "Я запомню этот тихий свет",
            "Он останется со мной навсегда",
            "Если ты услышишь этот ритм",
            "Просто позвони мне в поздний час",
            "Мы придумаем ещё один рассвет",
            "И оставим всё, что было, позади",
        ),
    )

    suspend fun seedIfNeeded(context: Context, container: AppContainer) {
        val seedPrefs = context.getSharedPreferences(SEED_PREFS, Context.MODE_PRIVATE)
        if (seedPrefs.getInt(SEED_VERSION_KEY, 0) < SEED_VERSION) {
            withContext(Dispatchers.IO) {
                val assets = ensureAssets(context)
                val tracks = buildTracks(assets)
                seedDatabase(container, tracks, assets)
                seedPreferences(container, tracks)
                seedPrefs.edit { putInt(SEED_VERSION_KEY, SEED_VERSION) }
            }
        }
        preparePausedPlayer(container)
    }

    /**
     * Демо открывается как «уже используемое»: мини-плеер показывает текущий
     * трек, но звук не включается автоматически и не мешает съёмке экрана.
     */
    private suspend fun preparePausedPlayer(container: AppContainer) {
        val connected = runCatching {
            withTimeoutOrNull(4_000L) {
                container.player.state.first { it.isConnected }
            }
        }.getOrNull() ?: return
        if (connected.current != null) return
        val tracks = runCatching {
            container.library.savedTracks().filter { it.id.startsWith("demo:") }
        }.getOrDefault(emptyList())
        if (tracks.isEmpty()) return
        withContext(Dispatchers.Main) {
            container.player.prepareAll(tracks, 0)
        }
    }

    private fun buildTracks(assets: DemoAssets): List<Track> {
        val audioUri = Uri.fromFile(assets.audio).toString()
        return specs.mapIndexed { index, spec ->
            val art = assets.covers.getOrElse(
                spec.artIndex.takeIf { it >= 0 } ?: (index % assets.covers.size),
            ) { assets.covers.first() }
            Track(
                id = "demo:track:$index",
                title = spec.title,
                artist = spec.artist,
                album = spec.album,
                albumKey = LocalSource.syntheticAlbumKey(spec.album, spec.artist),
                durationMs = TRACK_DURATION_MS,
                artworkUri = Uri.fromFile(art).toString(),
                playbackUri = audioUri,
                sourceId = "expressive",
                sourceName = "Expressive",
                trackNumber = 1,
                year = spec.year,
                isLocal = false,
                isLive = false,
            )
        }
    }

    private suspend fun seedDatabase(
        container: AppContainer,
        tracks: List<Track>,
        assets: DemoAssets,
    ) {
        val db = container.database
        val now = System.currentTimeMillis()

        db.withTransaction {
            val saved = db.savedTracks()
            saved.upsertAll(
                tracks.mapIndexed { index, track ->
                    track.toEntity().copy(addedAt = now - index * 90_000L)
                },
            )

            val favorites = db.favorites()
            tracks.take(7).forEachIndexed { index, track ->
                favorites.add(FavoriteEntity(track.id, now - index * 120_000L))
            }

            val playlists = db.playlists()
            val existing = playlists.getAll().associateBy { it.name }
            suspend fun seedPlaylist(name: String, ageMs: Long, indexes: List<Int>) {
                val entity = existing[name] ?: PlaylistEntity(
                    name = name,
                    createdAt = now - ageMs,
                )
                val id = if (entity.id == 0L) playlists.create(entity) else entity.id
                playlists.addTracks(
                    indexes.mapIndexed { position, trackIndex ->
                        PlaylistTrackCrossRef(
                            playlistId = id,
                            trackId = tracks[trackIndex].id,
                            position = position,
                        )
                    },
                )
            }
            seedPlaylist("Любимое", 0L, listOf(0, 1, 2, 3, 4, 5, 6))
            seedPlaylist("Утренний плейлист", 3_600_000L, listOf(7, 3, 13, 6, 14, 1))
            seedPlaylist("В дорогу", 7_200_000L, listOf(4, 5, 12, 7, 14, 2))
            seedPlaylist("Ночной драйв", 10_800_000L, listOf(0, 8, 2, 11, 10, 9))
            seedPlaylist("Инди-вечер", 14_400_000L, listOf(11, 13, 9, 8, 7, 15))

            val downloads = db.downloads()
            tracks.take(8).forEachIndexed { index, track ->
                downloads.upsert(
                    DownloadEntity(
                        trackId = track.id,
                        title = track.title,
                        artist = track.artist,
                        album = track.album,
                        status = DownloadEntity.STATUS_DONE,
                        progress = 100,
                        totalBytes = assets.audio.length(),
                        localUri = track.playbackUri,
                        artworkUri = track.artworkUri,
                        updatedAt = now - index * 3_600_000L,
                    ),
                )
            }

            val history = db.history()
            listOf(
                "The Weeknd",
                "Billie Eilish",
                "Dua Lipa",
                "lofi beats",
                "Måneskin",
                "Daft Punk",
                "night drive",
                "Молчат Дома",
            ).forEachIndexed { index, query ->
                history.add(SearchHistoryEntity(query = query, at = now - index * 2_700_000L))
            }

            tracks.forEachIndexed { index, track ->
                val pool = lyricPools[index % lyricPools.size]
                val synced = buildString {
                    pool.forEachIndexed { lineIndex, line ->
                        val seconds = 6 + lineIndex * 15
                        append("[00:")
                        append(seconds.toString().padStart(2, '0'))
                        append(".000]")
                        append(line)
                        append('\n')
                    }
                }
                db.lyrics().upsert(
                    LyricsEntity(
                        key = TrackKeys.of(track.artist, track.title),
                        plain = pool.joinToString("\n"),
                        synced = synced,
                        source = "demo",
                        updatedAt = now,
                    ),
                )
            }
        }
    }

    private suspend fun seedPreferences(container: AppContainer, tracks: List<Track>) {
        val preferences = container.preferences
        preferences.saveLastPlayed(tracks.first())
        preferences.setEclipseAccountToken(
            token = "demo-eclipse-token",
            userId = "demo-user",
            email = "demo@example.com",
        )
        preferences.setDeezerArl("demo-deezer-arl")

        val artistCounts = tracks
            .groupingBy { it.artist }
            .eachCount()
            .mapValues { (_, count) -> count * 27 + 11 }
        val trackCounts = tracks
            .mapIndexed { index, track -> "${track.title}|||${track.artist}" to 84 - index * 4 }
            .toMap()
        preferences.seedListeningStats(
            totalPlays = 486,
            totalListenMs = 108_000_000L,
            artistCounts = artistCounts,
            trackCounts = trackCounts,
        )
    }

    private fun ensureAssets(context: Context): DemoAssets {
        val dir = File(context.filesDir, "demo_media").apply { mkdirs() }
        val audio = File(dir, "expressive_demo_loop.wav")
        if (!audio.exists() || audio.length() < 1_000_000L) {
            writeDemoAudio(audio)
        }
        val covers = specs.indices.map { index ->
            val file = File(dir, "cover_$index.jpg")
            if (!file.exists() || file.length() < 5_000L) writeCover(file, index)
            file
        }
        return DemoAssets(audio = audio, covers = covers)
    }

    private fun writeDemoAudio(file: File) {
        val totalSamples = SAMPLE_RATE * (TRACK_DURATION_MS / 1000L).toInt()
        val dataSize = totalSamples * 2
        val roots = intArrayOf(57, 53, 60, 55)
        val chordFrequencies = roots.map { root ->
            doubleArrayOf(
                frequency(root - 12),
                frequency(root),
                frequency(root + 3),
                frequency(root + 7),
                frequency(root + 10),
                frequency(root + 12),
            )
        }
        val seconds = TRACK_DURATION_MS / 1000.0

        FileOutputStream(file).use { fileOut ->
            val out = BufferedOutputStream(fileOut, 1 shl 16)
            fun ascii(value: String) = out.write(value.toByteArray(Charsets.US_ASCII))
            fun le16(value: Int) {
                out.write(value and 0xFF)
                out.write((value shr 8) and 0xFF)
            }
            fun le32(value: Int) {
                out.write(value and 0xFF)
                out.write((value shr 8) and 0xFF)
                out.write((value shr 16) and 0xFF)
                out.write((value shr 24) and 0xFF)
            }

            ascii("RIFF")
            le32(36 + dataSize)
            ascii("WAVE")
            ascii("fmt ")
            le32(16)
            le16(1)
            le16(1)
            le32(SAMPLE_RATE)
            le32(SAMPLE_RATE * 2)
            le16(2)
            le16(16)
            ascii("data")
            le32(dataSize)

            for (index in 0 until totalSamples) {
                val t = index.toDouble() / SAMPLE_RATE
                val section = (t / 4.0).toInt()
                val localT = t % 4.0
                val chord = chordFrequencies[section % chordFrequencies.size]
                val pad =
                    sin(2.0 * PI * chord[0] * t) * 0.16 +
                        sin(2.0 * PI * chord[1] * t) * 0.10 +
                        sin(2.0 * PI * chord[2] * t) * 0.065 +
                        sin(2.0 * PI * chord[3] * t) * 0.055 +
                        sin(2.0 * PI * chord[4] * t) * 0.032
                val bell = sin(2.0 * PI * chord[5] * t) * exp(-localT * 2.2) * 0.045
                val kickPhase = t % 1.0
                val kick = if (kickPhase < 0.18) {
                    sin(2.0 * PI * (58.0 - 26.0 * kickPhase) * t) *
                        exp(-kickPhase * 19.0) * 0.24
                } else {
                    0.0
                }
                val hatPhase = t % 0.5
                val hat = if (hatPhase < 0.032) {
                    sin(2.0 * PI * 8_300.0 * t) * sin(2.0 * PI * 1_900.0 * t) *
                        exp(-hatPhase * 130.0) * 0.045
                } else {
                    0.0
                }
                val fadeIn = (t / 0.9).coerceIn(0.0, 1.0)
                val fadeOut = ((seconds - t) / 3.0).coerceIn(0.0, 1.0)
                val sample = ((pad + bell + kick + hat) * fadeIn * fadeOut)
                    .coerceIn(-1.0, 1.0)
                val value = (sample * 32_767.0).toInt()
                out.write(value and 0xFF)
                out.write((value shr 8) and 0xFF)
            }
            out.flush()
        }
    }

    private fun frequency(midi: Int): Double =
        440.0 * 2.0.pow((midi - 69) / 12.0)

    private fun writeCover(file: File, index: Int) {
        val size = 640
        val palettes = listOf(
            intArrayOf(0xFF13233A.toInt(), 0xFF4BF2A1.toInt()),
            intArrayOf(0xFF231A3D.toInt(), 0xFFFF6B7A.toInt()),
            intArrayOf(0xFF102A2E.toInt(), 0xFF43D9E8.toInt()),
            intArrayOf(0xFF2A1730.toInt(), 0xFF8B7BFF.toInt()),
            intArrayOf(0xFF2B1D12.toInt(), 0xFFFFC65C.toInt()),
            intArrayOf(0xFF14251F.toInt(), 0xFF9FE870.toInt()),
            intArrayOf(0xFF23151B.toInt(), 0xFFFF9E3D.toInt()),
        )
        val colors = palettes[index % palettes.size]
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                size.toFloat(),
                size.toFloat(),
                colors[0],
                colors[1],
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), background)

        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                size * 0.72f,
                size * 0.22f,
                size * 0.62f,
                Color.argb(135, 255, 255, 255),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(size * 0.72f, size * 0.22f, size * 0.62f, glow)

        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = size * 0.016f
            color = Color.argb(150, 255, 255, 255)
        }
        canvas.drawCircle(size * 0.75f, size * 0.27f, size * 0.32f, ring)

        val band = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(34, 255, 255, 255)
        }
        canvas.drawPath(
            Path().apply {
                moveTo(0f, size * 0.68f)
                lineTo(size.toFloat(), size * 0.34f)
                lineTo(size.toFloat(), size * 0.54f)
                lineTo(0f, size * 0.88f)
                close()
            },
            band,
        )

        val initials = artistInitials(specs[index].artist)
        val monogram = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size * 0.30f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            setShadowLayer(size * 0.018f, 0f, size * 0.012f, Color.argb(100, 0, 0, 0))
        }
        canvas.drawText(initials, size * 0.5f, size * 0.59f, monogram)

        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(195, 255, 255, 255)
            textSize = size * 0.043f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.18f
        }
        canvas.drawText("EXPRESSIVE", size * 0.5f, size * 0.88f, label)

        FileOutputStream(file).use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
        }
        bitmap.recycle()
    }

    private fun artistInitials(artist: String): String {
        val words = artist
            .replace(",", " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        return words
            .take(2)
            .mapNotNull { it.firstOrNull()?.uppercaseChar() }
            .joinToString("")
            .ifBlank { "EX" }
    }
}
