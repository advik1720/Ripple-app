package com.advik.ripple

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import kotlin.math.abs

@Suppress("DEPRECATION")
class MainActivity : AppCompatActivity(), TextureView.SurfaceTextureListener {

    companion object {
        private const val REQUEST_STARTUP_PERMISSIONS = 201
    }

    private lateinit var rippleEyesView: RippleEyesView
    private lateinit var cameraPreview: TextureView

    private var camera: Camera? = null
    private var isSurfaceReady = false
    private var previousFrame: IntArray? = null

    private val handler = Handler(Looper.getMainLooper())
    private val analysisExecutor = Executors.newSingleThreadExecutor()

    private val trackRunnable = object : Runnable {
        override fun run() {
            if (isSurfaceReady && camera != null && hasCameraPermission()) {
                analyzeMotionForEyes()
            }
            handler.postDelayed(this, 140L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        enableImmersiveMode()

        rippleEyesView = findViewById(R.id.rippleEyesView)
        cameraPreview = findViewById(R.id.cameraPreview)
        cameraPreview.surfaceTextureListener = this

        requestMissingPermissionsIfNeeded()
    }

    private fun enableImmersiveMode() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestMissingPermissionsIfNeeded() {
        val needed = mutableListOf<String>()
        if (!hasCameraPermission()) {
            needed.add(Manifest.permission.CAMERA)
        }
        if (!hasAudioPermission()) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(
                this,
                needed.toTypedArray(),
                REQUEST_STARTUP_PERMISSIONS
            )
        } else if (isSurfaceReady) {
            openFrontCamera()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_STARTUP_PERMISSIONS && hasCameraPermission() && isSurfaceReady) {
            openFrontCamera()
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        isSurfaceReady = true
        if (hasCameraPermission()) {
            openFrontCamera()
        }
        handler.post(trackRunnable)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        isSurfaceReady = false
        releaseCamera()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}

    private fun openFrontCamera() {
        if (camera != null || !isSurfaceReady || !hasCameraPermission()) return
        try {
            val camCount = Camera.getNumberOfCameras()
            var frontId = -1
            val info = Camera.CameraInfo()
            for (i in 0 until camCount) {
                Camera.getCameraInfo(i, info)
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
                    frontId = i
                    break
                }
            }
            if (frontId == -1) return

            val cam = Camera.open(frontId)
            cam.setPreviewTexture(cameraPreview.surfaceTexture)
            cam.startPreview()
            camera = cam
        } catch (_: Exception) {
            releaseCamera()
        }
    }

    private fun analyzeMotionForEyes() {
        val sample: Bitmap? = try {
            cameraPreview.getBitmap(32, 24)
        } catch (_: Exception) {
            null
        } ?: return

        analysisExecutor.execute {
            val w = sample.width
            val h = sample.height
            val pixels = IntArray(w * h)
            sample.getPixels(pixels, 0, w, 0, 0, w, h)
            sample.recycle()

            val prev = previousFrame
            previousFrame = pixels
            if (prev == null || prev.size != pixels.size) return@execute

            var sumX = 0f
            var sumY = 0f
            var weightSum = 0f

            for (y in 0 until h) {
                for (x in 0 until w) {
                    val idx = y * w + x
                    val c1 = pixels[idx]
                    val c2 = prev[idx]
                    val diff = (
                        abs(Color.red(c1) - Color.red(c2)) +
                            abs(Color.green(c1) - Color.green(c2)) +
                            abs(Color.blue(c1) - Color.blue(c2))
                        ) / 3f
                    if (diff > 18f) {
                        val nx = 1f - (x.toFloat() / (w - 1).coerceAtLeast(1)) * 2f
                        val ny = ((y.toFloat() / (h - 1).coerceAtLeast(1)) * 2f) - 1f
                        sumX += nx * diff
                        sumY += ny * diff
                        weightSum += diff
                    }
                }
            }

            if (weightSum > 120f) {
                val targetX = sumX / weightSum
                val targetY = sumY / weightSum
                handler.post {
                    if (!isFinishing && !isDestroyed) {
                        rippleEyesView.setLookTarget(targetX, targetY)
                    }
                }
            }
        }
    }

    private fun releaseCamera() {
        try {
            camera?.stopPreview()
            camera?.release()
        } catch (_: Exception) {
        } finally {
            camera = null
            previousFrame = null
        }
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveMode()
        if (hasCameraPermission() && isSurfaceReady) {
            openFrontCamera()
        }
    }

    override fun onPause() {
        releaseCamera()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(trackRunnable)
        releaseCamera()
        analysisExecutor.shutdown()
        super.onDestroy()
    }
}
