package com.buddy.voyagerx.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.TextView
import com.buddy.voyagerx.core.VoyagerRuntime
import com.buddy.voyagerx.util.dp
import java.lang.ref.WeakReference
import kotlin.math.abs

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

    /** 跨 Activity 记住上次拖动后的悬浮球位置（-1 表示尚未设置） */
    private var savedLeftMargin = -1
    private var savedTopMargin = -1

    fun attach(activity: Activity?, rt: VoyagerRuntime) {
        if (activity == null || activity.isFinishing || activity.isDestroyed) return
        val decor = activity.window?.decorView as? ViewGroup ?: return
        decor.post {
            runCatching {
                if (activity.isFinishing || activity.isDestroyed) return@post
                if (hostRef?.get() === activity && bubbleRef?.get()?.parent != null) {
                    bubbleRef?.get()?.bringToFront()
                    return@post // 已挂载
                }
                detachNow()

                val root = activity.window?.decorView as? ViewGroup ?: return@post
                hostRef = WeakReference(activity)
                rootRef = WeakReference(root)

                val size = activity.dp(44)
                val dm = activity.resources.displayMetrics
                val edgeMargin = activity.dp(14)
                val topInset = statusBarHeight(root, activity)
                val bottomInset = navBarHeight(root, activity)

                val defaultLeft = dm.widthPixels - size - edgeMargin
                val defaultTop = dm.heightPixels - size - bottomInset - activity.dp(120)
                val maxLeft = (dm.widthPixels - size).coerceAtLeast(0)
                val minTop = topInset + activity.dp(8)
                val maxTop = (dm.heightPixels - size - bottomInset - activity.dp(8)).coerceAtLeast(minTop)

                val lp = FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.START).apply {
                    leftMargin = (if (savedLeftMargin >= 0) savedLeftMargin else defaultLeft).coerceIn(0, maxLeft)
                    topMargin = (if (savedTopMargin >= 0) savedTopMargin else defaultTop).coerceIn(minTop, maxTop)
                }

                val bubble = TextView(activity).apply {
                    text = "V"
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    gravity = Gravity.CENTER
                    tag = TAG_UI
                    contentDescription = "VoyagerX"
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0xE6337BD6.toInt())
                    }
                    elevation = activity.dp(12).toFloat()
                    translationZ = activity.dp(12).toFloat()
                    setOnClickListener { togglePanel(activity, rt) }
                    setOnTouchListener(Dragger(lp, activity, edgeMargin, minTop, maxTop))
                }

                root.addView(bubble, lp)
                bubble.bringToFront()
                bubbleRef = WeakReference(bubble)
                Log.i(TAG, "bubble attached to ${activity.javaClass.name}")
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

            // 面板（避开状态栏与导航栏，避免关闭按钮被状态栏/挖孔遮挡）
            val topInset = statusBarHeight(root, activity)
            val bottomInset = navBarHeight(root, activity)
            val panel = PanelView(activity, rt, topInset, bottomInset)
            val screenW = activity.resources.displayMetrics.widthPixels
            val width = minOf(activity.dp(360), (screenW * 0.85f).toInt())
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

    @Suppress("DEPRECATION")
    internal fun statusBarHeight(root: View, activity: Activity): Int {
        val insets = root.rootWindowInsets
        if (insets != null) {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top
            } else {
                insets.systemWindowInsetTop
            }
        }
        val resId = activity.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) activity.resources.getDimensionPixelSize(resId) else activity.dp(24)
    }

    @Suppress("DEPRECATION")
    internal fun navBarHeight(root: View, activity: Activity): Int {
        val insets = root.rootWindowInsets
        if (insets != null) {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            } else {
                insets.systemWindowInsetBottom
            }
        }
        val resId = activity.resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (resId > 0) activity.resources.getDimensionPixelSize(resId) else 0
    }

    /** 拖动小球：使用系统 touchSlop 区分点击与拖动，松手自动贴边并记住位置 */
    private class Dragger(
        private val lp: FrameLayout.LayoutParams,
        private val activity: Activity,
        private val edgeMargin: Int,
        private val minTop: Int,
        private val maxTop: Int
    ) : View.OnTouchListener {
        private val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop
        private var startRawX = 0f
        private var startRawY = 0f
        private var startLeft = 0
        private var startTop = 0
        private var dragging = false

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            return when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawX = e.rawX
                    startRawY = e.rawY
                    startLeft = lp.leftMargin
                    startTop = lp.topMargin
                    dragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val deltaX = e.rawX - startRawX
                    val deltaY = e.rawY - startRawY
                    if (!dragging && (abs(deltaX) > touchSlop || abs(deltaY) > touchSlop)) {
                        dragging = true
                    }
                    if (dragging) {
                        val dm = activity.resources.displayMetrics
                        val maxLeft = (dm.widthPixels - v.width).coerceAtLeast(0)
                        lp.leftMargin = (startLeft + deltaX).toInt().coerceIn(0, maxLeft)
                        lp.topMargin = (startTop + deltaY).toInt().coerceIn(minTop, maxTop)
                        v.layoutParams = lp
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!dragging) {
                        v.performClick()
                    } else {
                        // 松手后自动吸附到最近的左右边缘并记住位置
                        val screenW = activity.resources.displayMetrics.widthPixels
                        val centerX = lp.leftMargin + v.width / 2
                        val targetLeft = if (centerX < screenW / 2) {
                            edgeMargin
                        } else {
                            (screenW - v.width - edgeMargin).coerceAtLeast(0)
                        }
                        lp.leftMargin = targetLeft
                        v.layoutParams = lp
                        savedLeftMargin = lp.leftMargin
                        savedTopMargin = lp.topMargin
                    }
                    true
                }

                else -> false
            }
        }
    }
}
