package zckymc.tvguide.data

import android.content.Context
import zckymc.tvguide.PerfMarkers
import zckymc.tvguide.BuildConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.util.Base64

data class GuideLoadResult(
    val channels: List<GuideChannel>,
    val status: String,
)

class SkyGuideRepository(private val context: Context) {
    private val parser = XmlTvGuideParser()
    private val cacheFile = File(context.filesDir, "sky-guide.xml")
    private val parsedCacheFile = File(context.filesDir, "sky-guide.parsed.tsv")
    private val fastCacheFile = File(context.filesDir, "sky-guide.fast.tsv")

    fun shouldForceRefresh(maxAgeMillis: Long): Boolean {
        if (!cacheFile.exists()) return true
        val age = System.currentTimeMillis() - cacheFile.lastModified()
        return age > maxAgeMillis
    }

    /**
     * Fast startup path for TV UIs: never parse large XML feeds on the critical path.
     * Uses a tiny precomputed cache when available; otherwise placeholders.
     */
    fun loadFast(): GuideLoadResult {
        val now = System.currentTimeMillis()
        val fastCacheFresh = fastCacheFile.exists() && now - fastCacheFile.lastModified() < 30 * 60 * 1000L
        if (fastCacheFresh) {
            runCatching { readFastCache(fastCacheFile) }.getOrNull()
                ?.takeIf(::hasUsableSkyListings)
                ?.let { channels ->
                    return GuideLoadResult(channels, "")
                }
        }
        val fallbackNow = Instant.now()
        val fastChannels = ChannelCatalog.channels.map { catalog ->
            GuideChannel(
                id = catalog.id,
                number = catalog.number,
                name = catalog.displayName,
                providerLabel = catalog.providerLabel,
                accentArgb = catalog.accentArgb,
                logoUri = catalog.logoUri,
                category = catalog.category,
                playback = PlaybackTarget.ProviderHandoff(
                    provider = catalog.provider,
                    channelId = catalog.id,
                    channelUri = catalog.channelUri,
                    terrestrialLcn = catalog.terrestrialLcn,
                ),
                programmes = listOf(
                    Programme(
                        id = "${catalog.id}-loading",
                        title = "Loading listings...",
                        synopsis = "Fetching the latest schedule.",
                        startsAt = fallbackNow,
                        endsAt = fallbackNow.plusSeconds(3 * 60 * 60),
                    ),
                ),
            )
        }
        return GuideLoadResult(fastChannels, "Loading latest listings...")
    }

    fun load(
        allowNetwork: Boolean = true,
        forceNetworkRefresh: Boolean = false,
    ): GuideLoadResult {
        PerfMarkers.mark("sky_repo_load_start")
        val loadStart = System.nanoTime()
        val bundled by lazy { context.assets.open("sky-guide.xml").use(parser::parse) }
        val now = System.currentTimeMillis()
        val parsedCachedFresh = parsedCacheFile.exists() && now - parsedCacheFile.lastModified() < 30 * 60 * 1000L
        val parsedCachedResult = if (parsedCachedFresh) {
            runCatching { readParsedCache(parsedCacheFile) }.getOrNull()
                ?.takeIf(::hasUsableSkyListings)
                ?.let { channels ->
                    GuideLoadResult(
                        mergeGuideSchedules(channels, bundled),
                        "Saved Sky listings",
                    )
                }
        } else {
            null
        }
        val cachedFresh = cacheFile.exists() && now - cacheFile.lastModified() < 30 * 60 * 1000L
        val cachedResult = if (cachedFresh) {
            runCatching { cacheFile.inputStream().use(parser::parse) }.getOrNull()
                ?.takeIf(::hasUsableSkyListings)
                ?.let { channels ->
                    runCatching { writeParsedCache(parsedCacheFile, channels) }
                    GuideLoadResult(
                        mergeGuideSchedules(channels, bundled),
                        "Saved Sky listings",
                    )
                }
        } else null
        val networkResult = if (allowNetwork && BuildConfig.EPG_URL.isNotBlank()) {
            runCatching { download(BuildConfig.EPG_URL) }.getOrNull()?.let { bytes ->
                val channels = bytes.inputStream().use(parser::parse)
                if (hasUsableSkyListings(channels)) {
                    cacheFile.writeBytes(bytes)
                    runCatching { writeParsedCache(parsedCacheFile, channels) }
                    runCatching { writeFastCache(fastCacheFile, channels) }
                    GuideLoadResult(
                        mergeGuideSchedules(channels, bundled),
                        "Live Sky listings",
                    )
                } else {
                    null
                }
            }
        } else {
            null
        }

        val base = if (forceNetworkRefresh) {
            networkResult ?: parsedCachedResult ?: cachedResult
        } else {
            parsedCachedResult ?: cachedResult ?: networkResult
        } ?: parsedCachedResult ?: if (cacheFile.exists()) {
            runCatching { cacheFile.inputStream().use(parser::parse) }.getOrNull()?.let { channels ->
                if (hasUsableSkyListings(channels)) {
                    runCatching { writeParsedCache(parsedCacheFile, channels) }
                    GuideLoadResult(
                        mergeGuideSchedules(channels, bundled),
                        "Saved Sky listings — refresh unavailable",
                    )
                } else {
                    null
                }
            }
        } else {
            null
        } ?: if (hasUsableSkyListings(bundled)) {
            GuideLoadResult(
                mergeGuideSchedules(bundled, emptyList()),
                "Sky listings bundled with this build",
            )
        } else {
            GuideLoadResult(
                ChannelCatalog.channels.map { catalog ->
                    val fallbackNow = Instant.now()
                    GuideChannel(
                        id = catalog.id,
                        number = catalog.number,
                        name = catalog.displayName,
                        providerLabel = catalog.providerLabel,
                        accentArgb = catalog.accentArgb,
                        logoUri = catalog.logoUri,
                        category = catalog.category,
                        playback = PlaybackTarget.ProviderHandoff(
                            provider = catalog.provider,
                            channelId = catalog.id,
                            channelUri = catalog.channelUri,
                            terrestrialLcn = catalog.terrestrialLcn,
                        ),
                        programmes = listOf(
                            Programme(
                                id = "${catalog.id}-listings-unavailable",
                                title = "Listings unavailable",
                                synopsis = "Unable to fetch current listings.",
                                startsAt = fallbackNow,
                                endsAt = fallbackNow.plusSeconds(12 * 60 * 60),
                            ),
                        ),
                    )
                },
                "Sky listings unavailable",
            )
        }

        runCatching { writeFastCache(fastCacheFile, base.channels) }
        val elapsedMs = (System.nanoTime() - loadStart) / 1_000_000
        PerfMarkers.mark(
            "sky_repo_load_done",
            "baseChannels=${base.channels.size} parsedCache=${parsedCachedResult != null} elapsedMs=$elapsedMs",
        )
        return base
    }

