package zckymc.tvguide

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import zckymc.tvguide.R
import zckymc.tvguide.data.GuideChannel
import zckymc.tvguide.data.PlaybackTarget
import zckymc.tvguide.data.Programme
import zckymc.tvguide.data.SkyGuideRepository
import zckymc.tvguide.data.firstPaintGuideSubset
import zckymc.tvguide.data.hasUsableSkyListings
import zckymc.tvguide.playback.AppHandoffLauncher
import zckymc.tvguide.playback.LaunchResult
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val programmeHorizon = Duration.ofHours(12)
    private val maxProgrammesPerChannel = 24
    private val ui = Handler(Looper.getMainLooper())
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
    private val dateFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.UK).withZone(ZoneId.systemDefault())

    private lateinit var root: FrameLayout
    private lateinit var loadingOverlay: FrameLayout
    private lateinit var loadingText: TextView
    private lateinit var statusView: TextView
    private lateinit var clockView: TextView
    private lateinit var dateView: TextView
    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: GuideAdapter

    private lateinit var launcher: AppHandoffLauncher
    private lateinit var repository: SkyGuideRepository

    private var channels: List<GuideChannel> = emptyList()
    private var focusedChannelIndex = 0
    private val focusedProgrammeIndexByChannelId = mutableMapOf<String, Int>()
    private var now: Instant = Instant.now()
    private var guideStatusText: String = ""
    private var transientStatusText: String? = null
    private var lastKeyHandledAtMs: Long = 0L
    private var lastRepeatHandledAtMs: Long = 0L
    private val refreshThresholdMs = 5 * 60 * 1000L
    private val clockRunnable = object : Runnable {
        override fun run() {
            if (!::clockView.isInitialized) return
            val nowInstant = Instant.now()
            clockView.text = timeFormatter.format(nowInstant)
            if (::dateView.isInitialized) {
                dateView.text = dateFormatter.format(nowInstant)
            }
            ui.postDelayed(this, 30_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        launcher = AppHandoffLauncher(this)
        repository = SkyGuideRepository(this)

        root = FrameLayout(this).apply { setBackgroundColor(0xFF17131D.toInt()) }
        setContentView(root)

        buildUi()
        clockRunnable.run()
        fastLoadThenRefresh()
    }

    override fun onDestroy() {
        ui.removeCallbacks(clockRunnable)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        transientStatusText = null
        renderStatus()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (channels.isEmpty()) return super.onKeyDown(keyCode, event)
        val repeatCount = event?.repeatCount ?: 0
        val nowMs = android.os.SystemClock.uptimeMillis()
        val directional = keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT
        if (directional) {
            if (repeatCount == 0) {
                if (nowMs - lastKeyHandledAtMs < 45L) return true
                lastKeyHandledAtMs = nowMs
            } else {
                if (nowMs - lastRepeatHandledAtMs < 45L) return true
                lastRepeatHandledAtMs = nowMs
            }
        }

        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                moveChannel(1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                moveChannel(-1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                moveProgramme(1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                moveProgramme(-1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                launchFocusedProgramme()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                -> return onKeyDown(event.keyCode, event)
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun buildUi() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(0xFF17131D.toInt())
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            gravity = Gravity.CENTER_VERTICAL
        }

        headerRow.addView(TextView(this).apply {
            text = "TV GUIDE"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 18f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })

        val clockStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val nowInstant = Instant.now()
        clockView = TextView(this).apply {
            setTextColor(0xFFB7A8D4.toInt())
            textSize = 17f
            text = timeFormatter.format(nowInstant)
            gravity = Gravity.END
            textAlignment = View.TEXT_ALIGNMENT_VIEW_END
        }
        dateView = TextView(this).apply {
            setTextColor(0xFFB7A8D4.toInt())
            textSize = 15f
            text = dateFormatter.format(nowInstant)
            gravity = Gravity.END
            textAlignment = View.TEXT_ALIGNMENT_VIEW_END
        }
        clockStack.addView(clockView)
        clockStack.addView(dateView)
        headerRow.addView(clockStack)
        container.addView(headerRow)

        statusView = TextView(this).apply {
            setTextColor(0xFF9DC0FF.toInt())
            textSize = 12f
            setPadding(0, dp(4), 0, dp(10))
        }
        container.addView(statusView)

        recyclerView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity, RecyclerView.VERTICAL, false)
            overScrollMode = View.OVER_SCROLL_NEVER
            setHasFixedSize(true)
            itemAnimator = null
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        adapter = GuideAdapter(
            getNow = { now },
            getProgrammeHorizon = { programmeHorizon },
            getMaxProgrammesPerChannel = { maxProgrammesPerChannel },
            timeFormatter = timeFormatter,
            getFocusedChannelIndex = { focusedChannelIndex },
            getFocusedProgrammeIndex = { channelId -> focusedProgrammeIndexByChannelId[channelId] ?: 0 },
            onProgrammeClick = { channel, programme -> launchProgramme(channel, programme) },
        )
        recyclerView.adapter = adapter
        container.addView(recyclerView)

        root.addView(container)

        loadingOverlay = FrameLayout(this).apply {
            setBackgroundColor(0xFF17131D.toInt())
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }

        val loadingStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }

        loadingStack.addView(ProgressBar(this).apply { isIndeterminate = true })
        loadingText = TextView(this).apply {
            text = "Loading guide..."
            setTextColor(0xFFD4C8E8.toInt())
            textSize = 18f
            setPadding(0, dp(14), 0, 0)
        }
        loadingStack.addView(loadingText)
        loadingOverlay.addView(loadingStack)
        root.addView(loadingOverlay)
    }

    private fun fastLoadThenRefresh() {
        thread(name = "guide-load") {
            now = Instant.now()
            val quick = repository.loadFast()
            val quickChannels = firstPaintGuideSubset(quick.channels, now, programmeHorizon)
            ui.post {
                applyChannels(quickChannels)
                guideStatusText = quick.status
                renderStatus()
                showLoading(false)
            }

            // Cold-start path: prefer local bundled/cache data first so we can show
            // real listings before waiting on network.
            val local = runCatching { repository.load(allowNetwork = false) }.getOrNull()
            if (local != null && hasUsableSkyListings(local.channels)) {
                now = Instant.now()
                val localChannels = firstPaintGuideSubset(local.channels, now, programmeHorizon)
                ui.post {
                    applyChannels(localChannels)
                    // Local pass is an interim stage; avoid showing transient
                    // "unavailable" warnings before the live refresh completes.
                    guideStatusText = ""
                    renderStatus()
                }
            }

            val forceRefresh = repository.shouldForceRefresh(refreshThresholdMs)
            val full = runCatching {
                repository.load(
                    allowNetwork = true,
                    forceNetworkRefresh = forceRefresh,
                )
            }.getOrNull()
            if (full != null) {
                now = Instant.now()
                val fullChannels = firstPaintGuideSubset(full.channels, now, programmeHorizon)
                ui.post {
                    applyChannels(fullChannels)
                    guideStatusText = if (full.status.contains("unavailable", ignoreCase = true)) {
                        "Guide unavailable"
                    } else if (forceRefresh && full.status.startsWith("Saved", ignoreCase = true)) {
                        "Using cached listings - refresh unavailable"
                    } else {
                        ""
                    }
                    renderStatus()
                }
            }
        }
    }

    private fun showLoading(show: Boolean) {
        loadingOverlay.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun applyChannels(newChannels: List<GuideChannel>) {
        channels = newChannels
        if (focusedChannelIndex >= channels.size) focusedChannelIndex = (channels.size - 1).coerceAtLeast(0)
        adapter.submit(channels)
        recyclerView.scrollToPosition(focusedChannelIndex)
    }

    private fun moveChannel(delta: Int) {
        if (channels.isEmpty()) return
        val newIndex = (focusedChannelIndex + delta).coerceIn(0, channels.lastIndex)
        if (newIndex == focusedChannelIndex) return
        val previous = focusedChannelIndex
        focusedChannelIndex = newIndex
        val channelId = channels[focusedChannelIndex].id
        focusedProgrammeIndexByChannelId[channelId] = focusedProgrammeIndexByChannelId[channelId] ?: 0

        adapter.notifyItemChanged(previous)
        adapter.notifyItemChanged(focusedChannelIndex)
        (recyclerView.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(focusedChannelIndex, dp(80))
    }

    private fun moveProgramme(delta: Int) {
        val channel = channels.getOrNull(focusedChannelIndex) ?: return
        val list = visibleProgrammes(channel)
        if (list.isEmpty()) return
        val current = focusedProgrammeIndexByChannelId[channel.id] ?: 0
        val next = (current + delta).coerceIn(0, list.lastIndex)
        if (next == current) return
        focusedProgrammeIndexByChannelId[channel.id] = next
        adapter.notifyItemChanged(focusedChannelIndex)
    }

    private fun launchFocusedProgramme() {
        val channel = channels.getOrNull(focusedChannelIndex) ?: return
        val list = visibleProgrammes(channel)
        if (list.isEmpty()) return
        val idx = (focusedProgrammeIndexByChannelId[channel.id] ?: 0).coerceIn(0, list.lastIndex)
        launchProgramme(channel, list[idx])
    }

    private fun launchProgramme(channel: GuideChannel, programme: Programme) {
        val handoff = channel.playback as? PlaybackTarget.ProviderHandoff ?: return
        val result = launcher.launch(
            handoff.copy(
                contentUri = programme.contentUri,
                programmeIntent = programme.programmeIntent,
            ),
        )
        transientStatusText = when (result) {
            is LaunchResult.Opened -> "Opening ${result.destination}"
            is LaunchResult.Failed -> result.message
        }
        renderStatus()
    }

    private fun renderStatus() {
        statusView.text = transientStatusText ?: guideStatusText
    }

    private fun visibleProgrammes(channel: GuideChannel): List<Programme> = channel.programmes
        .asSequence()
        .filter { it.endsAt > now && it.startsAt < now.plus(programmeHorizon) }
        .take(maxProgrammesPerChannel)
        .toList()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private class GuideAdapter(
        private val getNow: () -> Instant,
        private val getProgrammeHorizon: () -> Duration,
        private val getMaxProgrammesPerChannel: () -> Int,
        private val timeFormatter: DateTimeFormatter,
        private val getFocusedChannelIndex: () -> Int,
        private val getFocusedProgrammeIndex: (String) -> Int,
        private val onProgrammeClick: (GuideChannel, Programme) -> Unit,
    ) : RecyclerView.Adapter<GuideAdapter.RowHolder>() {
        private var items: List<GuideChannel> = emptyList()

        fun submit(newItems: List<GuideChannel>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder {
            val context = parent.context
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(context, 8) }
            }

            val left = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(context, 190), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            val channelLogo = ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(context, 72),
                )
                scaleType = ImageView.ScaleType.FIT_CENTER
                adjustViewBounds = true
                visibility = View.GONE
            }
            left.addView(channelLogo)
            row.addView(left)

            val strip = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(context, 6), 0, dp(context, 6), 0)
            }
            val stripScroller = HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                isSmoothScrollingEnabled = true
                isFocusable = false
                isFocusableInTouchMode = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(strip)
            }
            row.addView(stripScroller)
            return RowHolder(row, channelLogo, stripScroller, strip)
        }

        override fun onBindViewHolder(holder: RowHolder, position: Int) {
            val channel = items[position]
            val isFocused = position == getFocusedChannelIndex()
            holder.root.setBackgroundResource(if (isFocused) R.drawable.bg_row_focused else R.drawable.bg_row_default)

            val logo = loadLocalLogo(holder.root, channel.logoUri)
            if (logo != null) {
                holder.channelLogo.setImageBitmap(logo)
                holder.channelLogo.visibility = View.VISIBLE
            } else {
                holder.channelLogo.setImageDrawable(null)
                holder.channelLogo.visibility = View.GONE
            }

            val now = getNow()
            val horizon = getProgrammeHorizon()
            val cap = getMaxProgrammesPerChannel()
            val programmes = channel.programmes.asSequence()
                .filter { it.endsAt > now && it.startsAt < now.plus(horizon) }
                .take(cap)
                .toList()
            val focusedProgramme = getFocusedProgrammeIndex(channel.id)

            holder.programmeStripScroller.clearFocus()

            holder.programmeStrip.removeAllViews()
            programmes.forEachIndexed { index, programme ->
                holder.programmeStrip.addView(programmeCard(holder.programmeStrip, channel, programme, index == focusedProgramme && isFocused, now, timeFormatter, onProgrammeClick))
            }
            if (programmes.isEmpty()) {
                holder.programmeStrip.addView(TextView(holder.programmeStrip.context).apply {
                    text = "No listings"
                    setTextColor(0xFF9DC0FF.toInt())
                    textSize = 11f
                })
            }

            if (isFocused && programmes.isNotEmpty()) {
                holder.programmeStripScroller.post {
                    val focusedChild = holder.programmeStrip.getChildAt(focusedProgramme)
                    if (focusedChild != null) {
                        val target = (focusedChild.left - dp(holder.programmeStrip.context, 24)).coerceAtLeast(0)
                        holder.programmeStripScroller.smoothScrollTo(target, 0)
                    }
                }
            } else {
                holder.programmeStripScroller.scrollTo(0, 0)
            }
        }

        override fun getItemCount(): Int = items.size

        class RowHolder(
            val root: LinearLayout,
            val channelLogo: ImageView,
            val programmeStripScroller: HorizontalScrollView,
            val programmeStrip: LinearLayout,
        ) : RecyclerView.ViewHolder(root)

        companion object {
            private fun programmeCard(
                parent: ViewGroup,
                channel: GuideChannel,
                programme: Programme,
                showDetails: Boolean,
                now: Instant,
                timeFormatter: DateTimeFormatter,
                onProgrammeClick: (GuideChannel, Programme) -> Unit,
            ): View {
                val context = parent.context
                val totalMinutes = Duration.between(programme.startsAt, programme.endsAt).toMinutes().coerceAtLeast(1)
                val elapsedMinutes = Duration.between(programme.startsAt, now).toMinutes().coerceIn(0, totalMinutes)
                val progress = (elapsedMinutes * 100L / totalMinutes).toInt().coerceIn(0, 100)

                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(if (showDetails) R.drawable.bg_card_focused else R.drawable.bg_card_default)
                    setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8))
                    layoutParams = LinearLayout.LayoutParams(dp(context, 280), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = dp(context, 8)
                    }
                    setOnClickListener { onProgrammeClick(channel, programme) }
                }

                card.addView(TextView(context).apply {
                    text = "${timeFormatter.format(programme.startsAt)}-${timeFormatter.format(programme.endsAt)}  ${elapsedMinutes}/${totalMinutes}m"
                    setTextColor(0xFFB7A8D4.toInt())
                    textSize = 11f
                })

                card.addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    this.progress = progress
                    progressTintList = android.content.res.ColorStateList.valueOf(0xFF2E8BFF.toInt())
                    progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0xFF4A3F5E.toInt())
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 4)).apply {
                        topMargin = dp(context, 4)
                    }
                })

                card.addView(TextView(context).apply {
                    text = programme.title
                    setTextColor(0xFFFFFFFF.toInt())
                    textSize = 14f
                    setPadding(0, dp(context, 6), 0, 0)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })

                if (showDetails && programme.synopsis.isNotBlank()) {
                    card.addView(TextView(context).apply {
                        text = programme.synopsis
                        setTextColor(0xFFD4C8E8.toInt())
                        textSize = 11f
                        setPadding(0, dp(context, 4), 0, 0)
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                }

                return card
            }

            private fun dp(context: android.content.Context, value: Int): Int =
                (value * context.resources.displayMetrics.density).toInt()

            private val logoCache = object : android.util.LruCache<String, Bitmap>(80) {}

            private fun loadLocalLogo(parent: View, uri: String?): Bitmap? {
                if (uri.isNullOrBlank() || !uri.startsWith("asset:///")) return null
                logoCache.get(uri)?.let { return it }
                val assetPath = uri.removePrefix("asset:///")
                val bitmap = runCatching {
                    parent.context.assets.open(assetPath).use { input ->
                        BitmapFactory.decodeStream(input)
                    }
                }.getOrNull()
                if (bitmap != null) logoCache.put(uri, bitmap)
                return bitmap
            }
        }
    }
}
