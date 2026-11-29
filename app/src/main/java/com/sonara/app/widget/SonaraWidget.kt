package com.sonara.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import coil.Coil
import coil.request.ImageRequest
import com.sonara.app.MainActivity
import com.sonara.app.SonaraApplication
import com.sonara.app.R
import com.sonara.app.data.Track
import com.sonara.app.service.PlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SonaraWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        SonaraWidget.requestRefresh(context.applicationContext)
    }
}

object SonaraWidget {
    private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @Volatile
    private var lastArtwork: Bitmap? = null

    @Volatile
    private var lastArtworkUrl: String? = null

    fun requestRefresh(context: Context) {
        widgetScope.launch {
            runCatching { refresh(context.applicationContext) }
        }
    }

    suspend fun refresh(context: Context) {
        val app = context.applicationContext as? SonaraApplication
        val player = runCatching { app?.player }.getOrNull()
        val track = player?.currentTrack?.value
        val playing = player?.isPlaying?.value ?: false
        val artwork = artworkFor(context, track)
        pushAll(context, track, playing, artwork)
    }

    private suspend fun artworkFor(context: Context, track: Track?): Bitmap? {
        val url = track?.imageUrl
        if (url.isNullOrBlank()) {
            lastArtwork = null
            lastArtworkUrl = null
            return null
        }
        if (url == lastArtworkUrl && lastArtwork != null) return lastArtwork
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .allowHardware(false)
                    .size(256, 256)
                    .build()
                val result = Coil.imageLoader(context).execute(request)
                (result.drawable as? BitmapDrawable)?.bitmap
            }.getOrNull()
        }
        if (bitmap != null) {
            lastArtwork = bitmap
            lastArtworkUrl = url
        }
        return bitmap
    }

    private fun pushAll(context: Context, track: Track?, playing: Boolean, artwork: Bitmap?) {
        val manager = AppWidgetManager.getInstance(context)
        val component = android.content.ComponentName(context, SonaraWidgetProvider::class.java)
        val ids = manager.getAppWidgetIds(component)
        if (ids.isEmpty()) return
        for (id in ids) {
            val layout = manager.getAppWidgetInfo(id)?.initialLayout
                ?: R.layout.widget_sonara_small
            val views = buildViews(context, layout, track, playing, artwork)
            runCatching { manager.updateAppWidget(id, views) }
        }
    }

    private fun buildViews(
        context: Context,
        layoutRes: Int,
        track: Track?,
        playing: Boolean,
        artwork: Bitmap?,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, layoutRes)
        views.setOnClickPendingIntent(R.id.widget_root, openAppIntent(context))
        if (track == null) {
            views.setViewVisibility(R.id.widget_content, View.GONE)
            views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
            views.setImageViewBitmap(R.id.widget_artwork, fallbackArtwork(context))
            views.setViewVisibility(R.id.widget_play_pause, View.GONE)
            views.setViewVisibility(R.id.widget_next, View.GONE)
            if (hasPrevButton(layoutRes)) {
                views.setViewVisibility(R.id.widget_prev, View.GONE)
            }
            if (hasEq(layoutRes)) {
                views.setViewVisibility(R.id.widget_eq, View.GONE)
            }
            return views
        }
        views.setViewVisibility(R.id.widget_content, View.VISIBLE)
        views.setViewVisibility(R.id.widget_empty, View.GONE)
        views.setViewVisibility(R.id.widget_play_pause, View.VISIBLE)
        views.setViewVisibility(R.id.widget_next, View.VISIBLE)
        if (hasPrevButton(layoutRes)) {
            views.setViewVisibility(R.id.widget_prev, View.VISIBLE)
            views.setOnClickPendingIntent(
                R.id.widget_prev,
                serviceIntent(context, PlaybackService.ACTION_PREV, 1003),
            )
        }
        views.setTextViewText(R.id.widget_title, track.title)
        views.setTextViewText(R.id.widget_artist, track.artist)
        if (hasStatusLabel(layoutRes)) {
            views.setTextViewText(
                R.id.widget_status,
                if (playing) "● LIVE" else "● PAUSED",
            )
            views.setTextColor(
                R.id.widget_status,
                if (playing) 0xFFFFF8EC.toInt() else 0xFF8A8378.toInt(),
            )
            views.setInt(
                R.id.widget_status,
                "setBackgroundResource",
                if (playing) R.drawable.widget_status_live else R.drawable.widget_status_paused,
            )
        }
        if (hasEq(layoutRes)) {
            views.setViewVisibility(R.id.widget_eq, View.VISIBLE)
            views.setImageViewBitmap(R.id.widget_eq, eqBitmap(playing))
        }
        if (artwork != null) {
            views.setImageViewBitmap(R.id.widget_artwork, discArtwork(context, artwork))
        } else {
            views.setImageViewBitmap(R.id.widget_artwork, fallbackArtwork(context))
        }
        val buttonBitmap = playPauseBitmap(context, playing)
        if (buttonBitmap != null) {
            views.setInt(
                R.id.widget_play_pause,
                "setBackgroundResource",
                android.R.color.transparent,
            )
            views.setImageViewBitmap(R.id.widget_play_pause, buttonBitmap)
        } else {
            views.setImageViewResource(
                R.id.widget_play_pause,
                if (playing) R.drawable.widget_ic_pause else R.drawable.widget_ic_play,
            )
        }
        views.setOnClickPendingIntent(
            R.id.widget_play_pause,
            serviceIntent(context, PlaybackService.ACTION_TOGGLE, 1001),
        )
        views.setOnClickPendingIntent(
            R.id.widget_next,
            serviceIntent(context, PlaybackService.ACTION_NEXT, 1002),
        )
        return views
    }

    private fun hasPrevButton(layoutRes: Int): Boolean =
        layoutRes == R.layout.widget_sonara_wide

    private fun hasStatusLabel(layoutRes: Int): Boolean =
        layoutRes == R.layout.widget_sonara_wide

    private fun hasEq(layoutRes: Int): Boolean =
        layoutRes == R.layout.widget_sonara_wide

    private const val RING_SWEEP = 223f

    private fun discArtwork(context: Context, src: Bitmap): Bitmap {
        val size = minOf(src.width, src.height).coerceAtLeast(1)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val c = size / 2f
        val clip = Path().apply {
            addCircle(c, c, c, Path.Direction.CW)
        }
        canvas.clipPath(clip)
        val sx = (src.width - size) / 2
        val sy = (src.height - size) / 2
        canvas.drawBitmap(
            src,
            Rect(sx, sy, sx + size, sy + size),
            RectF(0f, 0f, size.toFloat(), size.toFloat()),
            null,
        )
        val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x40FFF8EC.toInt()
            style = Paint.Style.STROKE
            strokeWidth = (size * 0.006f).coerceAtLeast(1f)
        }
        for (fraction in floatArrayOf(0.78f, 0.62f, 0.46f, 0.30f)) {
            canvas.drawCircle(c, c, c * fraction, groovePaint)
        }
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFF4E24.toInt()
            style = Paint.Style.STROKE
            strokeWidth = size * 0.035f
        }
        canvas.drawCircle(c, c, c - ringPaint.strokeWidth / 2f, ringPaint)
        val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFF4E24.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawCircle(c, c, size * 0.09f, holePaint)
        val holeRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFF8EC.toInt()
            style = Paint.Style.STROKE
            strokeWidth = size * 0.02f
        }
        canvas.drawCircle(c, c, size * 0.10f, holeRingPaint)
        return out
    }

    private fun fallbackArtwork(context: Context): Bitmap {
        val size = 256
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val c = size / 2f
        val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFF8EC.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawCircle(c, c, c, discPaint)
        val mark = ContextCompat.getDrawable(context, R.drawable.ic_logo_ripples)
        if (mark != null) {
            val inset = (size * 0.15f).toInt()
            mark.setBounds(inset, inset, size - inset, size - inset)
            mark.draw(canvas)
        } else {
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFF4E24.toInt()
                style = Paint.Style.FILL
            }
            canvas.drawCircle(c, c, size * 0.09f, dotPaint)
        }
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFF4E24.toInt()
            style = Paint.Style.STROKE
            strokeWidth = size * 0.035f
        }
        canvas.drawCircle(c, c, c - ringPaint.strokeWidth / 2f, ringPaint)
        return out
    }

    private fun playPauseBitmap(context: Context, playing: Boolean): Bitmap? {
        return runCatching {
            val density = context.resources.displayMetrics.density
            val size = (48f * density * 3f).toInt().coerceAtLeast(144)
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val c = size / 2f
            val ringRadius = size * 0.44f
            val ringWidth = size * 0.055f
            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x4DFFF8EC.toInt()
                style = Paint.Style.STROKE
                strokeWidth = ringWidth
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawCircle(c, c, ringRadius, trackPaint)
            val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFF4E24.toInt()
                style = Paint.Style.STROKE
                strokeWidth = ringWidth
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawArc(
                RectF(c - ringRadius, c - ringRadius, c + ringRadius, c + ringRadius),
                -90f, RING_SWEEP, false, sweepPaint,
            )
            val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFF4E24.toInt()
                style = Paint.Style.FILL
            }
            canvas.drawCircle(c, c, size * 0.36f, discPaint)
            val icon = ContextCompat.getDrawable(
                context,
                if (playing) R.drawable.widget_ic_pause else R.drawable.widget_ic_play,
            ) ?: return@runCatching null
            val half = size * 0.25f
            icon.setBounds(
                (c - half).toInt(), (c - half).toInt(),
                (c + half).toInt(), (c + half).toInt(),
            )
            icon.draw(canvas)
            out
        }.getOrNull()
    }

    private fun eqBitmap(playing: Boolean): Bitmap {
        val w = 120
        val h = 42
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (playing) 0xFFFF4E24.toInt() else 0xFF8A8378.toInt()
            style = Paint.Style.FILL
        }
        val heights = if (playing) {
            intArrayOf(36, 18, 42, 24, 33)
        } else {
            intArrayOf(12, 12, 12, 12, 12)
        }
        val barW = 12f
        val gap = 15f
        for (i in heights.indices) {
            val bh = heights[i].toFloat()
            val left = i * (barW + gap)
            canvas.drawRoundRect(
                left, h - bh, left + barW, h.toFloat(),
                3f, 3f, paint,
            )
        }
        return out
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(context, 1000, intent, pendingFlags())
    }

    private fun serviceIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, PlaybackService::class.java).setAction(action)
        return PendingIntent.getService(context, requestCode, intent, pendingFlags())
    }

    private fun pendingFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
}
