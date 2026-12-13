package com.victorious.cam

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.victorious.cam.capture.CaptureEncoder
import com.victorious.cam.capture.CaptureMath
import com.victorious.cam.capture.CaptureOutputRouter
import com.victorious.cam.capture.LiveFeed
import com.victorious.cam.ui.screens.CaptureHandlerScreen
import com.victorious.cam.ui.theme.VictorCamTheme
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Appears as a camera app for IMAGE_CAPTURE / VIDEO_CAPTURE / STILL_IMAGE_CAMERA (stock Android, no root).
 * The user answers with their own media or, for stills, the current VictorCam feed frame.
 *
 * Stills are always written as JPEG (callers expect JPEG at EXTRA_OUTPUT), decoded with sampling and
 * EXIF rotation. Without EXTRA_OUTPUT the result is a FileProvider Uri VictorCam owns, so the caller's
 * read grant never depends on re-granting a picker Uri.
 */
class CaptureHandlerActivity : ComponentActivity() {

    private var plan by mutableStateOf(CaptureOutputRouter.plan(null, null))
    private var statusMessage by mutableStateOf("Pick user-owned media to return as the capture.")
    private var errorMessage by mutableStateOf<String?>(null)
    private var busy by mutableStateOf(false)
    private var liveFrameAvailable by mutableStateOf(false)

    private val pickMedia = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) {
            errorMessage = "No media selected"
            return@registerForActivityResult
        }
        deliverPicked(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        @Suppress("DEPRECATION")
        val extraOutput = intent?.getParcelableExtra<Uri>(MediaStore.EXTRA_OUTPUT)
        plan = CaptureOutputRouter.plan(intent?.action, extraOutput)
        liveFrameAvailable = !plan.isVideo && LiveFeed.registry.hasLiveFrame()
        lifecycleScope.launch(Dispatchers.IO) { pruneShareCache() }

        setContent {
            VictorCamTheme {
                CaptureHandlerScreen(
                    plan = plan,
                    statusMessage = statusMessage,
                    errorMessage = errorMessage,
                    busy = busy,
                    liveFrameAvailable = liveFrameAvailable,
                    onPickMedia = { pickMedia.launch(CaptureOutputRouter.acceptedMimeTypes(plan.isVideo)) },
                    onUseLiveFrame = { deliverLiveFrame() },
                    onCancel = {
                        setResult(Activity.RESULT_CANCELED)
                        finish()
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        liveFrameAvailable = !plan.isVideo && LiveFeed.registry.hasLiveFrame()
    }

    private fun deliverLiveFrame() {
        val frame = LiveFeed.registry.snapshot()
        if (frame == null) {
            liveFrameAvailable = false
            errorMessage = "No live VictorCam feed. Start a source in VictorCam first, or pick media."
            return
        }
        runDelivery { deliverStill(frame) }
    }

    private fun deliverPicked(source: Uri) {
        if (!CaptureOutputRouter.isAcceptableSource(source, plan.isVideo, contentResolver.getType(source))) {
            errorMessage = "Selected media does not match capture type (${if (plan.isVideo) "video" else "image"})"
            return
        }
        runDelivery {
            if (plan.isVideo) {
                deliverVideo(source)
            } else {
                val bmp = CaptureEncoder.decodeUpright(contentResolver, source)
                    ?: throw IllegalArgumentException("Could not decode the selected image")
                deliverStill(bmp)
            }
        }
    }

    /** Runs I/O off the main thread, then sets the result and finishes, or shows the error. */
    private fun runDelivery(work: suspend () -> Intent?) {
        if (busy) return
        busy = true
        errorMessage = null
        statusMessage = "Preparing capture..."
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { work() }
                setResult(Activity.RESULT_OK, result)
                finish()
            } catch (e: Exception) {
                errorMessage = e.message ?: "Capture failed"
                statusMessage = "Pick user-owned media to return as the capture."
            } finally {
                busy = false
            }
        }
    }

    private fun deliverStill(bitmap: Bitmap): Intent? {
        val target = plan.extraOutput
        if (plan.mode == CaptureOutputRouter.Mode.WRITE_TO_EXTRA_OUTPUT && target != null) {
            openTarget(target).use { out ->
                check(CaptureEncoder.writeJpeg(bitmap, out)) { "JPEG encode failed" }
            }
            return null
        }
        val file = newShareFile("jpg")
        file.outputStream().use { out -> check(CaptureEncoder.writeJpeg(bitmap, out)) { "JPEG encode failed" } }
        return resultIntent(file, "image/jpeg").apply {
            putExtra("data", CaptureEncoder.thumbnail(bitmap))
        }
    }

    private fun deliverVideo(source: Uri): Intent? {
        val target = plan.extraOutput
        if (plan.mode == CaptureOutputRouter.Mode.WRITE_TO_EXTRA_OUTPUT && target != null) {
            copyTo(source, openTarget(target))
            return null
        }
        val mime = contentResolver.getType(source)
        val file = newShareFile(CaptureMath.videoExtension(mime))
        copyTo(source, file.outputStream())
        return resultIntent(file, mime ?: "video/mp4")
    }

    /** "wt" truncates an existing target; some providers only accept "w". */
    private fun openTarget(target: Uri): OutputStream {
        val truncating = runCatching { contentResolver.openOutputStream(target, "wt") }.getOrNull()
        return truncating
            ?: contentResolver.openOutputStream(target, "w")
            ?: throw IllegalStateException("Could not open EXTRA_OUTPUT")
    }

    private fun copyTo(source: Uri, output: OutputStream) {
        output.use { out ->
            val input = contentResolver.openInputStream(source) ?: throw IllegalStateException("Cannot open source")
            input.use { it.copyTo(out) }
        }
    }

    private fun shareDir(): File = File(cacheDir, SHARE_DIR).apply { mkdirs() }

    private fun newShareFile(ext: String): File =
        File(shareDir(), "victorcam-${System.currentTimeMillis()}.${ext}")

    private fun resultIntent(file: File, mime: String): Intent {
        val uri = FileProvider.getUriForFile(this, "${packageName}.captures", file)
        return Intent().apply {
            setDataAndType(uri, mime)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun pruneShareCache() {
        val files = shareDir().listFiles().orEmpty().associate { it.name to it.lastModified() }
        CaptureMath.staleFiles(files, System.currentTimeMillis(), SHARE_MAX_AGE_MS)
            .forEach { File(shareDir(), it).delete() }
    }

    companion object {
        const val SHARE_DIR = "captures"
        const val SHARE_MAX_AGE_MS = 24L * 60 * 60 * 1000
    }
}