    private fun writeFastCache(file: File, channels: List<GuideChannel>) {
        val now = Instant.now()
        val end = now.plus(Duration.ofHours(3))
        val rows = buildString {
            channels.forEach { channel ->
                channel.programmes.asSequence()
                    .filter { it.endsAt > now && it.startsAt < end }
                    .take(6)
                    .forEach { programme ->
                        append(channel.id).append('\t')
                        append(programme.id).append('\t')
                        append(encode(programme.title)).append('\t')
                        append(encode(programme.synopsis)).append('\t')
                        append(programme.startsAt.toEpochMilli()).append('\t')
                        append(programme.endsAt.toEpochMilli()).append('\t')
                        append(encode(programme.contentUri.orEmpty())).append('\n')
                    }
            }
        }
        file.writeText(rows)
    }

    private fun readFastCache(file: File): List<GuideChannel> {
        val byChannel = mutableMapOf<String, MutableList<Programme>>()
        file.forEachLine { line ->
            val parts = line.split('\t')
            if (parts.size < 7) return@forEachLine
            val channelId = parts[0]
            val start = parts[4].toLongOrNull() ?: return@forEachLine
            val end = parts[5].toLongOrNull() ?: return@forEachLine
            byChannel.getOrPut(channelId) { mutableListOf() }.add(
                Programme(
                    id = parts[1],
                    title = decode(parts[2]),
                    synopsis = decode(parts[3]),
                    startsAt = Instant.ofEpochMilli(start),
                    endsAt = Instant.ofEpochMilli(end),
                    contentUri = decode(parts[6]).ifBlank { null },
                ),
            )
        }

        val fallbackNow = Instant.now()
        return ChannelCatalog.channels.map { catalog ->
            val schedule = byChannel[catalog.id]
                ?.sortedBy { it.startsAt }
                ?.take(6)
                ?.ifEmpty {
                    listOf(
                        Programme(
                            id = "${catalog.id}-loading",
                            title = "Loading listings...",
                            synopsis = "Fetching the latest schedule.",
                            startsAt = fallbackNow,
                            endsAt = fallbackNow.plusSeconds(3 * 60 * 60),
                        ),
                    )
                }
                ?: listOf(
                    Programme(
                        id = "${catalog.id}-loading",
                        title = "Loading listings...",
                        synopsis = "Fetching the latest schedule.",
                        startsAt = fallbackNow,
                        endsAt = fallbackNow.plusSeconds(3 * 60 * 60),
                    ),
                )

            GuideChannel(
                id = catalog.id,
                number = catalog.number,
                name = catalog.displayName,
                providerLabel = catalog.providerLabel,
                accentArgb = catalog.accentArgb,
                logoUri = catalog.logoUri,
                category = catalog.category,
                playback = PlaybackTarget.ProviderHandoff(
                    provider = catalog.provider,
                    channelId = catalog.id,
                    channelUri = catalog.channelUri,
                    terrestrialLcn = catalog.terrestrialLcn,
                ),
                programmes = schedule,
            )
        }
    }

