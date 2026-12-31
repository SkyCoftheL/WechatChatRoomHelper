package io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.play

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ContextMenu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.ListView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.ChatRoomRecyclerViewAdapter
import io.github.skycofthel.wechat_group_helper.wechat.plugins.HookTrace
import io.github.skycofthel.wechat_group_helper.wechat.plugins.RuntimeInfo
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * Play 版群助手二级页面（复用官方 ConvBoxServiceConversationUI）。
 *
 * 与国内版 ChatRoomActivityHook 的差别只在 Play 的类名/字段名：
 *   - 官方列表资源：R.id.t2t（国内版 odk）
 *   - 空状态资源：R.id.eri（国内版 dfo）
 *   - 会话存储：c61.h9.b().s() -> m4；m4.p(username) 取 l4
 *   - 置顶判断：m4.K(username) / l4.h2()；置顶：m4.S(username)；取消置顶：m4.V(username)
 *   - 菜单弹窗：fw5.s0；菜单回调接口：gl5.u4
 *   - 官方 p0 / r0 / q0 / s0 类名和 ConvBox Fragment 不变
 */
object PlayChatRoomActivityHook {

    private const val TAG = "PlayChatRoomActivityHook"

    const val ACTIVITY_CLASS = "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI"
    private const val FRAGMENT_CLASS = "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI\$ConvBoxServiceConversationFmUI"
    private const val VIRTUAL_TITLE = "群助手"
    private const val MENU_ITEM_PIN = 5
    private const val CONVERSATION_FLAG_PINNED = 0x4000000000000000L
    private const val DEFAULT_CONTACT_USER = "conversationboxservice"
    private const val MODULE_PAGE_EXTRA = "wechat_group_helper_group_assistant_page"

    @Volatile
    private var activeFragment: Any? = null

    @Volatile
    private var activeRecyclerView: RecyclerView? = null

    @Volatile
    private var activeAdapter: ChatRoomRecyclerViewAdapter? = null

    /** 仅在一次 BaseConversationUI.startChattingRunnable 同步执行期间生效，避免干扰 IME/系统后续 inset 分发 */
    private val playChatEntryGuard = object : ThreadLocal<Boolean>() {
        override fun initialValue(): Boolean = false
    }

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private val refreshRunnable = Runnable {
        try {
            refreshIfActive()
        } catch (t: Throwable) {
            HookTrace.error("$TAG refreshRunnable error: ${HookTrace.describeThrowable(t)}")
        }
    }

    fun executeHook() {
        hookFragment()
        hookActivityFallback()
        hookPlayChatLayoutInsetFix()
        hookConvBoxMenuItem()
        hookConvBoxMenuSupplement()
    }

    fun scheduleRefresh(delayMs: Long = 400L) {
        try {
            mainHandler.removeCallbacks(refreshRunnable)
            mainHandler.postDelayed(refreshRunnable, delayMs)
        } catch (t: Throwable) {
            HookTrace.error("$TAG scheduleRefresh error: ${HookTrace.describeThrowable(t)}")
        }
    }

