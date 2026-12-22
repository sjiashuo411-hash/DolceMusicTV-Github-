package com.sjiashuo.dolcemusictv

import android.app.Activity
import android.content.Context
import android.graphics.Outline
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsController

/**
 * 按 1280x720 设计稿等比缩放:电视(1920x1080)、盒子、手机横屏都完整显示,不裁切。
 * ParticleMusic 大屏模式同理按屏幕比例排版。
 */
abstract class BaseActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        val dm = newBase.resources.displayMetrics
        val widthPx = maxOf(dm.widthPixels, dm.heightPixels)
        val heightPx = minOf(dm.widthPixels, dm.heightPixels)
        // 以宽 1280dp 为基准,同时保证高不超过 720dp
        val density = minOf(widthPx / 1280f, heightPx / 720f)
        val config = android.content.res.Configuration(newBase.resources.configuration)
        config.densityDpi = (density * 160).toInt().coerceAtLeast(80)
        config.fontScale = 1f
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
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
    }

    /** 封面圆角裁切 */
    protected fun roundCorners(view: View, radiusDp: Float) {
        val radius = radiusDp * resources.displayMetrics.density
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, radius)
            }
        }
        view.clipToOutline = true
    }
}
