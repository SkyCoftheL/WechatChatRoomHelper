package io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe.SwipeMenuReflectionUtils
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe.SwipeMenuReflectionUtils.loadClass
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe.SwipeMenuReflectionUtils.resolveColor
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe.SwipeMenuReflectionUtils.resolveDimenPx
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe.SwipeMenuReflectionUtils.resolveString
import io.github.skycofthel.wechat_group_helper.wechat.plugins.HookTrace
import io.github.skycofthel.wechat_group_helper.wechat.plugins.RuntimeInfo
import de.robv.android.xposed.XposedHelpers

/**
 * 国内版群助手二级页条目的官方左滑菜单实现。
 *
 * 使用国内版 8.0.81 的官方左侧菜单容器：
 *   oo5.a / oo5.c / oo5.v / oo5.p
 * 图标和文案规则对齐官方 unreadmode.f0：
 *   未读 -> 标为已读 + icons_outlined_unread
 *   已读 -> 标为未读 + check_mark_filled
 * 动作不直接操作存储，而是交给官方长按菜单同一套 r0.onMMMenuItemSelected（id=1/2），
 * 从而同步获得官方通知、未读状态、主界面刷新逻辑。
 */
class CnGroupAssistantSwipeMenu(private val context: Context) : GroupAssistantSwipeMenu {

    private val menuId = View.generateViewId()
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

    private var attachedRecyclerView: RecyclerView? = null
    private var downView: View? = null
    private var activeContainer: View? = null
    private var activeData: SwipeBindData? = null
    private var thresholdTriggered = false

    init {
        menuWidthPx = resolveDimenPx(context, "bo").takeIf { it > 0 } ?: dp(80f)
        val textDimenId = SwipeMenuReflectionUtils.resolveId(context, "dimen", "ja")
        textSizePx = SwipeMenuReflectionUtils.callOfficialDimenPx(context, "yj5.a", textDimenId)
                ?: resolveDimenPx(context, "ja").takeIf { it > 0 }
                ?: dp(12f)
        fallbackItemHeightPx = resolveDimenPx(context, "i9").takeIf { it > 0 } ?: dp(72f)
        menuBackgroundColor = resolveColor(context, 0xFF1485EE.toInt(), "Indigo_100")
        unreadTitle = resolveString(context, "标为已读", "qnn")
        readTitle = resolveString(context, "标为未读", "qno")
        unreadIcon = SwipeMenuReflectionUtils.loadOfficialDrawable(
                context, "drawable" to "icons_outlined_unread", "raw" to "icons_outlined_unread")
        readIcon = SwipeMenuReflectionUtils.loadOfficialDrawable(
                context, "drawable" to "check_mark_filled", "raw" to "check_mark_filled")
        menuClass = loadClass("oo5.a")
        menuItemClass = loadClass("oo5.c")
        menuViewClass = loadClass("oo5.v")
        swipeLayoutClass = loadClass("oo5.p")
    }

