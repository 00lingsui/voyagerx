package com.buddy.voyagerx.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.buddy.voyagerx.core.VoyagerRuntime
import com.buddy.voyagerx.util.dp
import java.lang.ref.WeakReference

/**
 * 悬浮层：把一个可拖动的小球与一个侧滑面板挂到宿主 Activity 的 DecorView 上。
 *
 * 不申请 SYSTEM_ALERT_WINDOW，直接挂在 Activity 内容树里，因此不需要任何特殊权限，
 * 也不会在 Gemini 之外的地方出现。
 */
object OverlayController {

    private const val TAG = "VoyagerX/UI"
    private const val TAG_UI = "voyagerx"

    private var hostRef: WeakReference<Activity>? = null
    private var rootRef: WeakReference<ViewGroup>? = null
    private var bubbleRef: WeakReference<View>? = null
    private var panelRef: WeakReference<View>? = null
    private var scrimRef: WeakReference<View>? = null

    fun attach(activity: Activity?, rt: VoyagerRuntime) {
        if (activity == null) return
        runOnUi(activity) {
            runCatching {
                if (hostRef?.get() === activity && bubbleRef?.get() != null) {
                    return@runOnUi // 已挂载
                }
                detachNow()

                val root = activity.window.decorView as ViewGroup
                hostRef = WeakReference(activity)
                rootRef = WeakReference(root)

                val size = activity.dp(44)
                val dm = activity.resources.displayMetrics
                val lp = FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.START).apply {
                    leftMargin = dm.widthPixels - size - activity.dp(14)
                    topMargin = dm.heightPixels - size - activity.dp(130)
                }

                val bubble = TextView(activity).apply {
                    text = "V"
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    gravity = Gravity.CENTER
                    tag = TAG_UI
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0xE6337BD6.toInt())
                    }
                    elevation = activity.dp(6).toFloat()
                    setOnClickListener { togglePanel(activity, rt) }
                    setOnTouchListener(Dragger(lp, activity))
                }

                root.addView(bubble, lp)
                bubbleRef = WeakReference(bubble)
            }.onFailure { Log.e(TAG, "attach failed", it) }
        }
    }

    fun detach(activity: Activity?) {
        if (activity == null) return
        runOnUi(activity) { detachNow() }
    }

    /** 同步移除（必须在主线程调用） */
    private fun detachNow() {
        runCatching {
            remove(panelRef)
            remove(scrimRef)
            remove(bubbleRef)
            panelRef = null
            scrimRef = null
            bubbleRef = null
            rootRef = null
            hostRef = null
        }.onFailure { Log.e(TAG, "detach failed", it) }
    }

    /** 关闭侧栏（面板 + 遮罩一起移除，否则遮罩会残留并挡住触摸） */
    fun closePanel() {
        remove(panelRef)
        remove(scrimRef)
        panelRef = null
        scrimRef = null
    }

    private fun remove(ref: WeakReference<View>?) {
        val view = ref?.get() ?: return
        (view.parent as? ViewGroup)?.removeView(view)
    }

    private fun togglePanel(activity: Activity, rt: VoyagerRuntime) {
        if (panelRef?.get() != null) {
            closePanel()
        } else {
            showPanel(activity, rt)
        }
    }

    private fun showPanel(activity: Activity, rt: VoyagerRuntime) {
        val root = rootRef?.get() ?: return
        runCatching {
            // 遮罩
            val scrim = View(activity).apply {
                tag = TAG_UI
                setBackgroundColor(0x66000000)
                setOnClickListener { closePanel() }
            }
            root.addView(
                scrim,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            scrimRef = WeakReference(scrim)

            // 面板
            val panel = PanelView(activity, rt)
            val screenW = activity.resources.displayMetrics.widthPixels
            val width = minOf(activity.dp(360), (screenW * 0.82f).toInt())
            root.addView(
                panel,
                FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)
            )
            panelRef = WeakReference(panel)
        }.onFailure { Log.e(TAG, "show panel failed", it) }
    }

    private fun runOnUi(activity: Activity, block: () -> Unit) {
        if (activity.window == null) return
        activity.runOnUiThread(block)
    }

    /** 拖动小球 */
    private class Dragger(
        private val lp: FrameLayout.LayoutParams,
        private val activity: Activity
    ) : View.OnTouchListener {
        private var dx = 0f
        private var dy = 0f
        private var moved = false

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            return when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dx = e.rawX - lp.leftMargin
                    dy = e.rawY - lp.topMargin
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    moved = true
                    val dm = activity.resources.displayMetrics
                    lp.leftMargin = (e.rawX - dx).toInt().coerceIn(0, (dm.widthPixels - v.width).coerceAtLeast(0))
                    lp.topMargin = (e.rawY - dy).toInt().coerceIn(0, (dm.heightPixels - v.height).coerceAtLeast(0))
                    v.layoutParams = lp
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!moved) v.performClick()
                    true
                }

                else -> false
            }
        }
    }
}
