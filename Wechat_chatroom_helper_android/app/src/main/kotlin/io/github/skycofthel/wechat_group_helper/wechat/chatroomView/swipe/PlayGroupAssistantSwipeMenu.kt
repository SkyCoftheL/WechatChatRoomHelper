package io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.ChatRoomViewFactory
import io.github.skycofthel.wechat_group_helper.wechat.plugins.HookTrace
import io.github.skycofthel.wechat_group_helper.wechat.plugins.RuntimeInfo
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Play 版群助手二级页条目的官方左滑菜单实现。
 *
 * 优化后不再自己模拟 yk5.p 的阈值/动画/pending 状态机，而是把官方回调链完整接通：
 *   yk5.p.setOnSwipeThresholdListener(new unreadmode.y(p, f0))
 *   yk5.p.setOnMenuStateChangeListener(new unreadmode.a0(f0))
 *
 * 官方 yk5.p.c(int) 达到 0.8 阈值后会自己：
 *   - 从 p.getTag() 取 iq5.s（m=username，g=未读角标 TextView，a=头像 ImageView）
 *   - 用 h2.Kj().p(username) 查最新会话
 *   - 走官方菜单图标切换动画 p.a(p, R.id.tp9, ...)
 *   - 更新 iq5.s.g 的可见性/“1”红底
 *   - 把 w(talker, action) 写进 unreadmode.f0.o
 *
 * 抬手后的关闭动画结束由官方 yk5.k.run 自己从 f0.o remove pending 并调用
 * m4.T(username)（标为未读，unReadCount=1）或 m4.b0(username)（标为已读，unReadCount=0）。
 */
class PlayGroupAssistantSwipeMenu(private val context: Context) : GroupAssistantSwipeMenu {

    /** 官方 pending / 关闭动画结束后，若没有触摸且没有 pending 则回调，用于补做被推迟的刷新。 */
    var onSwipeIdle: (() -> Unit)? = null

    private val menuIconId: Int
    private val menuId: Int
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

    /** 官方 unreadmode.f0：每页一份，所有条目的 pending map 和图标懒加载都由它持有。 */
    private val unreadModeConvert: Any?
    private val officialPendingField: Field?

    @Volatile
    private var touchActive = false

    private var unsafeResolved = false
    private var unsafeInstance: Any? = null
    private var allocateInstanceMethod: Method? = null

