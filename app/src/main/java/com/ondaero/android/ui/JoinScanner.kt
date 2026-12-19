// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.google.zxing.BarcodeFormat
import com.google.zxing.DecodeHintType
import com.journeyapps.barcodescanner.CameraPreview
import com.journeyapps.barcodescanner.CaptureActivity
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import com.journeyapps.barcodescanner.ScanOptions
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun joinScan(prompt: String): ScanOptions = object : ScanOptions() {
    // Reopening the app from its icon while the camera is active must not discard the scan.
    override fun createScanIntent(context: Context): Intent = super.createScanIntent(context).apply {
        removeFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
    }
}.setCaptureActivity(JoinScanner::class.java).setDesiredBarcodeFormats(ScanOptions.QR_CODE)
    .setPrompt(prompt).setBeepEnabled(false).setOrientationLocked(false)

/** The camera and decoder run only while CaptureActivity is in the foreground. */
@Suppress("DEPRECATION") // The scanner library exposes the platform's original Camera.Parameters.
class JoinScanner : CaptureActivity() {
    private lateinit var scanner: DecoratedBarcodeView
    private var factor = 2

    override fun initializeContent(): DecoratedBarcodeView =
        super.initializeContent().also { scanner = it }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        factor = savedInstanceState?.getInt("factor", 2) ?: 2
        scanner.cameraSettings.isContinuousFocusEnabled = true
        scanner.barcodeView.setMarginFraction(0.06)
        scanner.decoderFactory = DefaultDecoderFactory(
            listOf(BarcodeFormat.QR_CODE), mapOf(DecodeHintType.TRY_HARDER to true), null, 0,
        )
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
        scanner.statusView.apply {
            setBackgroundColor(0xb3000000.toInt())
            setPadding(dp(16), dp(10), dp(16), dp(10))
            gravity = Gravity.CENTER
            textSize = 16f
            layoutParams = FrameLayout.LayoutParams(-1, -2, Gravity.TOP)
            setOnApplyWindowInsetsListener { view, insets ->
                view.setPadding(dp(16), dp(10) + insets.systemWindowInsetTop, dp(16), dp(10))
                insets
            }
        }
        val controls = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            background = GradientDrawable().apply {
                cornerRadius = dp(32).toFloat()
                setColor(0xc0000000.toInt())
            }
            setPadding(dp(4), dp(4), dp(4), dp(4))
            visibility = View.INVISIBLE
        }
        val buttons = (1..3).map { level ->
            Button(this).apply {
                text = "$level×"
                textSize = 16f
                setPadding(0, 0, 0, 0)
                setOnClickListener { factor = level; updateZoom() }
                controls.addView(this, dp(52), dp(52))
            }
        }
        val position = if (landscape) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        scanner.addView(controls, FrameLayout.LayoutParams(-2, -2, position).apply {
            if (landscape) marginEnd = dp(36) else bottomMargin = dp(48)
        })
        fun showZoom(max: Int) {
            controls.visibility = if (max >= 2) View.VISIBLE else View.GONE
            buttons.forEachIndexed { index, button ->
                val selected = index + 1 == factor
                button.visibility = if (index < max) View.VISIBLE else View.GONE
                button.isSelected = selected
                button.setTextColor(if (selected) Color.BLACK else Color.WHITE)
                button.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (selected) Color.WHITE else Color.TRANSPARENT)
                }
            }
        }
        scanner.barcodeView.addStateListener(object : CameraPreview.StateListener {
            override fun previewStarted() { updateZoom() }
            override fun previewSized() = Unit
            override fun previewStopped() = Unit
            override fun cameraError(error: Exception) = Unit
            override fun cameraClosed() = Unit
        })
        onZoomChanged = ::showZoom
    }

    private var onZoomChanged: (Int) -> Unit = {}

    private fun updateZoom() {
        val requested = factor
        scanner.changeCameraParameters { params ->
            val ratios = if (params.isZoomSupported) params.zoomRatios.orEmpty() else emptyList()
            val max = ((ratios.maxOrNull() ?: 100) / 100).coerceIn(1, 3)
            val target = requested.coerceIn(1, max)
            ratios.indices.minByOrNull { abs(ratios[it] - target * 100) }?.let { params.zoom = it }
            runOnUiThread {
                if (!isDestroyed && factor == requested) {
                    factor = target
                    onZoomChanged(max)
                }
            }
            params
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("factor", factor)
        super.onSaveInstanceState(outState)
    }
}
