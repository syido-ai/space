package com.syido_ai.com.ui.pages.ticket

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.annotation.RequiresApi

/** 独立无障碍悬浮窗，遮罩铺满屏幕，面板保留按钮安全区 */
@RequiresApi(34)
internal class TicketWindow(context: Context, private val view: View) {
    private val manager = checkNotNull(context.getSystemService(WindowManager::class.java))
    private val scrim = View(context)
    private val maxAlpha = context.getSystemService(InputManager::class.java)
        ?.maximumObscuringOpacityForTouch ?: 0.48f
    private val panelParams = params(WindowManager.LayoutParams.WRAP_CONTENT)
    private val scrimParams = params(WindowManager.LayoutParams.MATCH_PARENT).apply {
        // 全屏遮罩只负责绘制，不拦截下拉和导航手势
        flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        setFitInsetsTypes(0)
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        alpha = 0f
    }
    private var hidden = false

    private fun params(height: Int): WindowManager.LayoutParams {
        // 使用无障碍服务的窗口令牌，面板和遮罩属于同一层级
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM
            setFitInsetsTypes(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        }
    }

    fun show() {
        // 遮罩和面板独立，只有实际面板区域接收触摸
        manager.addView(scrim, scrimParams)
        try {
            manager.addView(view, panelParams)
        } catch (e: RuntimeException) {
            manager.removeViewImmediate(scrim)
            throw e
        }
    }

    fun update(modal: Boolean, color: Int, opacity: Float) {
        if (view.parent == null) return
        // 生日弹窗显示时才将前景窗口扩展到整个可用区域
        val height = if (modal) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT
        if (panelParams.height != height) {
            panelParams.height = height
            manager.updateViewLayout(view, panelParams)
        }
        scrim.setBackgroundColor(color)
        val alpha = opacity.coerceIn(0f, maxAlpha)
        if (scrimParams.alpha != alpha) {
            scrimParams.alpha = alpha
            manager.updateViewLayout(scrim, scrimParams)
        }
    }

    fun hide(value: Boolean) {
        if (hidden == value) return
        hidden = value
        val visibility = if (value) View.INVISIBLE else View.VISIBLE
        view.visibility = visibility
        scrim.visibility = visibility
    }

    fun release() {
        if (view.parent != null) manager.removeViewImmediate(view)
        if (scrim.parent != null) manager.removeViewImmediate(scrim)
    }
}