    override fun wrapItemView(contentView: View): View {
        val originalHeight = contentView.layoutParams?.height?.takeIf { it > 0 } ?: fallbackItemHeightPx
        return try {
            val menu = SwipeMenuReflectionUtils.findConstructor(menuClass, Context::class.java)
                    ?.newInstance(context)
                    ?: throw IllegalStateException("oo5.a constructor not found")
            val config = SwipeMenuReflectionUtils.findConstructor(menuItemClass, Context::class.java)
                    ?.newInstance(context)
                    ?: throw IllegalStateException("oo5.c constructor not found")
            // 与官方 f0.c 的字段顺序一致：a=id b=0 c=title d=icon e=background f=-1 g=textSize h=width i=boolean
            setField(config, "a", menuId)
            setField(config, "b", 0)
            setField(config, "c", unreadTitle)
            setField(config, "d", unreadIcon ?: ColorDrawable(Color.TRANSPARENT))
            setField(config, "e", ColorDrawable(menuBackgroundColor))
            setField(config, "f", -1)
            setField(config, "g", textSizePx)
            setField(config, "h", menuWidthPx)
            setField(config, "i", false)
            val menuList = getMenuList(menu)
            menuList.add(config)
            val menuView = SwipeMenuReflectionUtils.findConstructor(menuViewClass, menuClass)
                    ?.newInstance(menu)
                    ?: throw IllegalStateException("oo5.v constructor not found")
            // 官方 f0.c 通过 addOnLayoutChangeListener(x(v, menuWidth)) 设置总宽度；
            // 模块条目没有走完整官方布局，这里直接先写总宽度，确保 p 构造和后续阈值计算一致。
            invokeMenuTotalWidth(menuView, menuWidthPx)
            val swipeLayout = findSwipeLayoutConstructor()?.newInstance(
                    contentView, menuView, Integer.valueOf(originalHeight), null, null) as? View
                    ?: throw IllegalStateException("oo5.p constructor not found")
            invokeBooleanMethod(swipeLayout, "setAutoCloseMode", true)
            invokeMenuTotalWidth(menuView, menuWidthPx)
            swipeLayout.layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, originalHeight)
            swipeLayout
        } catch (t: Throwable) {
            HookTrace.error("CnGroupAssistantSwipeMenu wrapItemView failed: ${HookTrace.describeThrowable(t)}")
            contentView
        }
    }

    override fun bind(
            container: View,
            model: ChatInfoModel,
            position: Int,
            onSwipeAction: (ChatInfoModel, Boolean) -> Unit
    ) {
        if (container.javaClass.name != swipeLayoutClass.name) return
        val data = SwipeBindData(model, position, onSwipeAction)
        container.tag = data
        try {
            invokeIntMethod(container, "setPosition", position)
            invokeBooleanMethod(container, "setSwipeEnable", true)
            getContentView(container)?.let { it.translationX = 0f }
        } catch (_: Throwable) {
        }
        val unread = queryUnread(model) ?: (model.unReadCount > 0)
        applyMenuState(container, unread)
    }

    override fun attachToRecyclerView(recyclerView: RecyclerView) {
        if (attachedRecyclerView === recyclerView) return
        attachedRecyclerView = recyclerView
        recyclerView.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downView = rv.findChildViewUnder(e.x, e.y)
                        activeContainer = null
                        activeData = null
                        thresholdTriggered = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!thresholdTriggered) {
                            val container = downView
                            val data = container?.tag as? SwipeBindData
                            if (container != null && data != null) {
                                checkThreshold(container, data)
                            }
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (thresholdTriggered) {
                            val container = activeContainer ?: downView
                            val data = activeData
                            if (container != null && data != null) {
                                val markAsRead = data.pendingMarkAsRead
                                if (isThresholdReached(container)) {
                                    applyMenuState(container, !markAsRead)
                                    try {
                                        data.onSwipeAction(data.model, markAsRead)
                                    } catch (t: Throwable) {
                                        HookTrace.error("CnGroupAssistantSwipeMenu action failed: ${HookTrace.describeThrowable(t)}")
                                    }
                                } else {
                                    // 滑回阈值以内，视为取消操作，恢复原菜单状态
                                    applyMenuState(container, markAsRead)
                                }
                            }
                        }
                        resetGesture()
                    }
                    MotionEvent.ACTION_CANCEL -> resetGesture()
                }
                return false
            }
        })
    }

    private fun checkThreshold(container: View, data: SwipeBindData) {
        try {
            if (!isThresholdReached(container)) return

            val unread = queryUnread(data.model) ?: (data.model.unReadCount > 0)
            data.pendingMarkAsRead = unread
            thresholdTriggered = true
            activeContainer = container
            activeData = data
            // 和官方 y 阈值回调一致：达到阈值立刻切换菜单图标/文案，动作在抬手关菜单时执行
            applyMenuState(container, !unread)
        } catch (t: Throwable) {
            thresholdTriggered = false
            activeContainer = null
            activeData = null
            HookTrace.error("CnGroupAssistantSwipeMenu threshold failed: ${HookTrace.describeThrowable(t)}")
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

    private fun resetGesture() {
        downView = null
        activeContainer = null
        activeData = null
        thresholdTriggered = false
    }

    private fun applyMenuState(container: View, unread: Boolean) {
        try {
            val menuView = getMenuView(container) ?: return
            val menuItem = menuView.findViewById<View>(menuId)
                    ?: (menuView as? ViewGroup)?.getChildAt(0)
                    ?: return
            val iconView = SwipeMenuReflectionUtils.findFirstImageView(menuItem)
            val textView = SwipeMenuReflectionUtils.findFirstTextView(menuItem)
            textView?.text = if (unread) unreadTitle else readTitle
            iconView?.setImageDrawable(if (unread) unreadIcon else readIcon)
        } catch (_: Throwable) {
        }
    }

    private fun queryUnread(model: ChatInfoModel): Boolean? {
        return try {
            val username = model.field_username.toString()
            if (username.isEmpty()) return null
            val storage = XposedHelpers.callMethod(
                    XposedHelpers.callStaticMethod(XposedHelpers.findClass("o61.i9", RuntimeInfo.classloader), "b"), "s")
            val conversation = XposedHelpers.callMethod(storage, "q", username) ?: return null
            val unread = XposedHelpers.callMethod(conversation, "Y0") as? Number ?: return null
            unread.toInt() > 0
        } catch (_: Throwable) {
            null
        }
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

    private fun closeMenu(container: View) {
        try {
            val closeMethod = container.javaClass.declaredMethods.firstOrNull {
                it.parameterTypes.size == 1 &&
                        it.parameterTypes[0] == MotionEvent::class.java &&
                        it.name != "onTouchEvent" &&
                        it.name != "onInterceptTouchEvent"
            }?.apply { isAccessible = true }
            if (closeMethod != null) {
                closeMethod.invoke(container, null)
            } else {
                getContentView(container)?.let { view ->
                    view.animate().translationX(0f).setDuration(180L).start()
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun setField(target: Any, name: String, value: Any?) {
        val field = target.javaClass.getDeclaredField(name).apply { isAccessible = true }
        field.set(target, value)
    }

    private fun dp(value: Float): Int {
        return (value * context.resources.displayMetrics.density + 0.5f).toInt()
    }

    private class SwipeBindData(
            val model: ChatInfoModel,
            val position: Int,
            val onSwipeAction: (ChatInfoModel, Boolean) -> Unit
    ) {
        var pendingMarkAsRead: Boolean = false
    }
}