    fun launch(activity: Activity) {
        try {
            val intent = Intent()
            intent.setClassName(activity.packageName, ACTIVITY_CLASS)
            intent.putExtra("Contact_User", DEFAULT_CONTACT_USER)
            intent.putExtra(MODULE_PAGE_EXTRA, true)
            activity.startActivity(intent)
            HookTrace.debug { "$TAG launch $ACTIVITY_CLASS ok" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG launch failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    fun refreshIfActive() {
        val rv = activeRecyclerView ?: return
        val adapter = activeAdapter ?: return
        rv.post {
            try {
                if (!rv.isAttachedToWindow) return@post
                if (activeRecyclerView !== rv || activeAdapter !== adapter) return@post
                val data = PlayVirtualConversationHook.getChatRoomListSnapshot()
                adapter.data = data
                adapter.notifyDataSetChanged()
                HookTrace.debug { "$TAG refreshIfActive ok size=${data.size}" }
            } catch (t: Throwable) {
                HookTrace.error("$TAG refreshIfActive error: ${HookTrace.describeThrowable(t)}")
            }
        }
    }

    private fun hookFragment() {
        try {
            val fmClass = XposedHelpers.findClass(FRAGMENT_CLASS, RuntimeInfo.classloader)

            XposedHelpers.findAndHookMethod(fmClass, "initView", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        onFragmentReady(param.thisObject)
                    } catch (t: Throwable) {
                        HookTrace.error("$TAG onFragmentReady error: ${HookTrace.describeThrowable(t)}")
                    }
                }
            })

            XposedHelpers.findAndHookMethod(fmClass, "onResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        if (activeFragment === param.thisObject) {
                            refreshIfActive()
                        }
                    } catch (t: Throwable) {
                        HookTrace.error("$TAG fragment onResume error: ${HookTrace.describeThrowable(t)}")
                    }
                }
            })

            XposedHelpers.findAndHookMethod(fmClass, "onDestroy", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        if (activeFragment === param.thisObject) {
                            activeFragment = null
                            activeRecyclerView = null
                            activeAdapter = null
                            mainHandler.removeCallbacks(refreshRunnable)
                            HookTrace.debug { "$TAG active page cleared -> request main list refresh" }
                            PlayVirtualConversationHook.scheduleFullRefresh()
                        }
                    } catch (_: Throwable) {
                    }
                }
            })

            HookTrace.debug { "$TAG hookFragment success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookFragment failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun hookActivityFallback() {
        try {
            val baseClass = XposedHelpers.findClass(
                    "com.tencent.mm.ui.conversation.BaseConversationUI", RuntimeInfo.classloader)
            XposedHelpers.findAndHookMethod(baseClass, "onResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val activity = param.thisObject as? Activity ?: return
                        if (activity.javaClass.name != ACTIVITY_CLASS) return
                        val isModulePage = try {
                            activity.intent?.getBooleanExtra(MODULE_PAGE_EXTRA, false) == true
                        } catch (_: Throwable) {
                            false
                        }
                        if (!isModulePage) return
                        val rv = activeRecyclerView
                        if (rv != null && rv.context === activity) return
                        val fragment = findConvBoxFragment(activity) ?: return
                        onFragmentReady(fragment)
                    } catch (t: Throwable) {
                        HookTrace.error("$TAG activity onResume fallback error: ${HookTrace.describeThrowable(t)}")
                    }
                }
            })
            HookTrace.debug { "$TAG hookActivityFallback success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookActivityFallback failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * Play 版聊天页首帧导航栏 inset 修复。
     *
     * Play 版在 Android 15+ / targetSdk 35 上会通过 enableEdge2EdgeCompatMultiChannel() 给 ConvBoxServiceConversationUI
     * 套上官方 EdgeToEdgeWrapperLayout，窗口层已经有边到边处理；但聊天页内部仍由 ChattingUILayout.fitSystemWindows
     * 自己维护底部 padding。BaseConversationUI 首次进入时 inset 晚到、再次进入时用 Rect(bottom=0) 清空
     * ChattingUILayout 的 padding，依然会出现先贴底再抬高。
     *
     * Play 版方案直接落在 ChattingUILayout 这一层：
     * 1. startChattingRunnable 同步执行期间，拦截 bottom=0 的 fitSystemWindows 并补成真实底部导航栏 inset，
     *    避免官方准备流程重置已有 padding；
     * 2. runnable 结束后，按官方方式临时 setFitsSystemWindows(true) 调用 ChattingUILayout.fitSystemWindows，
     *    让隐藏的聊天布局在首帧绘制前就带好底部 padding，不额外改动 Play 的 EdgeToEdgeWrapperLayout / 窗口标志。
     */
    private fun hookPlayChatLayoutInsetFix() {
        try {
            val baseClass = XposedHelpers.findClass(
                    "com.tencent.mm.ui.conversation.BaseConversationUI", RuntimeInfo.classloader)
            val runnableClass = XposedHelpers.findClass(
                    "com.tencent.mm.ui.conversation.c0", RuntimeInfo.classloader)
            val chattingLayoutClass = XposedHelpers.findClass(
                    "com.tencent.mm.pluginsdk.ui.chat.ChattingUILayout", RuntimeInfo.classloader)

            XposedHelpers.findAndHookMethod(chattingLayoutClass, "fitSystemWindows", Rect::class.java,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            try {
                                if (!playChatEntryGuard.get()) return
                                val view = param.thisObject as? View ?: return
                                val activity = findActivity(view.context) ?: return
                                if (!isModulePageActivity(activity)) return
                                val oldRect = param.args.getOrNull(0) as? Rect ?: return
                                if (oldRect.bottom > 0) return
                                val realRect = readSystemBarsRect(activity) ?: return
                                if (realRect.bottom <= 0) return
                                val fixed = Rect(oldRect)
                                fixed.bottom = realRect.bottom
                                param.args[0] = fixed
                                HookTrace.debug {
                                    "$TAG play fix ChattingUILayout fitSystemWindows bottom ${oldRect.bottom} -> ${fixed.bottom}"
                                }
                            } catch (t: Throwable) {
                                HookTrace.error("$TAG play fix ChattingUILayout fitSystemWindows error: ${HookTrace.describeThrowable(t)}")
                            }
                        }
                    })

            XposedHelpers.findAndHookMethod(runnableClass, "a", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val activity = getBaseConversationActivity(baseClass, param.thisObject) ?: return
                        if (!isModulePageActivity(activity)) return
                        playChatEntryGuard.set(true)
                    } catch (t: Throwable) {
                        HookTrace.error("$TAG play chat entry before error: ${HookTrace.describeThrowable(t)}")
                    }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val active = playChatEntryGuard.get()
                    try {
                        if (!active) return
                        val activity = getBaseConversationActivity(baseClass, param.thisObject) ?: return
                        if (!isModulePageActivity(activity)) return
                        val realRect = readSystemBarsRect(activity)
                        if (realRect == null) {
                            HookTrace.debug { "$TAG play chat entry no system bars inset" }
                            return
                        }
                        val decorView = activity.window?.decorView
                        val chattingLayout = if (decorView != null) {
                            findViewByClassName(decorView, "com.tencent.mm.pluginsdk.ui.chat.ChattingUILayout")
                        } else {
                            null
                        }
                        if (chattingLayout == null) {
                            HookTrace.debug { "$TAG play chat entry ChattingUILayout not found" }
                            return
                        }
                        try {
                            chattingLayout.setFitsSystemWindows(true)
                            XposedHelpers.callMethod(chattingLayout, "fitSystemWindows", Rect(realRect))
                        } finally {
                            try {
                                chattingLayout.setFitsSystemWindows(false)
                            } catch (_: Throwable) {
                            }
                        }
                        HookTrace.debug { "$TAG play chat entry apply ChattingUILayout insets rect=$realRect" }
                    } catch (t: Throwable) {
                        HookTrace.error("$TAG play chat entry after error: ${HookTrace.describeThrowable(t)}")
                    } finally {
                        playChatEntryGuard.set(false)
                    }
                }
            })

            HookTrace.debug { "$TAG hookPlayChatLayoutInsetFix success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookPlayChatLayoutInsetFix failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun getBaseConversationActivity(baseClass: Class<*>, runnable: Any?): Activity? {
        if (runnable == null) return null
        var clazz: Class<*>? = runnable.javaClass
        while (clazz != null && clazz != Any::class.java) {
            for (field in clazz.declaredFields) {
                try {
                    if (!baseClass.isAssignableFrom(field.type)) continue
                    field.isAccessible = true
                    val value = field.get(runnable)
                    if (baseClass.isInstance(value)) return value as? Activity
                } catch (_: Throwable) {
                }
            }
            clazz = clazz.superclass
        }
        return null
    }

    private fun readSystemBarsRect(activity: Activity): Rect? {
        val decorView = activity.window?.decorView ?: return null
        val insets = decorView.rootWindowInsets ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            Rect(bars.left, bars.top, bars.right, bars.bottom)
        } else {
            @Suppress("DEPRECATION")
            Rect(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
            )
        }
    }

    private fun findViewByClassName(root: View, className: String): View? {
        if (root.javaClass.name == className) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i) ?: continue
                val found = findViewByClassName(child, className)
                if (found != null) return found
            }
        }
        return null
    }

    private fun findActivity(context: Context?): Activity? {
        var current = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return current as? Activity
    }

    private fun isModulePageActivity(activity: Activity): Boolean {
        if (activity.javaClass.name != ACTIVITY_CLASS) return false
        return try {
            activity.intent?.getBooleanExtra(MODULE_PAGE_EXTRA, false) == true
        } catch (_: Throwable) {
            false
        }
    }

    private fun findConvBoxFragment(activity: Activity): Any? {
        return try {
            val fm = XposedHelpers.callMethod(activity, "getSupportFragmentManager")
            val fragments = XposedHelpers.callMethod(fm, "getFragments") as? List<*> ?: return null
            for (f in fragments) {
                if (f == null) continue
                val v = try {
                    XposedHelpers.callMethod(f, "getView") as? View
                } catch (_: Throwable) {
                    null
                } ?: continue
                if (findOfficialListView(activity, v) != null) return f
            }
            null
        } catch (t: Throwable) {
            HookTrace.error("$TAG findConvBoxFragment error: ${HookTrace.describeThrowable(t)}")
            null
        }
    }

    private fun onFragmentReady(fragment: Any) {
        val activity = try {
            XposedHelpers.callMethod(fragment, "getActivity") as? Activity
        } catch (_: Throwable) {
            null
        } ?: return
        val root = try {
            XposedHelpers.callMethod(fragment, "getView") as? View
        } catch (_: Throwable) {
            null
        } ?: return

        val isModulePage = try {
            activity.intent?.getBooleanExtra(MODULE_PAGE_EXTRA, false) == true
        } catch (_: Throwable) {
            false
        }
        if (!isModulePage) {
            HookTrace.debug { "$TAG skip official ConvBox page (not module group assistant)" }
            return
        }

        val existing = activeRecyclerView
        if (existing != null && existing.context === activity && activeFragment === fragment) {
            return
        }

        try {
            XposedHelpers.callMethod(fragment, "setMMTitle", VIRTUAL_TITLE)
        } catch (t: Throwable) {
            HookTrace.error("$TAG setMMTitle error: ${HookTrace.describeThrowable(t)}")
        }
        try {
            XposedHelpers.callMethod(fragment, "removeOptionMenu", 0)
        } catch (_: Throwable) {
        }

        val listView = findOfficialListView(activity, root) ?: run {
            HookTrace.error("$TAG onFragmentReady: official ListView not found")
            return
        }
        val parent = listView.parent as? ViewGroup ?: run {
            HookTrace.error("$TAG onFragmentReady: ListView parent is not ViewGroup")
            return
        }

        val emptyView = findOfficialEmptyView(activity, root)
        if (emptyView != null && emptyView !== listView) {
            try {
                (emptyView.parent as? ViewGroup)?.removeView(emptyView)
            } catch (_: Throwable) {
            }
        }

        val lp = listView.layoutParams
        val index = parent.indexOfChild(listView)
        parent.removeView(listView)

        val rv = object : RecyclerView(activity) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    try {
                        XposedHelpers.setIntField(fragment, "x_down", ev.rawX.toInt())
                        XposedHelpers.setIntField(fragment, "y_down", ev.rawY.toInt())
                    } catch (_: Throwable) {
                    }
                }
                return super.dispatchTouchEvent(ev)
            }
        }
        rv.layoutManager = LinearLayoutManager(activity)
        try {
            rv.setBackgroundColor(Color.parseColor("#" + AppSaveInfo.helperColorInfo(activity)))
        } catch (_: Throwable) {
        }

        val adapter = ChatRoomRecyclerViewAdapter(activity)
        adapter.setOnItemActionListener(object : ChatRoomRecyclerViewAdapter.OnItemActionListener {
            override fun onItemClick(view: View, relativePosition: Int, chatInfoModel: io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel) {
                openConversation(activity, chatInfoModel)
            }

            override fun onItemLongClick(view: View, relativePosition: Int, chatInfoModel: io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel): Boolean {
                return showOfficialConversationMenu(activity, fragment, view, relativePosition, chatInfoModel.field_username.toString())
            }
        })
        try {
            adapter.data = PlayVirtualConversationHook.getChatRoomListSnapshot()
        } catch (t: Throwable) {
            HookTrace.error("$TAG load data error: ${HookTrace.describeThrowable(t)}")
        }
        rv.adapter = adapter

        val insertIndex = if (index < 0) parent.childCount else minOf(index, parent.childCount)
        if (lp != null) {
            parent.addView(rv, insertIndex, lp)
        } else {
            parent.addView(rv, insertIndex, ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }

        activeFragment = fragment
        activeRecyclerView = rv
        activeAdapter = adapter
        HookTrace.debug {
            "$TAG inject success activity=${activity.javaClass.name} parent=${parent.javaClass.name} " +
                    "index=$insertIndex list=${adapter.data.size} lp=${lp?.javaClass?.simpleName}"
        }
    }

    private fun findOfficialListView(activity: Activity, root: View): ListView? {
        val id = try {
            activity.resources.getIdentifier("t2t", "id", activity.packageName)
        } catch (_: Throwable) {
            0
        }
        if (id != 0) {
            val v = root.findViewById<View>(id)
            if (v is ListView) return v
        }
        return findFirstListView(root)
    }

    private fun findOfficialEmptyView(activity: Activity, root: View): View? {
        val id = try {
            activity.resources.getIdentifier("eri", "id", activity.packageName)
        } catch (_: Throwable) {
            0
        }
        if (id != 0) {
            val v = root.findViewById<View>(id)
            if (v != null) return v
        }
        return null
    }

    private fun findFirstListView(view: View): ListView? {
        if (view is ListView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findFirstListView(view.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    /**
     * 复用官方 ConvBox 会话条目长按菜单，并补上「置顶聊天/取消置顶」。
     *
     * 官方链路（Play 源码）：
     *   s0.onItemLongClick -> fragment.talker/conversation
     *                      -> new fw5.s0(context).g(view, pos, id, new p0(s0, pos), new r0(s0), x_down, y_down)
     */
    private fun showOfficialConversationMenu(activity: Activity, fragment: Any, anchor: View, position: Int, username: String): Boolean {
        return try {
            val cl = RuntimeInfo.classloader
            val storage = XposedHelpers.callMethod(
                    XposedHelpers.callStaticMethod(XposedHelpers.findClass("c61.h9", cl), "b"), "s")
            val conversation = XposedHelpers.callMethod(storage, "p", username)
            if (conversation == null) {
                HookTrace.debug { "$TAG longPress: conversation not found username=$username" }
                return false
            }
            XposedHelpers.setObjectField(fragment, "talker", username)
            XposedHelpers.setObjectField(fragment, "conversation", conversation)

            try {
                var x = XposedHelpers.getIntField(fragment, "x_down")
                var y = XposedHelpers.getIntField(fragment, "y_down")
                if (x <= 0 || y <= 0) {
                    val loc = IntArray(2)
                    anchor.getLocationOnScreen(loc)
                    x = loc[0] + anchor.width / 2
                    y = loc[1] + anchor.height / 2
                    XposedHelpers.setIntField(fragment, "x_down", x)
                    XposedHelpers.setIntField(fragment, "y_down", y)
                }
            } catch (_: Throwable) {
            }

            val s0Class = XposedHelpers.findClass("com.tencent.mm.ui.conversation.s0", cl)
            val s0 = XposedHelpers.newInstance(s0Class, fragment)
            val p0 = XposedHelpers.newInstance(
                    XposedHelpers.findClass("com.tencent.mm.ui.conversation.p0", cl), s0, position)
            val r0 = XposedHelpers.newInstance(
                    XposedHelpers.findClass("com.tencent.mm.ui.conversation.r0", cl), s0)
            val listenerClass = XposedHelpers.findClass("gl5.u4", cl)
            val menuSelectedListener = Proxy.newProxyInstance(
                    listenerClass.classLoader ?: cl, arrayOf<Class<*>>(listenerClass),
                    object : InvocationHandler {
                        override fun invoke(proxy: Any?, method: Method, args: Array<out Any?>?): Any? {
                            if (method.name == "onMMMenuItemSelected") {
                                val item = args?.getOrNull(0) as? MenuItem
                                if (item?.itemId == MENU_ITEM_PIN) {
                                    toggleConversationPin(username)
                                    return null
                                }
                                return try {
                                    val invokeArgs: Array<Any?> = if (args == null) emptyArray() else Array(args.size) { args[it] }
                                    method.invoke(r0, *invokeArgs)
                                } catch (t: Throwable) {
                                    HookTrace.error("$TAG delegate official menu item error: ${HookTrace.describeThrowable(t)}")
                                    null
                                }
                            }
                            return when (method.name) {
                                "equals" -> proxy === args?.getOrNull(0)
                                "hashCode" -> System.identityHashCode(proxy)
                                "toString" -> "PlayConvBoxMenuItemSelectedProxy"
                                else -> null
                            }
                        }
                    })
            val popup = XposedHelpers.newInstance(XposedHelpers.findClass("fw5.s0", cl), activity)
            val xDown = try { XposedHelpers.getIntField(fragment, "x_down") } catch (_: Throwable) { 0 }
            val yDown = try { XposedHelpers.getIntField(fragment, "y_down") } catch (_: Throwable) { 0 }
            XposedHelpers.callMethod(popup, "g", anchor, position, 0L, p0, menuSelectedListener, xDown, yDown)
            HookTrace.debug { "$TAG longPress official menu shown username=$username pos=$position x=$xDown y=$yDown" }
            true
        } catch (t: Throwable) {
            HookTrace.error("$TAG showOfficialConversationMenu error: ${HookTrace.describeThrowable(t)}")
            false
        }
    }

    private fun hookConvBoxMenuItem() {
        try {
            val r0Class = XposedHelpers.findClass("com.tencent.mm.ui.conversation.r0", RuntimeInfo.classloader)
            XposedHelpers.findAndHookMethod(r0Class, "onMMMenuItemSelected",
                    MenuItem::class.java, Int::class.javaPrimitiveType, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val menu = param.args.getOrNull(0) as? MenuItem
                        HookTrace.debug { "$TAG official menu item selected id=${menu?.itemId} title=${menu?.title}" }
                    } catch (_: Throwable) {
                    }
                    scheduleRefresh(200L)
                    PlayVirtualConversationHook.scheduleFullRefresh()
                }
            })
            HookTrace.debug { "$TAG hookConvBoxMenuItem success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookConvBoxMenuItem failed: ${HookTrace.describeThrowable(t)}")
        }
        try {
            val q0Class = XposedHelpers.findClass("com.tencent.mm.ui.conversation.q0", RuntimeInfo.classloader)
            XposedHelpers.findAndHookMethod(q0Class, "run", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    HookTrace.debug { "$TAG official menu confirm run() -> refresh" }
                    scheduleRefresh(120L)
                    PlayVirtualConversationHook.scheduleFullRefresh()
                }
            })
            HookTrace.debug { "$TAG hookConvBoxConfirm success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookConvBoxConfirm failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun hookConvBoxMenuSupplement() {
        try {
            val cl = RuntimeInfo.classloader
            val p0Class = XposedHelpers.findClass("com.tencent.mm.ui.conversation.p0", cl)
            XposedHelpers.findAndHookMethod(p0Class, "onCreateContextMenu",
                    ContextMenu::class.java, View::class.java, ContextMenu.ContextMenuInfo::class.java,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                supplementPinMenuItem(param)
                            } catch (t: Throwable) {
                                HookTrace.error("$TAG supplementPinMenuItem error: ${HookTrace.describeThrowable(t)}")
                            }
                        }
                    })
            HookTrace.debug { "$TAG hookConvBoxMenuSupplement success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookConvBoxMenuSupplement failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun supplementPinMenuItem(param: XC_MethodHook.MethodHookParam) {
        val menu = param.args.getOrNull(0) as? ContextMenu ?: return
        val fragment = activeFragment ?: return
        val username = try {
            XposedHelpers.getObjectField(fragment, "talker") as? String ?: ""
        } catch (_: Throwable) {
            ""
        }
        if (username.isEmpty()) return
        val pinned = isConversationPinned(username)
        val pinTitle = if (pinned) "取消置顶" else "置顶聊天"

        val existing = ArrayList<Triple<Int, Int, CharSequence>>()
        val size = menu.size()
        for (i in 0 until size) {
            val mi = menu.getItem(i) ?: continue
            val title = try {
                mi.title ?: ""
            } catch (_: Throwable) {
                ""
            }
            HookTrace.debug { "$TAG p0 menu item id=${mi.itemId} group=${mi.groupId} title=$title" }
            if (mi.itemId == MENU_ITEM_PIN) continue
            existing.add(Triple(mi.groupId, mi.itemId, title))
        }
        val pinGroupId = existing.firstOrNull { it.second == 3 || it.second == 4 }?.first ?: 0
        menu.clear()
        var pinAdded = false
        for (entry in existing) {
            menu.add(entry.first, entry.second, 0, entry.third)
            if (!pinAdded && (entry.second == 1 || entry.second == 2)) {
                menu.add(pinGroupId, MENU_ITEM_PIN, 0, pinTitle)
                pinAdded = true
            }
        }
        if (!pinAdded) {
            menu.add(pinGroupId, MENU_ITEM_PIN, 0, pinTitle)
        }
        HookTrace.debug { "$TAG menu supplemented username=$username pinned=$pinned items=${menu.size()}" }
    }

    private fun isConversationPinned(username: String): Boolean {
        return try {
            val cl = RuntimeInfo.classloader
            val storage = XposedHelpers.callMethod(
                    XposedHelpers.callStaticMethod(XposedHelpers.findClass("c61.h9", cl), "b"), "s")
            val pinned = XposedHelpers.callMethod(storage, "K", username) as? Boolean
            if (pinned != null) return pinned
            val conv = XposedHelpers.callMethod(storage, "p", username)
            if (conv != null) {
                val byMethod = try {
                    XposedHelpers.callMethod(conv, "h2") as? Boolean
                } catch (_: Throwable) {
                    null
                }
                if (byMethod != null) return byMethod
                val flag = (XposedHelpers.callMethod(conv, "H0") as? Long) ?: 0L
                return (flag and CONVERSATION_FLAG_PINNED) != 0L
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    private fun toggleConversationPin(username: String) {
        try {
            val cl = RuntimeInfo.classloader
            val storage = XposedHelpers.callMethod(
                    XposedHelpers.callStaticMethod(XposedHelpers.findClass("c61.h9", cl), "b"), "s")
            val conv = XposedHelpers.callMethod(storage, "p", username)
            if (conv == null) {
                HookTrace.error("$TAG toggleConversationPin: conversation not found username=$username")
                return
            }
            val wasPinned = isConversationPinned(username)
            if (wasPinned) {
                XposedHelpers.callMethod(storage, "V", username)
            } else {
                XposedHelpers.callMethod(storage, "S", username)
            }
            HookTrace.debug { "$TAG toggleConversationPin username=$username wasPinned=$wasPinned now=${!wasPinned}" }
            scheduleRefresh(120L)
            PlayVirtualConversationHook.scheduleFullRefresh()
        } catch (t: Throwable) {
            HookTrace.error("$TAG toggleConversationPin error: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun openConversation(activity: Activity, chatInfoModel: io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel) {
        try {
            val username = chatInfoModel.field_username.toString()
            if (chatInfoModel.field_attrflag.and(0x200000) == 0x200000) {
                val intent = Intent(activity, RuntimeInfo.classloader.loadClass("com.tencent.mm.ui.conversation.EnterpriseConversationUI"))
                intent.putExtra("enterprise_biz_name", username)
                intent.putExtra("enterprise_biz_display_name", chatInfoModel.nickname)
                intent.putExtra("enterprise_from_scene", 1)
                activity.startActivity(intent)
                return
            }
            val bundle = Bundle()
            bundle.putInt("specific_chat_from_scene", 7)
            bundle.putInt("KOpenArticleSceneFromScene", 93)
            bundle.putInt("chat_from_scene_for_group_chats", 3)
            bundle.putInt("Main_IndexInSessionList", 0)
            bundle.putInt("Main_UnreadCount", chatInfoModel.unReadCount)
            bundle.putInt("chat_from_scene", 0)
            XposedHelpers.callMethod(activity, "startChatting", username, bundle, true)
            HookTrace.debug { "$TAG startChatting username=$username" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG openConversation error: ${HookTrace.describeThrowable(t)}")
        }
    }
}