    init {
        menuIconId = SwipeMenuReflectionUtils.resolveId(context, "id", "saz")
        val officialMenuId = SwipeMenuReflectionUtils.resolveId(context, "id", "tp9")
        menuId = officialMenuId.takeIf { it > 0 } ?: View.generateViewId()
        if (officialMenuId <= 0) {
            HookTrace.error("PlaySwipe resolve official menu id tp9 failed, fallback=$menuId")
        }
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

        unreadModeConvert = createUnreadModeConvert()
        officialPendingField = resolvePendingField(unreadModeConvert)
        HookTrace.debug {
            "PlaySwipe init officialF0=${unreadModeConvert?.javaClass?.name} menuId=$menuId " +
                    "pendingField=${officialPendingField?.name}"
        }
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
            // 与官方 f0.c 保持一致：autoClose 模式由官方 yk5.p 自己管理菜单动画和关闭时机。
            invokeBooleanMethod(swipeLayout, "setAutoCloseMode", true)
            attachOfficialListeners(swipeLayout)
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
                        "height=$originalHeight menuId=$menuId contentLp=${contentView.layoutParams?.javaClass?.simpleName}"
            }
            swipeLayout
        } catch (t: Throwable) {
            HookTrace.error("PlayGroupAssistantSwipeMenu wrapItemView failed: ${HookTrace.describeThrowable(t)}")
            contentView
        }
    }

    /**
     * 接入官方阈值回调和菜单状态回调。
     * p.L 必须是真实的 unreadmode.y(p, f0)，p.I 必须是真实的 unreadmode.a0(f0)：
     * yk5.p.c(int) 会直接强转 y 并读 y.b（f0）的 pending map；
     * yk5.k.run 会直接强转 a0 并读写 a0.a（f0）的 pending map。
     */
    private fun attachOfficialListeners(swipeLayout: View) {
        val convert = unreadModeConvert ?: return
        try {
            val cl = RuntimeInfo.classloader
            val yClass = XposedHelpers.findClass("com.tencent.mm.ui.conversation.unreadmode.y", cl)
            val a0Class = XposedHelpers.findClass("com.tencent.mm.ui.conversation.unreadmode.a0", cl)
            val y = newInstanceCompat(yClass, swipeLayout, convert)
            val a0 = newInstanceCompat(a0Class, convert)
            // 官方 yk5.p 的 setter 是 void，Method.invoke() 成功也返回 null；
            // 不能再写成 invoke(...) ?: throw，否则会把成功调用误判为“方法不存在”。
            // 直接写运行时字段 L（阈值监听 yk5.g）和 I（菜单状态监听 yk5.b）；
            // 字段失败时再退回调用 setter，且不检查返回值。
            val thresholdOk = installOfficialListener(
                    swipeLayout, "L", "setOnSwipeThresholdListener", y)
            val menuStateOk = installOfficialListener(
                    swipeLayout, "I", "setOnMenuStateChangeListener", a0)
            if (thresholdOk && menuStateOk) {
                HookTrace.debug {
                    "PlaySwipe official listeners attached container=${swipeLayout.javaClass.name} " +
                            "y=${y.javaClass.name} a0=${a0.javaClass.name} L=$thresholdOk I=$menuStateOk"
                }
            } else {
                HookTrace.error(
                        "PlaySwipe official listeners partial: L=$thresholdOk I=$menuStateOk " +
                                "container=${swipeLayout.javaClass.name}")
            }
        } catch (t: Throwable) {
            HookTrace.error("PlaySwipe attach official listeners failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun installOfficialListener(
            swipeLayout: View,
            fieldName: String,
            setterName: String,
            listener: Any
    ): Boolean {
        try {
            val field = swipeLayout.javaClass.getDeclaredField(fieldName).apply { isAccessible = true }
            field.set(swipeLayout, listener)
            HookTrace.debug { "PlaySwipe official $fieldName set via field ($setterName)" }
            return true
        } catch (t: Throwable) {
            HookTrace.debug {
                "PlaySwipe official $fieldName field set failed: ${HookTrace.describeThrowable(t)}, " +
                        "fallback $setterName"
            }
        }
        return try {
            val method = SwipeMenuReflectionUtils.findMethodByArgs(swipeLayout, setterName, listener)
                    ?: throw NoSuchMethodException("${swipeLayout.javaClass.name}.$setterName")
            method.isAccessible = true
            method.invoke(swipeLayout, listener)
            HookTrace.debug { "PlaySwipe official $fieldName set via $setterName" }
            true
        } catch (t: Throwable) {
            HookTrace.error("PlaySwipe official $fieldName set failed: ${HookTrace.describeThrowable(t)}")
            false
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
        val username = model.field_username.toString()
        val contentView = getContentView(container)
        val badge = contentView?.findViewById<TextView>(ChatRoomViewFactory.id_unread_count)
        val avatar = contentView?.findViewById<ImageView>(ChatRoomViewFactory.id_avatar)

        // 官方 yk5.p.c(int) / yk5.k.run 都从 p.getTag() 取 iq5.s：
        // 运行时字段名为 m=username, g=未读角标 TextView, a=头像 ImageView（JADX 重命名前的原字段名）。
        val officialHolder = ensureOfficialViewHolder(container)
        if (officialHolder != null) {
            setOfficialHolderField(officialHolder, "m", username)
            setOfficialHolderField(officialHolder, "g", badge)
            setOfficialHolderField(officialHolder, "a", avatar)
            container.tag = officialHolder
        }

        try {
            // 对齐官方 f0.h：只更新 position / swipeEnable / 菜单状态，不主动取消 yk5.p 的动画，
            // 也不再每次 bind 强制把 translationX 清零；刷新时机由 isSwipeBusy() 控制。
            invokeIntMethod(container, "setPosition", position)
            invokeBooleanMethod(container, "setSwipeEnable", true)
        } catch (_: Throwable) {
        }
        val liveUnread = queryUnread(username)
        val modelUnread = model.unReadCount > 0
        val unread = liveUnread ?: modelUnread
        applyMenuState(container, unread)
        HookTrace.debug {
            "PlayGroupAssistantSwipeMenu bind pos=$position tag=${container.tag?.javaClass?.name} " +
                    "contentTx=${getContentView(container)?.translationX} menuTx=${getMenuView(container)?.translationX} " +
                    "modelUnread=$modelUnread modelCount=${model.unReadCount} liveUnread=$liveUnread appliedUnread=$unread"
        }
    }

    override fun attachToRecyclerView(recyclerView: RecyclerView) {
        HookTrace.debug {
            "PlayGroupAssistantSwipeMenu attachToRecyclerView rv=${recyclerView.javaClass.name} " +
                    "(official yk5.p touch + lightweight busy observer)"
        }
    }

    /**
     * 自定义 RecyclerView.dispatchTouchEvent() 的轻量触摸观察。
     * 不再计算 dx/dy、不再逐帧观察 translationX、不再自己判断阈值：
     * 官方 yk5.p 自己完成 onInterceptTouchEvent/onTouchEvent/阈值/关闭动画；
     * 这里只记录“手指是否在列表上”，用于刷新避开触摸期间。
     */
    fun onRecyclerTouchEvent(ev: MotionEvent) {
        try {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> touchActive = true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touchActive = false
                    maybeNotifySwipeIdle()
                }
            }
        } catch (t: Throwable) {
            HookTrace.error("PlayGroupAssistantSwipeMenu onRecyclerTouchEvent failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 官方 yk5.k.run 在 650ms 关闭动画结束后已经 remove 了 pending 并调用 m4.T/b0。
     * 由 PlayChatRoomActivityHook hook 到 yk5.k.run 后调用，用于补做推迟的刷新或日志。
     */
    fun onOfficialCommitFinished() {
        try {
            HookTrace.debug {
                "PlaySwipe official yk5.k.run finished busy=${isSwipeBusy()} pending=${pendingCount()}"
            }
            maybeNotifySwipeIdle()
        } catch (t: Throwable) {
            HookTrace.error("PlayGroupAssistantSwipeMenu onOfficialCommitFinished failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 触摸中或官方 f0.o 仍有 pending 动作时视为忙：
     * - 手指按住：不让 notifyDataSetChanged 重绑当前条目；
     * - 阈值后 pending 已写入 f0.o，直到官方 yk5.k.run remove 前都不会放行刷新；
     * - 官方关闭动画、取消旧动画、同条目覆盖 pending 等时序全部由官方字段自然表达。
     */
    fun isSwipeBusy(): Boolean {
        return touchActive || hasPendingAction()
    }

    private fun hasPendingAction(): Boolean {
        return pendingCount() > 0
    }

    private fun pendingCount(): Int {
        val convert = unreadModeConvert ?: return 0
        return try {
            val field = officialPendingField ?: return 0
            val map = field.get(convert) as? Map<*, *> ?: return 0
            map.size
        } catch (_: Throwable) {
            0
        }
    }

    /**
     * 供 yk5.p.c(int) after hook 判断：官方 f0.o 中该会话当前 pending 是否为 MARK_AS_UNREAD。
     * 官方 pending 值是 unreadmode.w，字段 a=talker，b=动作枚举（0=MARK_AS_READ，1=MARK_AS_UNREAD）。
     */
    fun isOfficialPendingMarkAsUnread(username: String): Boolean {
        val convert = unreadModeConvert ?: return false
        val field = officialPendingField ?: return false
        return try {
            val map = field.get(convert) as? Map<*, *> ?: return false
            val pending = map[username] ?: return false
            val action = XposedHelpers.getObjectField(pending, "b")
            when (action) {
                is Enum<*> -> action.ordinal == 1 || action.name == "MARK_AS_UNREAD"
                else -> action?.toString()?.contains("MARK_AS_UNREAD", ignoreCase = true) == true
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun maybeNotifySwipeIdle() {
        if (isSwipeBusy()) {
            HookTrace.debug { "PlaySwipe idle wait busy touch=$touchActive pending=${pendingCount()}" }
            return
        }
        try {
            onSwipeIdle?.invoke()
        } catch (t: Throwable) {
            HookTrace.error("PlayGroupAssistantSwipeMenu notifySwipeIdle failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun createUnreadModeConvert(): Any? {
        return try {
            val activity = findActivity(context)
                    ?: throw IllegalStateException("context is not Activity: ${context.javaClass.name}")
            val cl = RuntimeInfo.classloader
            val f0Class = XposedHelpers.findClass("com.tencent.mm.ui.conversation.unreadmode.f0", cl)
            val ctor = f0Class.declaredConstructors.firstOrNull { c ->
                c.parameterTypes.size == 2 &&
                        c.parameterTypes[0].isAssignableFrom(activity.javaClass) &&
                        !c.parameterTypes[1].isPrimitive
            }?.apply { isAccessible = true }
                    ?: throw IllegalStateException("unreadmode.f0 constructor not found")
            val convert = ctor.newInstance(*arrayOf<Any?>(activity, null))
            // f0.c() 正常由 f0.g(recyclerView, adapter) 设置的 mContext；这里没有官方 adapter，
            // 必须手动写入运行时字段 g（Context），否则官方 e0/d0 图标懒加载器会抛 "mContext" 空指针。
            val contextField = f0Class.declaredFields.firstOrNull {
                !Modifier.isStatic(it.modifiers) && it.name == "g" && it.type == Context::class.java
            } ?: f0Class.declaredFields.firstOrNull {
                !Modifier.isStatic(it.modifiers) && it.type == Context::class.java
            } ?: throw IllegalStateException("unreadmode.f0 mContext field not found")
            contextField.isAccessible = true
            contextField.set(convert, context)
            HookTrace.debug {
                "PlaySwipe create official unreadmode.f0 ok contextField=${contextField.name} " +
                        "pendingField=${resolvePendingField(convert)?.name}"
            }
            convert
        } catch (t: Throwable) {
            HookTrace.error("PlaySwipe create official unreadmode.f0 failed: ${HookTrace.describeThrowable(t)}")
            null
        }
    }

    private fun resolvePendingField(convert: Any?): Field? {
        if (convert == null) return null
        return try {
            val field = convert.javaClass.declaredFields.firstOrNull {
                !Modifier.isStatic(it.modifiers) && it.name == "o" && Map::class.java.isAssignableFrom(it.type)
            } ?: convert.javaClass.declaredFields.firstOrNull {
                !Modifier.isStatic(it.modifiers) && Map::class.java.isAssignableFrom(it.type)
            }
            field?.apply { isAccessible = true }
        } catch (_: Throwable) {
            null
        }
    }

    private fun findActivity(ctx: Context): Activity? {
        if (ctx is Activity) return ctx
        var current: Context? = ctx
        var guard = 0
        while (current is ContextWrapper && guard++ < 16) {
            val base = current.baseContext
            if (base is Activity) return base
            if (base === current) break
            current = base
        }
        return null
    }

    private fun ensureOfficialViewHolder(container: View): Any? {
        return try {
            val holderClass = loadClass("iq5.s")
            val existing = container.tag
            if (holderClass.isInstance(existing)) {
                existing
            } else {
                // 实机 dex 里 iq5.s 没有 <init> 构造器（MT 反编译确认无 direct methods），
                // 不能直接 newInstance/new iq5.s()；改用 Unsafe.allocateInstance 分配空对象，
                // 再写入官方 p.c(int)/yk5.k.run 需要的 m/g/a 三个运行时字段。
                val holder = allocateInstanceWithoutConstructor(holderClass)
                container.tag = holder
                HookTrace.debug {
                    "PlaySwipe create official iq5.s tag ok via Unsafe " +
                            "container=${container.javaClass.name}"
                }
                holder
            }
        } catch (t: Throwable) {
            HookTrace.error("PlaySwipe ensure iq5.s tag failed: ${HookTrace.describeThrowable(t)}")
            null
        }
    }

    private fun allocateInstanceWithoutConstructor(cls: Class<*>): Any {
        // 如果某些版本以后补回了无参构造器，优先走正常构造。
        try {
            val ctor = cls.declaredConstructors.firstOrNull { it.parameterTypes.isEmpty() }
                    ?.apply { isAccessible = true }
            if (ctor != null) return ctor.newInstance()
        } catch (_: Throwable) {
        }
        val unsafe = resolveUnsafe()
                ?: throw IllegalStateException("sun.misc.Unsafe unavailable for ${cls.name}")
        val method = unsafe.second
        val instance = method.invoke(unsafe.first, cls)
                ?: throw IllegalStateException("Unsafe.allocateInstance returned null for ${cls.name}")
        return instance
    }

    @Synchronized
    private fun resolveUnsafe(): Pair<Any, Method>? {
        if (!unsafeResolved) {
            unsafeResolved = true
            try {
                val unsafeClass = Class.forName("sun.misc.Unsafe")
                val field = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }
                val instance = field.get(null)
                        ?: throw IllegalStateException("Unsafe.theUnsafe is null")
                val method = unsafeClass.getMethod("allocateInstance", Class::class.java)
                method.isAccessible = true
                unsafeInstance = instance
                allocateInstanceMethod = method
                HookTrace.debug { "PlaySwipe resolve sun.misc.Unsafe ok class=${unsafeClass.name}" }
            } catch (t: Throwable) {
                HookTrace.error("PlaySwipe resolve sun.misc.Unsafe failed: ${HookTrace.describeThrowable(t)}")
            }
        }
        val instance = unsafeInstance
        val method = allocateInstanceMethod
        return if (instance != null && method != null) instance to method else null
    }

    private fun setOfficialHolderField(holder: Any, name: String, value: Any?) {
        try {
            val field = holder.javaClass.getDeclaredField(name).apply { isAccessible = true }
            field.set(holder, value)
        } catch (t: Throwable) {
            HookTrace.error("PlaySwipe set iq5.s.$name failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun newInstanceCompat(cls: Class<*>, vararg args: Any?): Any {
        val ctor: Constructor<*> = cls.declaredConstructors.firstOrNull { c ->
            if (c.parameterTypes.size != args.size) return@firstOrNull false
            args.indices.all { index ->
                val arg = args[index]
                if (arg == null) {
                    !c.parameterTypes[index].isPrimitive
                } else {
                    SwipeMenuReflectionUtils.boxedType(c.parameterTypes[index]).isAssignableFrom(arg.javaClass)
                }
            }
        }?.apply { isAccessible = true }
                ?: throw IllegalStateException(
                        "constructor not found: ${cls.name} args=${args.joinToString { it?.javaClass?.name ?: "null" }}")
        return ctor.newInstance(*args)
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

    private fun queryUnread(username: String): Boolean? {
        return try {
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
     * Play 版 yk5.c 字段为 a(id), b(title), c(icon), d(background), e(-1), f(textSize), g(width)。
     * 这里按运行时字段名赋值，失败时再按字段类型和声明顺序兜底。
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

    private fun findSwipeLayoutConstructor(): Constructor<*>? {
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

    private fun loadClass(name: String): Class<*> {
        return SwipeMenuReflectionUtils.loadClass(name)
    }

    private fun resolveDimenPx(context: Context, name: String): Int {
        return SwipeMenuReflectionUtils.resolveDimenPx(context, name)
    }

    private fun resolveColor(context: Context, fallback: Int, name: String): Int {
        return SwipeMenuReflectionUtils.resolveColor(context, fallback, name)
    }

    private fun resolveString(context: Context, fallback: String, name: String): String {
        return SwipeMenuReflectionUtils.resolveString(context, fallback, name)
    }

    private fun dp(value: Float): Int {
        return (value * context.resources.displayMetrics.density + 0.5f).toInt()
    }
}
