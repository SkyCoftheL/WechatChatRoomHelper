package io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.ChatRoomViewFactory
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe.SwipeMenuReflectionUtils
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe.SwipeMenuReflectionUtils.loadClass
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe.SwipeMenuReflectionUtils.resolveColor
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe.SwipeMenuReflectionUtils.resolveDimenPx
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe.SwipeMenuReflectionUtils.resolveString
import io.github.skycofthel.wechat_group_helper.wechat.plugins.HookTrace
import io.github.skycofthel.wechat_group_helper.wechat.plugins.RuntimeInfo
import io.github.skycofthel.wechat_group_helper.wechat.manager.DrawableMaker
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Modifier
import java.util.IdentityHashMap

/**
 * Play 版群助手二级页条目的官方左滑菜单实现。
 *
 * 使用 Play 版官方左侧菜单容器：
 *   yk5.a / yk5.c / yk5.v / yk5.p
 * 资源、文案、图标规则对齐 Play 版 unreadmode.f0：
 *   未读 -> tm1 + icons_outlined_unread
 *   已读 -> tm2 + check_mark_filled
 * 动作交给 Play 版官方 r0.onMMMenuItemSelected（id=1/2），保持与官方会话存储一致。
 *
 * Play 版 yk5.p 在滑动开始后会调用 requestDisallowInterceptTouchEvent(true)，
 * 因此不能用 RecyclerView.OnItemTouchListener 监听阈值；改由 PlayChatRoomActivityHook
 * 的自定义 RecyclerView.dispatchTouchEvent() 旁路调用 beforeChildDispatch / afterChildDispatch。
 */
class PlayGroupAssistantSwipeMenu(private val context: Context) : GroupAssistantSwipeMenu {

    private val menuId = View.generateViewId()
    private val menuIconId: Int
    private val menuWidthPx: Int
    private val textSizePx: Int
    private val fallbackItemHeightPx: Int
    private val menuBackgroundColor: Int
    private val unreadTitle: String
    private val readTitle: String
    private val unreadIcon: Drawable?
    private val readIcon: Drawable?
    private val menuClass: Class<*>
    private val menuItemClass: Class<*>
    private val menuViewClass: Class<*>
    private val swipeLayoutClass: Class<*>

    /** 左滑手势、关菜单动画以及 pending 动作全部结束时回调，用于补做被延迟的列表刷新。 */
    var onSwipeIdle: (() -> Unit)? = null

    private val scaledPagingTouchSlop: Float by lazy {
        ViewConfiguration.get(context).scaledPagingTouchSlop.toFloat()
    }

    private var touchActive = false
    private var downView: View? = null
    private var downX = 0f
    private var downY = 0f
    /** 本次触摸已满足官方 yk5.p 横向接管条件，后续 MOVE 由 yk5.p 接管。 */
    private var horizontalGestureActive = false
    private var activeContainer: View? = null
    private var activeData: SwipeBindData? = null
    private var thresholdTriggered = false

    /**
     * 对齐官方 f0.f228517o：按 talker 保存 pending 已读/未读动作。
     * 同一条目快速重复拉动时覆盖同一 key，最终只提交最后一次决定。
     */
    private val pendingActions = LinkedHashMap<String, PendingSwipeAction>()

    /** 每个条目独立的关菜单动画观察器，对应官方 yk5.p 自己的 D/B 动画器。 */
    private val animationWatchers = IdentityHashMap<View, AnimationWatcher>()

    init {
        menuIconId = SwipeMenuReflectionUtils.resolveId(context, "id", "saz")
        menuWidthPx = resolveDimenPx(context, "f3").takeIf { it > 0 } ?: dp(80f)
        val textDimenId = SwipeMenuReflectionUtils.resolveId(context, "dimen", "vv")
        textSizePx = SwipeMenuReflectionUtils.callOfficialDimenPx(context, "fg5.a", textDimenId)
                ?: resolveDimenPx(context, "vv").takeIf { it > 0 }
                ?: dp(12f)
        fallbackItemHeightPx = resolveDimenPx(context, "qm").takeIf { it > 0 } ?: dp(72f)
        menuBackgroundColor = resolveColor(context, 0xFF1485EE.toInt(), "Indigo_100")
        unreadTitle = resolveString(context, "标为已读", "tm1")
        readTitle = resolveString(context, "标为未读", "tm2")
        unreadIcon = SwipeMenuReflectionUtils.loadOfficialDrawable(
                context, "raw" to "icons_outlined_unread", "drawable" to "icons_outlined_unread")
        readIcon = SwipeMenuReflectionUtils.loadOfficialDrawable(
                context, "raw" to "check_mark_filled", "drawable" to "check_mark_filled")
        menuClass = loadClass("yk5.a")
        menuItemClass = loadClass("yk5.c")
        menuViewClass = loadClass("yk5.v")
        swipeLayoutClass = loadClass("yk5.p")
    }

