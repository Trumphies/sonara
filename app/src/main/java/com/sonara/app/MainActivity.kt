package com.sonara.app

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.sonara.app.data.CrashReportStore
import com.sonara.app.data.isJamDeepLinkUri
import com.sonara.app.data.isYtmLinkUri
import com.sonara.app.data.parseJamDeepLink
import com.sonara.app.data.parseYtmLink
import com.sonara.app.data.YtmLinkResult
import com.sonara.app.ui.SonaraApp
import com.sonara.app.ui.showToast

class MainActivity : ComponentActivity() {
    private var pendingCrashReport: String? = null
    private var pendingHandlerMarker: String? = null
    private var contentStarted = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    private val mediaPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleJamDeepLink(intent)
        handleYtmLink(intent)
        pendingCrashReport = runCatching { CrashReportStore.readLatest(this) }.getOrNull()
        pendingHandlerMarker = runCatching { CrashReportStore.readHandlerMarker(this) }.getOrNull()

        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                mediaPermission.launch(Manifest.permission.READ_MEDIA_AUDIO)
            }
        } else if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            mediaPermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

        val report = pendingCrashReport
        if (report != null) {
            runCatching { showCrashReportDialog(report) }
                .onFailure { startContent() }
        } else {
            startContent()
        }
    }

    private fun handleJamDeepLink(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val raw = intent.dataString ?: return
        if (!isJamDeepLinkUri(raw)) return
        val code = parseJamDeepLink(raw)
        if (code != null) {
            (application as SonaraApplication).pendingJamCode.value = code
        } else {
            showToast(this, "That Jam link isn't valid.")
        }
    }

    private fun handleYtmLink(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val raw = intent.dataString ?: return
        if (!isYtmLinkUri(raw)) return
        when (val result = parseYtmLink(raw)) {
            is YtmLinkResult.Video -> {
                (application as SonaraApplication).pendingYtmVideoId.value = result.videoId
            }
            is YtmLinkResult.PlaylistOnly -> {
                showToast(this, "Playlist links aren't supported yet.")
            }
            YtmLinkResult.Invalid -> {
                showToast(this, "That YouTube Music link couldn't be opened.")
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleJamDeepLink(intent)
        handleYtmLink(intent)
    }

    private fun startContent() {
        if (contentStarted) return
        contentStarted = true
        enableEdgeToEdge()
        setContent {
            val app = application as SonaraApplication
            var crashReport = pendingCrashReport
            if (crashReport != null) {
                SonaraApp(app = app, crashReport = null) {}
            } else {
                SonaraApp(app = app, crashReport = null) {}
            }
        }
    }

    private fun showCrashReportDialog(report: String) {
        val statusLine = pendingHandlerMarker
            ?: "The handler is NOT installed — if the app crashes, the cause won't be recorded."
        val fullText = "$statusLine\n\n$report"
        val density = resources.displayMetrics.density
        val pad = (16 * density).toInt()
        val textView = TextView(this).apply {
            text = fullText
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setPadding(pad, pad, pad, pad)
            setTextIsSelectable(true)
        }
        val scrollView = ScrollView(this).apply { addView(textView) }
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Crash Report")
            .setView(scrollView)
            .setPositiveButton("Continue", null)
            .setNegativeButton("Delete") { _, _ ->
                runCatching { CrashReportStore.clearAll(applicationContext) }
                pendingCrashReport = null
            }
            .setNeutralButton("Copy Report", null)
            .setOnDismissListener {
                if (!isFinishing && !isDestroyed) startContent()
            }
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            runCatching {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(
                    ClipData.newPlainText("Crash Report", fullText),
                )
                showToast(this, "Report copied")
            }
        }
    }
}

@Composable
private fun LoadingSplash() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}
