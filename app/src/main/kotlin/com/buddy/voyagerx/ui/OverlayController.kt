package com.buddy.voyagerx.ui

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import com.buddy.voyagerx.core.VoyagerRuntime
import com.buddy.voyagerx.util.dp
import java.lang.ref.WeakReference
import kotlin.math.abs

/**
 * 贴边悬浮层：在屏幕左/右边缘贴边显示一条纤细圆角竖线，轻点展开 GemDock 侧栏，
 * 上下拖动可调高度，拖到对侧松手自动吸附贴边。
 *
 * 不申请 SYSTEM_ALERT_WINDOW，直接挂在宿主 Activity 的 DecorView 上，
 * 只在当前宿主页面可见，不会出现在其他 App 中。
 */
object OverlayController {

    private const val TAG = "VoyagerX/UI"
    private const val TAG_UI = "voyagerx"

    private var hostRef: WeakReference<Activity>? = null
    private var rootRef: WeakReference<ViewGroup>? = null
    private var handleRef: WeakReference<View>? = null
    private var barRef: WeakReference<View>? = null
    private var panelRef: WeakReference<View>? = null
    private var scrimRef: WeakReference<View>? = null

    /** 跨 Activity 记住贴边方向与纵向位置 */
    private var dockedRight: Boolean = true
    private var savedTopMargin: Int = -1

    fun attach(activity: Activity?, rt: VoyagerRuntime) {
        if (activity == null || activity.isFinishing || activity.isDestroyed) return
        val decor = activity.window?.decorView as? ViewGroup ?: return
        decor.post {
            runCatching {
                if (activity.isFinishing || activity.isDestroyed) return@post
                val root = activity.window?.decorView as? ViewGroup ?: return@post

                // 已挂载在同一个 Activity 且仍在视图树中：只需置顶并刷新颜色即可
                val existing = handleRef?.get()
                if (hostRef?.get() === activity && existing != null && existing.parent === root) {
                    existing.bringToFront()
                    barRef?.get()?.background = edgeBarDrawable(activity, rt, dragging = false)
                    return@post
                }

                // 切换到新 Activity 时再清理旧挂载
                detachNow()

                hostRef = WeakReference(activity)
                rootRef = WeakReference(root)

                val touchW = activity.dp(24)
                val touchH = activity.dp(76)
                val dm = activity.resources.displayMetrics
                val topInset = statusBarHeight(root, activity)
                val bottomInset = navBarHeight(root, activity)

                val minTop = topInset + activity.dp(16)
                val maxTop = (dm.heightPixels - touchH - bottomInset - activity.dp(16)).coerceAtLeast(minTop)
                val defaultTop = ((dm.heightPixels - touchH) * 0.62f).toInt()

                val lp = FrameLayout.LayoutParams(touchW, touchH, Gravity.TOP or Gravity.START).apply {
                    leftMargin = if (dockedRight) (dm.widthPixels - touchW).coerceAtLeast(0) else 0
                    topMargin = (if (savedTopMargin >= 0) savedTopMargin else defaultTop).coerceIn(minTop, maxTop)
                }

                // 视觉上的贴边细线（5dp × 56dp），放在 24dp × 76dp 透明触摸容器内，兼顾美观与易点
                val bar = View(activity).apply {
                    background = edgeBarDrawable(activity, rt, dragging = false)
                }
                val barLp = FrameLayout.LayoutParams(
                    activity.dp(5),
                    activity.dp(56),
                    Gravity.CENTER_VERTICAL or (if (dockedRight) Gravity.END else Gravity.START)
                ).apply {
                    marginStart = if (dockedRight) 0 else activity.dp(2)
                    marginEnd = if (dockedRight) activity.dp(2) else 0
                }

                val container = FrameLayout(activity).apply {
                    tag = TAG_UI
                    contentDescription = "GemDock"
                    elevation = activity.dp(24).toFloat()
                    translationZ = activity.dp(24).toFloat()
                    addView(bar, barLp)
                    setOnClickListener { togglePanel(activity, rt) }
                    setOnTouchListener(Dragger(lp, bar, barLp, activity, rt, minTop, maxTop))
                }

                root.addView(container, lp)
                container.bringToFront()
                handleRef = WeakReference(container)
                barRef = WeakReference(bar)

                // 宿主 Compose 根节点有时在 onResume 后稍晚插入，延迟再置顶一次确保不被盖住
                decor.postDelayed({
                    val cur = handleRef?.get()
                    if (hostRef?.get() === activity && cur != null && cur.parent === root) {
                        cur.bringToFront()
                    }
                }, 350L)

                Log.i(TAG, "edge handle attached to ${activity.javaClass.name}")
            }.onFailure { Log.e(TAG, "attach failed", it) }
        }
    }