    override fun wrapItemView(contentView: View): View {
        val originalHeight = contentView.layoutParams?.height?.takeIf { it > 0 } ?: fallbackItemHeightPx
        return try {
            val menu = SwipeMenuReflectionUtils.findConstructor(menuClass, Context::class.java)
                    ?.newInstance(context)
                    ?: throw IllegalStateException("yk5.a constructor not found")
            val config = SwipeMenuReflectionUtils.findConstructor(menuItemClass, Context::class.java)
                    ?.newInstance(context)
                    ?: throw IllegalStateException("yk5.c constructor not found")
            configureMenuItem(config)
            val menuList = getMenuList(menu)
            menuList.add(config)
            val menuView = SwipeMenuReflectionUtils.findConstructor(menuViewClass, menuClass)
                    ?.newInstance(menu)
                    ?: throw IllegalStateException("yk5.v constructor not found")
            invokeMenuTotalWidth(menuView, menuWidthPx)
            val swipeLayout = findSwipeLayoutConstructor()?.newInstance(
                    contentView, menuView, Integer.valueOf(originalHeight), null, null) as? View
                    ?: throw IllegalStateException("yk5.p constructor not found")
            invokeBooleanMethod(swipeLayout, "setAutoCloseMode", true)
            invokeMenuTotalWidth(menuView, menuWidthPx)
            // yk5.p 构造器会把 contentView 的 LayoutParams 重置为 LinearLayout.LayoutParams(-1, -2)。
            // 外层 p 的行高已经固定为 originalHeight，这里恢复 contentView 填满外层高度，避免行高被压成-wrap_content。
            try {
                contentView.layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            } catch (_: Throwable) {
            }
            swipeLayout.layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, originalHeight)
            HookTrace.debug {
                "PlayGroupAssistantSwipeMenu wrapItemView ok container=${swipeLayout.javaClass.name} " +
                        "height=$originalHeight contentLp=${contentView.layoutParams?.javaClass?.simpleName}"
            }
            swipeLayout
        } catch (t: Throwable) {
            HookTrace.error("PlayGroupAssistantSwipeMenu wrapItemView failed: ${HookTrace.describeThrowable(t)}")
            contentView
        }
    }

    override fun bind(
            container: View,
            model: ChatInfoModel,
            position: Int,
            onSwipeAction: (ChatInfoModel, Boolean) -> Unit
    ) {
        if (container.javaClass.name != swipeLayoutClass.name) {
            HookTrace.debug { "PlayGroupAssistantSwipeMenu bind skip container=${container.javaClass.name}" }
            return
        }
        // Adapter 在调用 bind() 前已按最新模型重设未读红点/红圈数字的背景和文字，
        // 这里只需恢复可能被上一次阈值预览改成 INVISIBLE 的 visibility。
        resetUnreadPreviewVisibility(container)
        val data = SwipeBindData(model, position, onSwipeAction)
        container.tag = data
        try {
            invokeIntMethod(container, "setPosition", position)
            invokeBooleanMethod(container, "setSwipeEnable", true)
            cancelSwipeAnimations(container)
            getContentView(container)?.translationX = 0f
            // Play 版 yk5.p.c(int) 同时平移 contentView 和 menuView，回收/刷新时两个都要复位。
            getMenuView(container)?.translationX = 0f
        } catch (_: Throwable) {
        }
        val liveUnread = queryUnread(model)
        val modelUnread = model.unReadCount > 0
        val unread = liveUnread ?: modelUnread
        applyMenuState(container, unread)
        HookTrace.debug {
            "PlayGroupAssistantSwipeMenu bind container=${container.javaClass.name} pos=$position " +
                    "contentTx=${getContentView(container)?.translationX} menuTx=${getMenuView(container)?.translationX} " +
                    "modelUnread=$modelUnread modelCount=${model.unReadCount} liveUnread=$liveUnread appliedUnread=$unread"
        }
    }

    override fun attachToRecyclerView(recyclerView: RecyclerView) {
        // Play 版由 PlayChatRoomActivityHook 的自定义 RecyclerView.dispatchTouchEvent() 旁路观察触摸，
        // 不注册 OnItemTouchListener，避免被 yk5.p 的 requestDisallowInterceptTouchEvent(true) 截断。
        HookTrace.debug {
            "PlayGroupAssistantSwipeMenu attachToRecyclerView rv=${recyclerView.javaClass.name} (dispatchTouchEvent observer)"
        }
    }

    /**
     * 由 PlayChatRoomActivityHook 的自定义 RecyclerView 在 super.dispatchTouchEvent() 之前调用。
     * 这里只旁路维护与官方 yk5.p 相同的触摸阶段：
     * - DOWN 只重置本轮手势锁，不处理上一次动画的 pending（官方 D 也不会因 DOWN 取消）；
     * - MOVE 满足官方横向接管条件后标记 horizontalGestureActive，此时官方 onInterceptTouchEvent
     *   会取消旧 D/B 动画并从 0 重新计算位移；
     * - UP / CANCEL 只保证该条目有动画观察器，真正动作仍等关菜单动画结束后按 talker 提交。
     */
    fun beforeChildDispatch(rv: RecyclerView, ev: MotionEvent) {
        try {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touchActive = true
                    horizontalGestureActive = false
                    downX = ev.x
                    downY = ev.y
                    val child = rv.findChildViewUnder(ev.x, ev.y)
                    downView = child
                    activeContainer = null
                    activeData = null
                    thresholdTriggered = false
                    HookTrace.debug {
                        "PlaySwipe touch DOWN child=${child?.javaClass?.name} " +
                                "tag=${child?.tag?.javaClass?.name} x=${ev.x} y=${ev.y}"
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!horizontalGestureActive) {
                        val dx = ev.x - downX
                        val dy = ev.y - downY
                        if (Math.abs(dx) > scaledPagingTouchSlop &&
                                Math.abs(dx) > Math.abs(dy) * OFFICIAL_INTERCEPT_DY_FACTOR) {
                            horizontalGestureActive = true
                            HookTrace.debug {
                                "PlaySwipe touch horizontal intercept start dx=$dx dy=$dy " +
                                        "child=${downView?.javaClass?.name}"
                            }
                        }
                    }
                }
                MotionEvent.ACTION_UP -> handleGestureUp()
                MotionEvent.ACTION_CANCEL -> handleGestureCancel()
            }
        } catch (t: Throwable) {
            HookTrace.error("PlayGroupAssistantSwipeMenu beforeChildDispatch failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 由 PlayChatRoomActivityHook 的自定义 RecyclerView 在 super.dispatchTouchEvent() 之后调用。
     * 此时 yk5.p 的 onTouchEvent(ACTION_MOVE) 已更新 contentView/menuView 的 translationX，
     * 可以直接判断官方 0.8 阈值。
     */
    fun afterChildDispatch(ev: MotionEvent) {
        try {
            if (ev.actionMasked != MotionEvent.ACTION_MOVE) return
            // 只有满足官方 yk5.p 横向接管条件的 MOVE 才驱动 c(int) 滑动与阈值；
            // 竖向滚动时 yk5.p 不接收 MOVE，不能拿旧关闭动画的 translationX 误判阈值。
            if (!horizontalGestureActive) return
            val container = downView ?: return
            if (container.javaClass.name != swipeLayoutClass.name) return
            val data = container.tag as? SwipeBindData ?: return
            if (!thresholdTriggered) {
                checkThreshold(container, data, fromTouch = true)
            }
            val watcher = animationWatchers[container]
            val tx = getContentView(container)?.translationX ?: 0f
            // 新横向手势接管时官方会 D.c() 取消旧关闭动画并 c(0) 把位移拉回 0；
            // 手指还在屏上，不能把这次回到 0 误判成旧关闭动画结束并提前提交 pending。
            if (watcher != null && tx >= -1f) {
                watcher.hasSeenLeft = false
            }
            HookTrace.debug {
                "PlaySwipe touch MOVE contentTx=$tx " +
                        "menuTx=${getMenuView(container)?.translationX} total=${getTotalMenuWidth(container)} " +
                        "ratio=${getThresholdRatio(container)} triggered=$thresholdTriggered " +
                        "horizontal=$horizontalGestureActive pending=${pendingActions.size}"
            }
        } catch (t: Throwable) {
            HookTrace.error("PlayGroupAssistantSwipeMenu afterChildDispatch failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun handleGestureUp() {
        val container = activeContainer ?: downView
        val data = activeData ?: (container?.tag as? SwipeBindData)
        if (container != null && data != null && container.javaClass.name == swipeLayoutClass.name) {
            val talker = data.model.field_username.toString()
            val translationX = getContentView(container)?.translationX ?: 0f
            val hasPending = pendingActions.containsKey(talker)
            if (thresholdTriggered || hasPending || translationX < -0.5f) {
                val watcher = ensureAnimationWatcher(container)
                if (horizontalGestureActive) {
                    // 官方新横向手势会取消旧 D 并从 0 重算；抬手后由本轮自动展开/关闭动画重新走到关闭，
                    // 只有再次真正回到 0 才执行 pending。
                    watcher.hasSeenLeft = translationX < -1f
                    watcher.startedAt = SystemClock.uptimeMillis()
                }
            }
            HookTrace.debug {
                "PlaySwipe touch UP thresholdTriggered=$thresholdTriggered pending=$hasPending " +
                        "contentTx=$translationX total=${getTotalMenuWidth(container)} " +
                        "ratio=${getThresholdRatio(container)} watchClose=${PLAY_MENU_CLOSE_DURATION_MS}ms"
            }
        } else {
            HookTrace.debug {
                "PlaySwipe touch UP no threshold container=${container?.javaClass?.name} triggered=$thresholdTriggered"
            }
        }
        touchActive = false
        horizontalGestureActive = false
        resetGesture()
        maybeNotifySwipeIdle()
    }

    private fun handleGestureCancel() {
        val container = activeContainer ?: downView
        val data = activeData ?: (container?.tag as? SwipeBindData)
        val talker = data?.model?.field_username?.toString()
        val hasPending = talker != null && pendingActions.containsKey(talker)
        if (container != null && data != null && container.javaClass.name == swipeLayoutClass.name) {
            val translationX = getContentView(container)?.translationX ?: 0f
            if (hasPending || thresholdTriggered || translationX < -0.5f) {
                val watcher = ensureAnimationWatcher(container)
                if (horizontalGestureActive) {
                    watcher.hasSeenLeft = translationX < -1f
                    watcher.startedAt = SystemClock.uptimeMillis()
                }
            }
            if (!hasPending) {
                restoreUnreadPreview(container, data)
            }
        } else if (!hasPending) {
            restoreUnreadPreview(container, data)
        }
        HookTrace.debug {
            "PlaySwipe touch CANCEL pending=$hasPending tx=${container?.let { getContentView(it)?.translationX }}"
        }
        touchActive = false
        horizontalGestureActive = false
        resetGesture()
        maybeNotifySwipeIdle()
    }

    private fun checkThreshold(container: View, data: SwipeBindData, fromTouch: Boolean): Boolean {
        try {
            if (!isThresholdReached(container)) return false

            val talker = data.model.field_username.toString()
            val unread = queryUnread(data.model) ?: (data.model.unReadCount > 0)
            data.pendingMarkAsRead = unread
            // 对齐官方 f0.f228517o：同 talker 覆盖，只保留最后一次手势决定的动作。
            pendingActions[talker] = PendingSwipeAction(talker, data, unread)
            if (fromTouch) {
                thresholdTriggered = true
                activeContainer = container
                activeData = data
            }
            val watcher = ensureAnimationWatcher(container)
            watcher.thresholdChecked = true
            // 对齐 Play 官方 yk5.p.c(int) 的阈值分支：
            // 只做图标切换动画，不修改菜单文案；文案保持当前动作名，
            // 动作完成并刷新数据后再由 bind/applyMenuState 更新为新的动作文案。
            animateMenuIconSwitch(container, if (unread) readIcon else unreadIcon)
            applyUnreadPreview(container, unread, data)
            HookTrace.debug {
                "PlaySwipe threshold reached username=${data.model.field_username} position=${data.position} " +
                        "unread=$unread fromTouch=$fromTouch contentTx=${getContentView(container)?.translationX} " +
                        "total=${getTotalMenuWidth(container)} ratio=${getThresholdRatio(container)} " +
                        "pending=${pendingActions.size}"
            }
            return true
        } catch (t: Throwable) {
            if (fromTouch) {
                thresholdTriggered = false
                activeContainer = null
                activeData = null
            }
            HookTrace.error("PlayGroupAssistantSwipeMenu threshold failed: ${HookTrace.describeThrowable(t)}")
            return false
        }
    }

    private fun isThresholdReached(container: View): Boolean {
        val contentView = getContentView(container) ?: return false
        val translationX = contentView.translationX
        if (translationX >= 0f) return false
        val totalWidth = getTotalMenuWidth(container)
        if (totalWidth <= 0) return false
        val ratio = getThresholdRatio(container)
        return -translationX + 1f >= totalWidth * ratio
    }

    /**
     * 手指按住、任意条目关菜单动画尚未结束，或还有 pending 动作未提交时返回 true。
     * 竖屏滚动锁定完全交给官方 yk5.p 自己的 onInterceptTouchEvent + requestDisallowInterceptTouchEvent，
     * 这里只用于让延迟刷新避开整段手势与动画，避免 notifyDataSetChanged 重绑条目打断官方触摸流。
     */
    fun isSwipeBusy(): Boolean {
        return touchActive || downView != null || thresholdTriggered ||
                animationWatchers.isNotEmpty() || pendingActions.isNotEmpty()
    }

    private fun notifySwipeIdle() {
        try {
            onSwipeIdle?.invoke()
        } catch (t: Throwable) {
            HookTrace.error("PlayGroupAssistantSwipeMenu notifySwipeIdle failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun maybeNotifySwipeIdle() {
        if (!isSwipeBusy()) notifySwipeIdle()
    }

    /**
     * 对齐官方 yk5.p 的动画状态机：每个条目自己的关闭/展开动画单独观察，
     * 手指还在该条目上做横向手势时，不把官方 c(0) 触发的 translationX=0 当成关闭动画结束。
     */
    private fun ensureAnimationWatcher(container: View): AnimationWatcher {
        val existing = animationWatchers[container]
        if (existing != null) return existing
        val watcher = AnimationWatcher(container)
        val token = ++watcher.token
        watcher.startedAt = SystemClock.uptimeMillis()
        val initialTx = getContentView(container)?.translationX ?: 0f
        if (initialTx < -1f) watcher.hasSeenLeft = true
        val talker = currentTalker(container)
        val hasPending = talker != null && pendingActions.containsKey(talker)
        watcher.thresholdChecked = thresholdTriggered || hasPending
        lateinit var runnable: Runnable
        runnable = Runnable {
            if (watcher.token != token || animationWatchers[container] !== watcher) return@Runnable
            try {
                watcherTick(container, watcher, runnable)
            } catch (t: Throwable) {
                HookTrace.error("PlayGroupAssistantSwipeMenu watcher failed: ${HookTrace.describeThrowable(t)}")
                removeAnimationWatcher(container, watcher)
                maybeNotifySwipeIdle()
            }
        }
        watcher.runnable = runnable
        animationWatchers[container] = watcher
        container.postOnAnimation(runnable)
        HookTrace.debug {
            "PlaySwipe watcher start tx=$initialTx talker=$talker pending=$hasPending horizontal=$horizontalGestureActive"
        }
        return watcher
    }

    private fun watcherTick(container: View, watcher: AnimationWatcher, runnable: Runnable) {
        val contentView = getContentView(container)
        val translationX = contentView?.translationX ?: 0f
        val now = SystemClock.uptimeMillis()
        val elapsed = now - watcher.startedAt
        if (container.parent == null || contentView == null) {
            val talker = currentTalker(container)
            HookTrace.debug {
                "PlaySwipe watcher detached talker=$talker elapsed=$elapsed tx=$translationX"
            }
            if (talker != null) {
                commitPendingForTalker(talker, "postUpAnimation_detached")
            }
            removeAnimationWatcher(container, watcher)
            maybeNotifySwipeIdle()
            return
        }

        val data = container.tag as? SwipeBindData
        val talker = data?.model?.field_username?.toString() ?: currentTalker(container)
        if (translationX < -1f) {
            watcher.hasSeenLeft = true
        }

        // 抬手后 yk5.p 自动展开动画的 c(int) 也可能越过 0.8 阈值，需要补记 pending。
        if (!watcher.thresholdChecked && data != null && talker != null &&
                !pendingActions.containsKey(talker) && isThresholdReached(container)) {
            HookTrace.debug {
                "PlaySwipe watcher animation threshold reached tx=$translationX " +
                        "total=${getTotalMenuWidth(container)} ratio=${getThresholdRatio(container)} elapsed=$elapsed"
            }
            if (checkThreshold(container, data, fromTouch = false)) {
                watcher.thresholdChecked = true
            }
        }

        val gestureBlockingClose = horizontalGestureActive && downView === container
        if (!gestureBlockingClose && translationX >= -1f) {
            val hasPending = talker != null && pendingActions.containsKey(talker)
            if (watcher.hasSeenLeft) {
                if (talker != null) {
                    commitPendingForTalker(talker, "postUpAnimation_closeEnd")
                }
                HookTrace.debug {
                    "PlaySwipe watcher closeEnd talker=$talker tx=$translationX elapsed=$elapsed"
                }
                removeAnimationWatcher(container, watcher)
                maybeNotifySwipeIdle()
                return
            }
            if (hasPending && elapsed >= CLOSE_FROM_ZERO_MS) {
                if (talker != null) {
                    commitPendingForTalker(talker, "postUpAnimation_closeEndFromZero")
                }
                HookTrace.debug {
                    "PlaySwipe watcher closeEndFromZero talker=$talker tx=$translationX elapsed=$elapsed"
                }
                removeAnimationWatcher(container, watcher)
                maybeNotifySwipeIdle()
                return
            }
            if (!hasPending && elapsed > 80L) {
                HookTrace.debug {
                    "PlaySwipe watcher end no pending tx=$translationX elapsed=$elapsed"
                }
                removeAnimationWatcher(container, watcher)
                maybeNotifySwipeIdle()
                return
            }
        }

        if (!gestureBlockingClose && elapsed >= POST_UP_WATCH_MAX_MS) {
            if (talker != null) {
                commitPendingForTalker(talker, "postUpAnimation_timeout")
            }
            HookTrace.debug {
                "PlaySwipe watcher timeout talker=$talker tx=$translationX elapsed=$elapsed"
            }
            removeAnimationWatcher(container, watcher)
            maybeNotifySwipeIdle()
            return
        }
        container.postOnAnimation(runnable)
    }

    private fun removeAnimationWatcher(container: View, watcher: AnimationWatcher) {
        watcher.token++
        val runnable = watcher.runnable
        if (runnable != null) {
            try {
                container.removeCallbacks(runnable)
            } catch (_: Throwable) {
            }
        }
        if (animationWatchers[container] === watcher) {
            animationWatchers.remove(container)
        }
    }

    private fun currentTalker(container: View): String? {
        return (container.tag as? SwipeBindData)?.model?.field_username?.toString()
    }

    private fun commitPendingForTalker(talker: String, source: String) {
        val pending = pendingActions.remove(talker) ?: return
        HookTrace.debug {
            "PlaySwipe commit pending talker=$talker markAsRead=${pending.markAsRead} source=$source " +
                    "remain=${pendingActions.size}"
        }
        executePendingSwipeAction(pending.data, pending.markAsRead, source)
    }

    private fun executePendingSwipeAction(data: SwipeBindData, markAsRead: Boolean, source: String) {
        try {
            HookTrace.debug {
                "PlaySwipe execute pending action username=${data.model.field_username} " +
                        "markAsRead=$markAsRead source=$source"
            }
            data.onSwipeAction(data.model, markAsRead)
        } catch (t: Throwable) {
            HookTrace.error("PlayGroupAssistantSwipeMenu action failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun resetGesture() {
        downView = null
        activeContainer = null
        activeData = null
        thresholdTriggered = false
    }

    /**
     * bind 复用条目时停止 yk5.p 内部可能仍在运行的关菜单动画（B / D animator），
     * 否则刷新后动画会继续调用 yk5.p.c(int) 覆盖刚复位的 translationX。
     */
    private fun cancelSwipeAnimations(container: View) {
        try {
            for (fieldName in arrayOf("D", "B")) {
                val animator = SwipeMenuReflectionUtils.getFieldSilently(container, fieldName) ?: continue
                try {
                    SwipeMenuReflectionUtils.findMethodByArgs(animator, "c")?.invoke(animator)
                } catch (_: Throwable) {
                }
                SwipeMenuReflectionUtils.setFieldSilently(container, fieldName, null)
            }
            val pending = SwipeMenuReflectionUtils.getFieldSilently(container, "K") as? Runnable
            if (pending != null) {
                try {
                    container.removeCallbacks(pending)
                } catch (_: Throwable) {
                }
                SwipeMenuReflectionUtils.setFieldSilently(container, "K", null)
            }
        } catch (_: Throwable) {
        }
    }

    private fun applyMenuState(container: View, unread: Boolean) {
        try {
            val menuView = getMenuView(container) ?: return
            val title = if (unread) unreadTitle else readTitle
            var textUpdated = false
            try {
                // yk5.v.a(String title, int menuId) 是 Play 官方用来刷新菜单文案的方法。
                val updateTitle = SwipeMenuReflectionUtils.findMethod(
                        menuView.javaClass, "a", String::class.java, Integer.TYPE)
                if (updateTitle != null) {
                    updateTitle.invoke(menuView, title, menuId)
                    textUpdated = true
                }
            } catch (_: Throwable) {
            }
            val menuItem = menuView.findViewById<View>(menuId)
                    ?: (menuView as? ViewGroup)?.getChildAt(0)
            if (!textUpdated) {
                val textView = menuItem?.let { SwipeMenuReflectionUtils.findFirstTextView(it) }
                        ?: SwipeMenuReflectionUtils.findFirstTextView(menuView)
                textView?.text = title
            }
            val iconView = findMenuIconView(menuView, menuItem)
            iconView?.let {
                // 条目复用/刷新时取消可能残留的阈值图标缩放动画，恢复正常比例后再设置目标图标。
                it.animate().cancel()
                it.scaleX = 1f
                it.scaleY = 1f
                it.setImageDrawable(if (unread) unreadIcon else readIcon)
            }
        } catch (_: Throwable) {
        }
    }

    private fun findMenuIconView(menuView: View, menuItem: View?): ImageView? {
        return (if (menuIconId != 0) menuView.findViewById<ImageView>(menuIconId) else null)
                ?: menuItem?.let { SwipeMenuReflectionUtils.findFirstImageView(it) }
                ?: SwipeMenuReflectionUtils.findFirstImageView(menuView)
    }

    private fun findUnreadBadgeViews(container: View): Pair<View?, TextView?> {
        val contentView = getContentView(container) ?: return Pair(null, null)
        val mark = contentView.findViewById<View>(ChatRoomViewFactory.id_unread_mark)
        val count = contentView.findViewById<TextView>(ChatRoomViewFactory.id_unread_count)
        return Pair(mark, count)
    }

    /**
     * 对齐 Play 官方 yk5.p.c(int) 阈值分支的会话红点预览：
     * 未读 -> 本次标为已读：立即隐藏红点/红圈数字（官方 TextView.setVisibility(4)）；
     * 已读 -> 本次标为未读：立即显示红圈“1”（官方 setText("1") + 红底 + 可见）。
     * 只修改当前条目 View 的临时显示，不改 ChatInfoModel 或数据源。
     */
    private fun applyUnreadPreview(container: View, unread: Boolean, data: SwipeBindData) {
        try {
            val (mark, count) = findUnreadBadgeViews(container)
            if (mark == null && count == null) return
            if (!data.previewApplied) {
                data.previewSnapshot = UnreadPreviewSnapshot(
                        markVisibility = mark?.visibility ?: View.VISIBLE,
                        countVisibility = count?.visibility ?: View.VISIBLE,
                        countText = count?.text ?: "",
                        countBackground = count?.background,
                        markBackground = mark?.background
                )
                data.previewApplied = true
            }
            if (unread) {
                // 本次标为已读：立刻隐藏未读标记
                mark?.visibility = View.INVISIBLE
                count?.visibility = View.INVISIBLE
            } else if (data.model.chatRoomMuteFlag) {
                // 消息免打扰群：列表使用红圈数字样式，恢复为红圈“1”
                if (count != null) {
                    mark?.visibility = View.INVISIBLE
                    count.text = "1"
                    count.background = DrawableMaker.getRedCircleDrawable()
                    count.visibility = View.VISIBLE
                } else if (mark != null) {
                    mark.background = DrawableMaker.getRedCircleDrawable()
                    mark.visibility = View.VISIBLE
                }
            } else {
                // 普通群聊：列表使用红点样式，预览也显示红点，不显示数字
                if (mark != null) {
                    mark.background = DrawableMaker.getRedCircleDrawable()
                    mark.visibility = View.VISIBLE
                    count?.visibility = View.INVISIBLE
                } else if (count != null) {
                    count.text = "1"
                    count.background = DrawableMaker.getRedCircleDrawable()
                    count.visibility = View.VISIBLE
                }
            }
            HookTrace.debug {
                "PlaySwipe unread badge preview username=${data.model.field_username} unread=$unread " +
                        "mark=${mark?.visibility} count=${count?.visibility} countText=${count?.text}"
            }
        } catch (t: Throwable) {
            HookTrace.error("PlayGroupAssistantSwipeMenu unread preview failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun resetUnreadPreviewVisibility(container: View) {
        try {
            val (mark, count) = findUnreadBadgeViews(container)
            mark?.visibility = View.VISIBLE
            count?.visibility = View.VISIBLE
        } catch (_: Throwable) {
        }
    }

    private fun restoreUnreadPreview(container: View?, data: SwipeBindData?) {
        if (container == null || data == null || !data.previewApplied) return
        try {
            val (mark, count) = findUnreadBadgeViews(container)
            val snapshot = data.previewSnapshot
            if (snapshot != null) {
                mark?.let {
                    it.visibility = snapshot.markVisibility
                    it.background = snapshot.markBackground
                }
                count?.let {
                    it.visibility = snapshot.countVisibility
                    it.text = snapshot.countText
                    it.background = snapshot.countBackground
                }
            } else {
                mark?.visibility = View.VISIBLE
                count?.visibility = View.VISIBLE
            }
        } catch (_: Throwable) {
        } finally {
            data.previewApplied = false
            data.previewSnapshot = null
        }
    }

    /**
     * 复刻 Play 官方 yk5.t / yk5.s / yk5.r 的图标切换动画：
     * 前 100ms 缩放到 0.1，替换 drawable，后 100ms 放大回 1.0，总时长 200ms。
     */
    private fun animateMenuIconSwitch(container: View, newIcon: Drawable?) {
        if (newIcon == null) return
        try {
            val menuView = getMenuView(container) ?: return
            val menuItem = menuView.findViewById<View>(menuId)
                    ?: (menuView as? ViewGroup)?.getChildAt(0)
            val iconView = findMenuIconView(menuView, menuItem) ?: return
            if (iconView.width <= 0 || iconView.height <= 0) {
                iconView.setImageDrawable(newIcon)
                return
            }
            val originalPivotX = iconView.pivotX
            val originalPivotY = iconView.pivotY
            iconView.animate().cancel()
            iconView.pivotX = iconView.width / 2f
            iconView.pivotY = iconView.height / 2f
            iconView.animate()
                    .scaleX(0.1f)
                    .scaleY(0.1f)
                    .setDuration(ICON_SWITCH_HALF_DURATION_MS)
                    .withEndAction {
                        try {
                            iconView.setImageDrawable(newIcon)
                            iconView.animate()
                                    .scaleX(1f)
                                    .scaleY(1f)
                                    .setDuration(ICON_SWITCH_HALF_DURATION_MS)
                                    .withEndAction {
                                        iconView.pivotX = originalPivotX
                                        iconView.pivotY = originalPivotY
                                    }
                                    .start()
                        } catch (t: Throwable) {
                            HookTrace.error("PlaySwipe icon switch restore failed: ${HookTrace.describeThrowable(t)}")
                        }
                    }
                    .start()
        } catch (t: Throwable) {
            HookTrace.error("PlaySwipe icon switch animation failed: ${HookTrace.describeThrowable(t)}")
            try {
                val menuView = getMenuView(container) ?: return
                val menuItem = menuView.findViewById<View>(menuId)
                        ?: (menuView as? ViewGroup)?.getChildAt(0)
                findMenuIconView(menuView, menuItem)?.setImageDrawable(newIcon)
            } catch (_: Throwable) {
            }
        }
    }

    private fun queryUnread(model: ChatInfoModel): Boolean? {
        return try {
            val username = model.field_username.toString()
            if (username.isEmpty()) return null
            val storage = XposedHelpers.callMethod(
                    XposedHelpers.callStaticMethod(XposedHelpers.findClass("c61.h9", RuntimeInfo.classloader), "b"), "s")
            val conversation = XposedHelpers.callMethod(storage, "p", username) ?: return null
            val unread = XposedHelpers.callMethod(conversation, "c1") as? Number ?: return null
            unread.toInt() > 0
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Play 版 yk5.c 与国内版 oo5.c 字段顺序不同：Play 版字段为
     * a(id), b(title), c(icon), d(background), e(-1), f(textSize), g(width)。
     * 这里按字段名赋值，失败时再按字段类型和声明顺序兜底。
     */
    private fun configureMenuItem(config: Any) {
        try {
            setField(config, "a", menuId)
            setField(config, "b", unreadTitle)
            setField(config, "c", unreadIcon ?: ColorDrawable(Color.TRANSPARENT))
            setField(config, "d", ColorDrawable(menuBackgroundColor))
            setField(config, "e", -1)
            setField(config, "f", textSizePx)
            setField(config, "g", menuWidthPx)
            return
        } catch (_: Throwable) {
        }
        val fields = config.javaClass.declaredFields
                .filter { !Modifier.isStatic(it.modifiers) }
                .onEach { it.isAccessible = true }
        val intFields = fields.filter { it.type == Integer.TYPE }
        val stringField = fields.firstOrNull { it.type == String::class.java }
        val drawableFields = fields.filter { Drawable::class.java.isAssignableFrom(it.type) }
        val booleanField = fields.firstOrNull { it.type == java.lang.Boolean.TYPE }
        // Play 版 yk5.c 兜底：按字段声明顺序 a(id), e(-1), f(textSize), g(width)。
        if (intFields.isNotEmpty()) intFields[0].setInt(config, menuId)
        if (intFields.size > 1) intFields[1].setInt(config, -1)
        if (intFields.size > 2) intFields[2].setInt(config, textSizePx)
        if (intFields.size > 3) intFields[3].setInt(config, menuWidthPx)
        stringField?.set(config, unreadTitle)
        if (drawableFields.isNotEmpty()) {
            drawableFields[0].set(config, unreadIcon ?: ColorDrawable(Color.TRANSPARENT))
        }
        if (drawableFields.size > 1) {
            drawableFields[1].set(config, ColorDrawable(menuBackgroundColor))
        }
        booleanField?.setBoolean(config, false)
    }

    private fun getMenuList(menu: Any): MutableList<Any> {
        val field = menu.javaClass.declaredFields.firstOrNull {
            java.util.List::class.java.isAssignableFrom(it.type)
        }?.apply { isAccessible = true }
        val list = field?.get(menu) as? MutableList<Any>
        if (list != null) return list
        val fallback = menu.javaClass.getDeclaredField("b").apply { isAccessible = true }.get(menu)
        @Suppress("UNCHECKED_CAST")
        return fallback as MutableList<Any>
    }

    private fun findSwipeLayoutConstructor(): java.lang.reflect.Constructor<*>? {
        return swipeLayoutClass.declaredConstructors.firstOrNull { ctor ->
            val p = ctor.parameterTypes
            p.size == 5 && p[0] == View::class.java && p[1].isAssignableFrom(menuViewClass)
        }?.apply { isAccessible = true }
    }

    private fun getMenuView(container: View): View? {
        val byMethod = try {
            SwipeMenuReflectionUtils.findMethod(container.javaClass, "getMenuView")?.invoke(container) as? View
        } catch (_: Throwable) {
            null
        }
        if (byMethod != null) return byMethod
        return SwipeMenuReflectionUtils.getFieldSilently(container, "h") as? View
    }

    private fun getContentView(container: View): View? {
        val byMethod = try {
            SwipeMenuReflectionUtils.findMethod(container.javaClass, "getContentView")?.invoke(container) as? View
        } catch (_: Throwable) {
            null
        }
        if (byMethod != null) return byMethod
        return SwipeMenuReflectionUtils.getFieldSilently(container, "f") as? View
    }

    private fun invokeMenuTotalWidth(menuView: Any, width: Int) {
        try {
            SwipeMenuReflectionUtils.findMethod(menuView.javaClass, "setMTotalMenuWidth", Integer.TYPE)
                    ?.invoke(menuView, width)
        } catch (_: Throwable) {
        }
    }

    private fun getTotalMenuWidth(container: View): Int {
        val menuView = getMenuView(container) ?: return menuWidthPx
        return try {
            val width = SwipeMenuReflectionUtils.findMethod(menuView.javaClass, "getMTotalMenuWidth")
                    ?.invoke(menuView) as? Number
            width?.toInt()?.takeIf { it > 0 } ?: menuWidthPx
        } catch (_: Throwable) {
            menuWidthPx
        }
    }

    private fun getThresholdRatio(container: View): Float {
        return try {
            val ratio = SwipeMenuReflectionUtils.findMethod(container.javaClass, "getSwipeThresholdRatio")
                    ?.invoke(container) as? Number
            ratio?.toFloat()?.takeIf { it > 0f } ?: 0.8f
        } catch (_: Throwable) {
            0.8f
        }
    }

    private fun invokeBooleanMethod(target: Any, name: String, value: Boolean) {
        SwipeMenuReflectionUtils.findMethod(target.javaClass, name, java.lang.Boolean.TYPE)?.invoke(target, value)
    }

    private fun invokeIntMethod(target: Any, name: String, value: Int) {
        SwipeMenuReflectionUtils.findMethod(target.javaClass, name, Integer.TYPE)?.invoke(target, value)
    }

    private fun setField(target: Any, name: String, value: Any?) {
        val field = target.javaClass.getDeclaredField(name).apply { isAccessible = true }
        field.set(target, value)
    }

    private fun dp(value: Float): Int {
        return (value * context.resources.displayMetrics.density + 0.5f).toInt()
    }

    companion object {
        /** Play 官方 yk5.p.b() 关菜单动画时长 */
        private const val PLAY_MENU_CLOSE_DURATION_MS = 650L
        /** Play 官方 yk5.t / yk5.s 图标缩放各占 100ms，总 200ms */
        private const val ICON_SWITCH_HALF_DURATION_MS = 100L
        private const val POST_UP_WATCH_MAX_MS = 2000L
        /** 官方 onInterceptTouchEvent 横向接管条件中的纵向比例 */
        private const val OFFICIAL_INTERCEPT_DY_FACTOR = 2.19f
        /** 从 0 位移直接启动关闭动画时的兜底时长（官方关动画 650ms） */
        private const val CLOSE_FROM_ZERO_MS = 700L
    }

    private class PendingSwipeAction(
            val talker: String,
            val data: SwipeBindData,
            val markAsRead: Boolean
    )

    private class AnimationWatcher(val container: View) {
        var runnable: Runnable? = null
        var token: Int = 0
        var startedAt: Long = 0L
        var hasSeenLeft: Boolean = false
        var thresholdChecked: Boolean = false
    }

    private class SwipeBindData(
            val model: ChatInfoModel,
            val position: Int,
            val onSwipeAction: (ChatInfoModel, Boolean) -> Unit
    ) {
        var pendingMarkAsRead: Boolean = false
        var previewApplied: Boolean = false
        var previewSnapshot: UnreadPreviewSnapshot? = null
    }

    private data class UnreadPreviewSnapshot(
            val markVisibility: Int,
            val countVisibility: Int,
            val countText: CharSequence,
            val countBackground: Drawable?,
            val markBackground: Drawable?
    )
}
