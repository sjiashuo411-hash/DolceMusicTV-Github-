package com.sjiashuo.dolcemusictv

import android.app.Activity
import android.graphics.Outline
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsController
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * 按 1280x720 设计稿等比缩放:电视(1920x1080)、盒子、手机横屏都完整显示,不裁切。
 * 在 setContentView 之前调整 displayMetrics,布局按缩放后的 dp 排版。
 */
abstract class BaseActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        installCrashLogger()
        applyDesignDensity()
        super.onCreate(savedInstanceState)
        hideSystemBars()
    }

    private fun applyDesignDensity() {
        try {
            val dm = resources.displayMetrics
            val widthPx = maxOf(dm.widthPixels, dm.heightPixels).toFloat()
            val heightPx = minOf(dm.widthPixels, dm.heightPixels).toFloat()
            val density = minOf(widthPx / 1280f, heightPx / 720f)
            if (density > 0f) {
                dm.density = density
                dm.scaledDensity = density
                dm.densityDpi = (density * 160).toInt().coerceAtLeast(80)
            }
        } catch (e: Exception) { /* 缩放失败就用系统密度,不影响打开 */ }
    }

    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val sw = StringWriter()
                error.printStackTrace(PrintWriter(sw))
                val dir = getExternalFilesDir(null) ?: filesDir
                File(dir, "crash.txt").writeText(sw.toString())
            } catch (e: Exception) { }
            previous?.uncaughtException(thread, error)
        }
    }

    /** 上次崩溃日志(读完即删),没有返回 null */
    protected fun consumeCrashLog(): String? {
        return try {
            val dir = getExternalFilesDir(null) ?: filesDir
            val f = File(dir, "crash.txt")
            if (!f.exists()) null else {
                val text = f.readText()
                f.delete()
                text
            }
        } catch (e: Exception) { null }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                window.insetsController?.let {
                    it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    it.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility =
                    View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            }
        } catch (e: Exception) { }
    }

    /** 封面圆角裁切 */
    protected fun roundCorners(view: View, radiusDp: Float) {
        try {
            val radius = radiusDp * resources.displayMetrics.density
            view.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, outline: Outline) {
                    outline.setRoundRect(0, 0, v.width, v.height, radius)
                }
            }
            view.clipToOutline = true
        } catch (e: Exception) { }
    }
}