    private fun writeParsedCache(file: File, channels: List<GuideChannel>) {
        file.parentFile?.mkdirs()
        val rows = buildString {
            channels.forEach { channel ->
                channel.programmes.forEach { programme ->
                    append(channel.id).append('\t')
                    append(programme.id).append('\t')
                    append(encode(programme.title)).append('\t')
                    append(encode(programme.synopsis)).append('\t')
                    append(programme.startsAt.toEpochMilli()).append('\t')
                    append(programme.endsAt.toEpochMilli()).append('\t')
                    append(encode(programme.imageUri.orEmpty())).append('\t')
                    append(encode(programme.episodeLabel.orEmpty())).append('\t')
                    append(encode(programme.contentUri.orEmpty())).append('\n')
                }
            }
        }
        file.writeText(rows)
    }

    private fun readParsedCache(file: File): List<GuideChannel> {
        val byChannel = mutableMapOf<String, MutableList<Programme>>()
        file.forEachLine { line ->
            val parts = line.split('\t')
            if (parts.size < 9) return@forEachLine
            val channelId = parts[0]
            val start = parts[4].toLongOrNull() ?: return@forEachLine
            val end = parts[5].toLongOrNull() ?: return@forEachLine
            byChannel.getOrPut(channelId) { mutableListOf() }.add(
                Programme(
                    id = parts[1],
                    title = decode(parts[2]),
                    synopsis = decode(parts[3]),
                    startsAt = Instant.ofEpochMilli(start),
                    endsAt = Instant.ofEpochMilli(end),
                    imageUri = decode(parts[6]).ifBlank { null },
                    episodeLabel = decode(parts[7]).ifBlank { null },
                    contentUri = decode(parts[8]).ifBlank { null },
                ),
            )
        }
        return ChannelCatalog.channels.map { catalog ->
            val listedSchedule = byChannel[catalog.id]
                ?.distinctBy { it.id }
                ?.sortedBy { it.startsAt }
                ?.take(96)
                .orEmpty()
            val fallbackNow = Instant.now()
            val schedule = listedSchedule.ifEmpty {
                listOf(
                    Programme(
                        id = "${catalog.xmlTvId}-listings-unavailable",
                        title = "Listings unavailable",
                        synopsis = "This channel is available through ${catalog.providerLabel}.",
                        startsAt = fallbackNow,
                        endsAt = fallbackNow.plusSeconds(24 * 60 * 60),
                    ),
                )
            }
            GuideChannel(
                id = catalog.id,
                number = catalog.number,
                name = catalog.displayName,
                providerLabel = catalog.providerLabel,
                accentArgb = catalog.accentArgb,
                logoUri = catalog.logoUri,
                category = catalog.category,
                playback = PlaybackTarget.ProviderHandoff(
                    provider = catalog.provider,
                    channelId = catalog.id,
                    channelUri = catalog.channelUri,
                    terrestrialLcn = catalog.terrestrialLcn,
                ),
                programmes = schedule,
            )
        }
    }

    private fun encode(value: String): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(value.toByteArray(Charsets.UTF_8))

    private fun decode(value: String): String = runCatching {
        String(Base64.getUrlDecoder().decode(value), Charsets.UTF_8)
    }.getOrDefault("")

    private fun download(feedUrl: String): ByteArray {
        val connection = URL(feedUrl).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 5_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Accept", "application/xml, text/xml")
            check(connection.responseCode in 200..299) { "EPG server returned ${connection.responseCode}" }
            connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }
}

/**
 * A feed is only a valid Sky guide when it contains current data for the
 * main terrestrial rows.
 */
internal fun hasUsableSkyListings(channels: List<GuideChannel>): Boolean {
    val coreIds = setOf("bbc-one", "bbc-two", "itv1", "channel-4", "five")
    val core = channels.filter { it.id in coreIds }
    return core.size >= 3 && core.count { channel ->
        channel.programmes.any { !it.id.endsWith("-listings-unavailable") }
    } >= 3
}

/** Keeps a fresh hosted feed authoritative while filling newly-added rows from the APK. */
internal fun mergeGuideSchedules(
    primary: List<GuideChannel>,
    bundledFallback: List<GuideChannel>,
): List<GuideChannel> {
    val bundledById = bundledFallback.associateBy { it.id }
    return primary.map { channel ->
        val hasListings = channel.programmes.any { !it.id.endsWith("-listings-unavailable") }
        val bundled = bundledById[channel.id]
        val bundledHasListings = bundled?.programmes?.any { !it.id.endsWith("-listings-unavailable") } == true
        when {
            hasListings -> channel
            bundledHasListings -> channel.copy(programmes = bundled!!.programmes)
            else -> channel
        }
    }
}

/**
 * Returns a lightweight channel list for first paint by trimming each channel's
 * programme list to a near-future window while preserving metadata.
 */
internal fun firstPaintGuideSubset(
    channels: List<GuideChannel>,
    now: Instant,
    horizon: java.time.Duration = java.time.Duration.ofHours(8),
): List<GuideChannel> {
    val start = now.minusSeconds(30 * 60)
    val end = now.plus(horizon)
    return channels.map { channel ->
        val trimmed = channel.programmes.filter { it.endsAt > start && it.startsAt < end }
        if (trimmed.isEmpty()) channel else channel.copy(programmes = trimmed)
    }
}