    /** 根据当前模型剩余额度刷新贴边条颜色（蓝=正常 / 橙=低余量 / 红=已用尽或限流） */
    fun refreshHandleStyle(activity: Activity?, rt: VoyagerRuntime) {
        if (activity == null) return
        runOnUi(activity) {
            if (hostRef?.get() === activity) {
                barRef?.get()?.background = edgeBarDrawable(activity, rt, dragging = false)
            }
        }
    }

    /** 仅当目标 Activity 正是当前挂载宿主时才移除，防止旧 Activity 的 onDestroy 误删新 Activity 的悬浮条 */
    fun detach(activity: Activity?) {
        if (activity == null) return
        runOnUi(activity) {
            if (hostRef?.get() === activity) {
                detachNow()
            }
        }
    }

    /** 同步移除（必须在主线程调用） */
    private fun detachNow() {
        runCatching {
            remove(panelRef)
            remove(scrimRef)
            remove(handleRef)
            panelRef = null
            scrimRef = null
            handleRef = null
            barRef = null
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
                elevation = activity.dp(25).toFloat()
                translationZ = activity.dp(25).toFloat()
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

            // 面板：跟随贴边方向从左侧或右侧展开，避开状态栏与导航栏
            val topInset = statusBarHeight(root, activity)
            val bottomInset = navBarHeight(root, activity)
            val panel = PanelView(activity, rt, topInset, bottomInset).apply {
                elevation = activity.dp(26).toFloat()
                translationZ = activity.dp(26).toFloat()
            }
            val screenW = activity.resources.displayMetrics.widthPixels
            val width = minOf(activity.dp(360), (screenW * 0.85f).toInt())
            val gravity = if (dockedRight) Gravity.END else Gravity.START
            root.addView(
                panel,
                FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT, gravity)
            )
            panelRef = WeakReference(panel)
        }.onFailure { Log.e(TAG, "show panel failed", it) }
    }

    private fun runOnUi(activity: Activity, block: () -> Unit) {
        if (activity.window == null) return
        activity.runOnUiThread(block)
    }

    private fun edgeBarDrawable(activity: Activity, rt: VoyagerRuntime, dragging: Boolean): GradientDrawable {
        val active = rt.quota?.activeModel()
        val baseRgb = when {
            active != null && (active.isRateLimited() || active.remaining() == 0) -> 0x00EF4444
            active != null && active.remaining() <= (active.limit * 0.2f).toInt().coerceAtLeast(1) -> 0x00F59E0B
            else -> 0x00337BD6
        }
        val alpha = if (dragging) 0xF0000000.toInt() else 0xCC000000.toInt()
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = activity.dp(4).toFloat()
            setColor(alpha or baseRgb)
            setStroke(activity.dp(1).coerceAtLeast(1), 0x80FFFFFF.toInt())
        }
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

    /** 拖动贴边条：使用系统 touchSlop 区分轻点与拖动，拖动时略微加粗，松手自动贴边成细线 */
    private class Dragger(
        private val lp: FrameLayout.LayoutParams,
        private val bar: View,
        private val barLp: FrameLayout.LayoutParams,
        private val activity: Activity,
        private val rt: VoyagerRuntime,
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
                        barLp.width = activity.dp(8)
                        barLp.height = activity.dp(64)
                        bar.layoutParams = barLp
                        bar.background = edgeBarDrawable(activity, rt, dragging = true)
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

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) {
                        if (e.actionMasked == MotionEvent.ACTION_UP) {
                            v.performClick()
                        }
                    } else {
                        val screenW = activity.resources.displayMetrics.widthPixels
                        val centerX = lp.leftMargin + v.width / 2
                        dockedRight = centerX >= screenW / 2
                        lp.leftMargin = if (dockedRight) (screenW - v.width).coerceAtLeast(0) else 0
                        v.layoutParams = lp

                        // 恢复纤细贴边线形态并对齐边缘
                        barLp.width = activity.dp(5)
                        barLp.height = activity.dp(56)
                        barLp.gravity = Gravity.CENTER_VERTICAL or (if (dockedRight) Gravity.END else Gravity.START)
                        barLp.marginStart = if (dockedRight) 0 else activity.dp(2)
                        barLp.marginEnd = if (dockedRight) activity.dp(2) else 0
                        bar.layoutParams = barLp
                        bar.background = edgeBarDrawable(activity, rt, dragging = false)

                        savedTopMargin = lp.topMargin
                    }
                    true
                }

                else -> false
            }
        }
    }
}
