package io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.newversion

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
import android.widget.PopupMenu
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.ChatRoomRecyclerViewAdapter
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe.CnGroupAssistantSwipeMenu
import io.github.skycofthel.wechat_group_helper.wechat.plugins.HookTrace
import io.github.skycofthel.wechat_group_helper.wechat.plugins.RuntimeInfo
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.message.MessageFactory
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * 群助手二级页面（独立 Activity 方案）。
 *
 * 不再把模块自己的 View 挂到 LauncherUI 层级上盖住主页（那是「消息盒子」式覆盖层），
 * 而是直接 startActivity 打开微信官方已经注册好的服务号会话盒子 Activity：
 *   com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI
 * 它本身是 BaseConversationUI：
 *   - 官方标题栏 + 官方返回按钮（setBackBtn -> finish() 回到主页）
 *   - 官方转场动画、系统返回键/swipe back 行为
 *   - 点列表项后走官方 startChatting(username, bundle, true)，聊天页在同一 Activity 内滑入
 *
 * 我们只做两件事：
 * 1. 在它 Fragment 的 initView() 之后，把标题改成「群助手」，把它自带的官方 ListView
 *    （服务号会话数据，R.id.odk）和空状态 TextView（R.id.dfo）从布局里摘掉，
 *    在原来的位置换上模块自己的 RecyclerView + ChatRoomRecyclerViewAdapter
 *    （数据仍来自 MessageFactory.getSpecChatRoom()：数据库完整群列表 + 官方快照文案 + 官方头像加载器）。
 * 2. 消息变化时刷新当前打开的群助手列表。
 */
object ChatRoomActivityHook {

    private const val TAG = "ChatRoomActivityHook"

    /** 微信官方已注册的服务号会话盒子 Activity（独立 Activity，带官方标题栏/返回按钮） */
    const val ACTIVITY_CLASS = "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI"

    private const val FRAGMENT_CLASS = "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI\$ConvBoxServiceConversationFmUI"

    private const val VIRTUAL_TITLE = "群助手"

    /** 官方 ConvBox 长按菜单只有 已读/未读、不显示、删除，没有「置顶聊天」；模块补的菜单项 id（避开官方 1~4） */
    private const val MENU_ITEM_PIN = 5
    private const val MENU_ITEM_MARK_UNREAD = 1
    private const val MENU_ITEM_MARK_READ = 2

    /** 微信会话 flag 里的「置顶」位：it3.b.c(conv, 4, 0L) != 0 */
    private const val CONVERSATION_FLAG_PINNED = 0x4000000000000000L

    /** 官方 ConvBox 启动时默认带的会话 username（不传 Contact_User 时官方自己也用这个默认值） */
    private const val DEFAULT_CONTACT_USER = "conversationboxservice"
    private const val MODULE_PAGE_EXTRA = "wechat_group_helper_group_assistant_page"

    @Volatile
    private var activeFragment: Any? = null

    @Volatile
    private var activeRecyclerView: RecyclerView? = null

    @Volatile
    private var activeAdapter: ChatRoomRecyclerViewAdapter? = null

    /** 仅在一次 BaseConversationUI.startChattingRunnable 同步执行期间生效，避免影响键盘/系统后续 inset 分发 */
    private val cnChatEntryGuard = object : ThreadLocal<Boolean>() {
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
        hookCnChatInsetFix()
        hookConvBoxMenuItem()
        hookConvBoxMenuSupplement()
        hookMainConversationLongPressMenu()
    }

    /**
     * 防抖刷新二级页面：新消息到达时调用，避免短时间多条消息反复查库/刷新
     */
    fun scheduleRefresh(delayMs: Long = 400L) {
        try {
            mainHandler.removeCallbacks(refreshRunnable)
            mainHandler.postDelayed(refreshRunnable, delayMs)
        } catch (t: Throwable) {
            HookTrace.error("$TAG scheduleRefresh error: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 打开群助手二级页面（虚拟会话点击时调用）
     */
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

    /**
     * 主页消息查询触发时刷新正在显示的群助手列表（由 MessageHandler 调用）
     */
    fun refreshIfActive() {
        val rv = activeRecyclerView ?: return
        val adapter = activeAdapter ?: return
        rv.post {
            try {
                if (!rv.isAttachedToWindow) return@post
                if (activeRecyclerView !== rv || activeAdapter !== adapter) return@post
                // 通知批处理已主动失效 MessageFactory 短缓存；这里用非强制模式查询，
                // 真正有变更时查一次 DB，随后 800ms 内的重复 UI 刷新直接复用新缓存。
                val data = MessageFactory.getSpecChatRoom(false)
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
                            HookTrace.debug { "$TAG active page cleared" }
                            // 二级页面在后台期间可能收到了新消息（LauncherUI 不在前台，主列表刷新被冻结/延迟），
                            // 退出二级页面回到主界面时主动走一次官方整表刷新，确保主列表的未读数/最新预览是最新的
                            VirtualConversationHook.scheduleFullRefresh()
                            HookTrace.debug { "$TAG active page cleared -> request main list refresh" }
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

    /**
     * 兜底：万一 Fragment 的 initView 没走到（或类名被改），在 Activity onResume 后再尝试一次注入。
     * 注意 onResume 声明在父类 BaseConversationUI 上，不能直接 hook ConvBoxServiceConversationUI#onResume，
     * 否则 findAndHookMethod 会抛 NoSuchMethodError。
     */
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
     * 国内版聊天页首帧导航栏 inset 修复。
     *
     * 国内版 ConvBoxServiceConversationUI 关闭了 enableEdge2Edge()，所以宿主没有 EdgeToEdgeWrapperLayout，
     * 聊天页底部避让完全依赖 BaseConversationUI 的 HomeUI.FitSystemWindowLayoutView -> ChattingUILayout.fitSystemWindows。
     * 这条链路在首次进入时晚于 ChattingUILayout 挂载、再次进入时又会被 Rect(bottom=0) 重置，导致输入栏先贴底再抬高。
     *
     * 这里只处理模块自己打开的群助手二级页（Intent extra 标记），并在 startChattingRunnable 同步执行期间：
     * 1. 把 FitSystemWindowLayoutView.fitSystemWindows 收到的 bottom=0 Rect 修正为真实系统栏 bottom；
     * 2. runnable 结束后对官方 FitSystemWindowLayoutView 补一次完整系统栏 Rect，让 ChattingUILayout 在首帧绘制前拿到 padding。
     */
    private fun hookCnChatInsetFix() {
        try {
            val baseClass = XposedHelpers.findClass(
                    "com.tencent.mm.ui.conversation.BaseConversationUI", RuntimeInfo.classloader)
            val runnableClass = XposedHelpers.findClass(
                    "com.tencent.mm.ui.conversation.c0", RuntimeInfo.classloader)
            val fitWrapperClass = XposedHelpers.findClass(
                    "com.tencent.mm.ui.HomeUI\$FitSystemWindowLayoutView", RuntimeInfo.classloader)

            XposedHelpers.findAndHookMethod(fitWrapperClass, "fitSystemWindows", Rect::class.java,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            try {
                                if (!cnChatEntryGuard.get()) return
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
                                    "$TAG cn fix wrapper fitSystemWindows bottom ${oldRect.bottom} -> ${fixed.bottom}"
                                }
                            } catch (t: Throwable) {
                                HookTrace.error("$TAG cn fix wrapper fitSystemWindows error: ${HookTrace.describeThrowable(t)}")
                            }
                        }
                    })

            XposedHelpers.findAndHookMethod(runnableClass, "a", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val activity = getBaseConversationActivity(baseClass, param.thisObject) ?: return
                        if (!isModulePageActivity(activity)) return
                        cnChatEntryGuard.set(true)
                    } catch (t: Throwable) {
                        HookTrace.error("$TAG cn chat entry before error: ${HookTrace.describeThrowable(t)}")
                    }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val active = cnChatEntryGuard.get()
                    try {
                        if (!active) return
                        val activity = getBaseConversationActivity(baseClass, param.thisObject) ?: return
                        if (!isModulePageActivity(activity)) return
                        val realRect = readSystemBarsRect(activity)
                        if (realRect == null) {
                            HookTrace.debug { "$TAG cn chat entry no system bars inset" }
                            return
                        }
                        val decorView = activity.window?.decorView
                        val wrapper = if (decorView != null) {
                            findViewByClassName(decorView, "com.tencent.mm.ui.HomeUI\$FitSystemWindowLayoutView")
                        } else {
                            null
                        }
                        if (wrapper == null) {
                            HookTrace.debug { "$TAG cn chat entry fit wrapper not found" }
                            return
                        }
                        XposedHelpers.callMethod(wrapper, "fitSystemWindows", realRect)
                        HookTrace.debug { "$TAG cn chat entry apply wrapper insets rect=$realRect" }
                    } catch (t: Throwable) {
                        HookTrace.error("$TAG cn chat entry after error: ${HookTrace.describeThrowable(t)}")
                    } finally {
                        cnChatEntryGuard.set(false)
                    }
                }
            })

            HookTrace.debug { "$TAG hookCnChatInsetFix success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookCnChatInsetFix failed: ${HookTrace.describeThrowable(t)}")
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

        // 已经注入过（同一 Activity）就不重复注入
        val existing = activeRecyclerView
        if (existing != null && existing.context === activity && activeFragment === fragment) {
            return
        }

        // 标题：复用官方 MMFragment.setMMTitle(String)，不再显示服务号相关标题
        try {
            XposedHelpers.callMethod(fragment, "setMMTitle", VIRTUAL_TITLE)
        } catch (t: Throwable) {
            HookTrace.error("$TAG setMMTitle error: ${HookTrace.describeThrowable(t)}")
        }
        // 去掉官方在服务号会话盒子上加的那个「更多」菜单（打开的是服务号消息盒子设置，不是群助手需要的）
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

        // 摘掉官方空状态 TextView，避免 official adapter 回调 setShowView 时把它又显示出来
        val emptyView = findOfficialEmptyView(activity, root)
        if (emptyView != null && emptyView !== listView) {
            try {
                (emptyView.parent as? ViewGroup)?.removeView(emptyView)
            } catch (_: Throwable) {
            }
        }

        val lp = listView.layoutParams
        val index = parent.indexOfChild(listView)
        // 把官方 ListView 从布局里摘掉：它的 adapter 还在后台刷新服务号数据，但不会再显示/占位，
        // 也不会和我们的列表抢触摸事件
        parent.removeView(listView)

        // 和官方列表一样记录手指按下的屏幕坐标，官方长按菜单 yz5.t0 用它来定位弹窗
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

        val swipeMenu = try {
            CnGroupAssistantSwipeMenu(activity)
        } catch (t: Throwable) {
            HookTrace.error("$TAG create CnGroupAssistantSwipeMenu failed: ${HookTrace.describeThrowable(t)}")
            null
        }
        val adapter = ChatRoomRecyclerViewAdapter(activity, swipeMenu)
        adapter.setOnItemActionListener(object : ChatRoomRecyclerViewAdapter.OnItemActionListener {
            override fun onItemClick(view: View, relativePosition: Int, chatInfoModel: io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel) {
                openConversation(activity, chatInfoModel)
            }

            override fun onItemLongClick(view: View, relativePosition: Int, chatInfoModel: io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel): Boolean {
                return showOfficialConversationMenu(activity, fragment, view, relativePosition, chatInfoModel.field_username.toString())
            }

            override fun onSwipeToggleRead(relativePosition: Int, chatInfoModel: io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel, markAsRead: Boolean) {
                toggleConversationReadUnread(activity, fragment, chatInfoModel.field_username.toString(), markAsRead)
            }
        })
        try {
            adapter.data = MessageFactory.getSpecChatRoom(true)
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
            activity.resources.getIdentifier("odk", "id", activity.packageName)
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
            activity.resources.getIdentifier("dfo", "id", activity.packageName)
        } catch (_: Throwable) {
            0
        }
        if (id != 0) {
            val v = root.findViewById<View>(id)
            if (v is TextView) return v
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
     * 复用官方 ConvBox 会话条目的长按菜单，并补上官方 ConvBox 菜单里没有的「置顶聊天」。
     *
     * 官方链路（见 targe/conversation/s0.java、p0.java、r0.java）：
     *   s0.onItemLongClick -> 设置 fragment.talker / fragment.conversation
     *                      -> new yz5.t0(context).g(view, pos, id, p0, r0, x_down, y_down)
     * 官方 p0 的菜单项：id1/2 标为未读/已读，id3 不显示该聊天，id4 删除该聊天（没有置顶）。
     * 我们额外通过 p0.onCreateContextMenu 的 after hook 插入 id=5「置顶聊天/取消置顶」，
     * 点击后走官方会话存储 n4.V(username) / n4.X(m4)（setPlacedTop / unSetPlacedTop），
     * 其余菜单项仍由官方 r0 处理。
     */
    private fun showOfficialConversationMenu(activity: Activity, fragment: Any, anchor: View, position: Int, username: String): Boolean {
        return try {
            val cl = RuntimeInfo.classloader
            // o61.i9.b().s() -> 官方会话存储 n4；n4.q(username) -> m4 会话对象
            val storage = XposedHelpers.callMethod(
                    XposedHelpers.callStaticMethod(XposedHelpers.findClass("o61.i9", cl), "b"), "s")
            val conversation = XposedHelpers.callMethod(storage, "q", username)
            if (conversation == null) {
                HookTrace.debug { "$TAG longPress: conversation not found username=$username" }
                return false
            }
            XposedHelpers.setObjectField(fragment, "talker", username)
            XposedHelpers.setObjectField(fragment, "conversation", conversation)

            // x_down/y_down 兜底：没有收到触摸坐标时用条目中心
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
            // 官方 r0 只处理 id 1~4；用代理包一层，把补上的 id=5「置顶聊天」拦截到官方置顶存储方法，
            // 其余菜单项原样交给官方 r0.onMMMenuItemSelected
            val y4Class = XposedHelpers.findClass("wo5.y4", cl)
            val menuSelectedListener = Proxy.newProxyInstance(
                    y4Class.classLoader ?: cl, arrayOf<Class<*>>(y4Class),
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
                                "toString" -> "ConvBoxMenuItemSelectedProxy"
                                else -> null
                            }
                        }
                    })
            val popup = XposedHelpers.newInstance(XposedHelpers.findClass("yz5.t0", cl), activity)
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

    /**
     * 国内版二级页左滑达到官方阈值后的已读/未读动作。
     *
     * 复用官方长按菜单同一个 r0.onMMMenuItemSelected：
     *   id=1 标为未读，id=2 标为已读（见 targe/conversation/p0.java、r0.java）
     * 动作结束后 hookConvBoxMenuItem 的 after hook 会刷新二级页与主界面。
     */
    private fun toggleConversationReadUnread(activity: Activity, fragment: Any, username: String, markAsRead: Boolean) {
        try {
            val cl = RuntimeInfo.classloader
            val storage = XposedHelpers.callMethod(
                    XposedHelpers.callStaticMethod(XposedHelpers.findClass("o61.i9", cl), "b"), "s")
            val conversation = XposedHelpers.callMethod(storage, "q", username)
            if (conversation == null) {
                HookTrace.error("$TAG swipe toggle read: conversation not found username=$username")
                return
            }
            XposedHelpers.setObjectField(fragment, "talker", username)
            XposedHelpers.setObjectField(fragment, "conversation", conversation)

            val s0Class = XposedHelpers.findClass("com.tencent.mm.ui.conversation.s0", cl)
            val s0 = XposedHelpers.newInstance(s0Class, fragment)
            val r0 = XposedHelpers.newInstance(
                    XposedHelpers.findClass("com.tencent.mm.ui.conversation.r0", cl), s0)
            val menuItem = PopupMenu(activity, null).menu.add(
                    0, if (markAsRead) MENU_ITEM_MARK_READ else MENU_ITEM_MARK_UNREAD, 0, "")
            XposedHelpers.callMethod(r0, "onMMMenuItemSelected", menuItem, 0)
            HookTrace.debug { "$TAG swipe toggle read ok username=$username markAsRead=$markAsRead" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG toggleConversationReadUnread error: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 官方长按菜单点击后（置顶/取消置顶、删除/不显示、标已读/未读）刷新二级页面与主界面。
     * 菜单动作本身由官方 r0.onMMMenuItemSelected 完成，这里只在动作结束后补一次刷新。
     */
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
                    VirtualConversationHook.scheduleFullRefresh()
                }
            })
            HookTrace.debug { "$TAG hookConvBoxMenuItem success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookConvBoxMenuItem failed: ${HookTrace.describeThrowable(t)}")
        }
        // 官方菜单里「不显示该聊天」会先弹确认框，真正执行在确认后的 q0.run() 里，
        // 这里补一次刷新，保证操作后置灰/列表立刻更新
        try {
            val q0Class = XposedHelpers.findClass("com.tencent.mm.ui.conversation.q0", RuntimeInfo.classloader)
            XposedHelpers.findAndHookMethod(q0Class, "run", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    HookTrace.debug { "$TAG official menu confirm run() -> refresh" }
                    scheduleRefresh(120L)
                    VirtualConversationHook.scheduleFullRefresh()
                }
            })
            HookTrace.debug { "$TAG hookConvBoxConfirm success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookConvBoxConfirm failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 官方 ConvBox 的 p0 菜单只有：标为已读/未读、不显示该聊天、删除该聊天，缺少「置顶聊天」。
     * 这里在官方 p0.onCreateContextMenu 执行完后，往它构造好的 ContextMenu 里插入
     * 「置顶聊天/取消置顶」项（id=5，排在已读/未读之后），菜单其他项保持官方原样。
     */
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

        // 取出官方已添加的菜单项，按原顺序放回，在 已读/未读 后面插入置顶项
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
                    XposedHelpers.callStaticMethod(XposedHelpers.findClass("o61.i9", cl), "b"), "s")
            val conv = XposedHelpers.callMethod(storage, "q", username) ?: return false
            val flag = (XposedHelpers.callMethod(conv, "F0") as? Long) ?: 0L
            (flag and CONVERSATION_FLAG_PINNED) != 0L
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * 置顶/取消置顶：直接调用微信官方会话存储 n4 的置顶方法
     *   n4.V(username) = setPlacedTop
     *   n4.X(m4)       = unSetPlacedTop
     * 它们内部会更新 rconversation.flag 的置顶位并发会话变更通知，主列表/二级页随之刷新。
     */
    private fun toggleConversationPin(username: String) {
        try {
            val cl = RuntimeInfo.classloader
            val storage = XposedHelpers.callMethod(
                    XposedHelpers.callStaticMethod(XposedHelpers.findClass("o61.i9", cl), "b"), "s")
            val conv = XposedHelpers.callMethod(storage, "q", username)
            if (conv == null) {
                HookTrace.error("$TAG toggleConversationPin: conversation not found username=$username")
                return
            }
            val flag = (XposedHelpers.callMethod(conv, "F0") as? Long) ?: 0L
            val wasPinned = (flag and CONVERSATION_FLAG_PINNED) != 0L
            if (wasPinned) {
                XposedHelpers.callMethod(storage, "X", conv)
            } else {
                XposedHelpers.callMethod(storage, "V", username)
            }
            HookTrace.debug { "$TAG toggleConversationPin username=$username wasPinned=$wasPinned now=${!wasPinned}" }
            scheduleRefresh(120L)
            VirtualConversationHook.scheduleFullRefresh()
        } catch (t: Throwable) {
            HookTrace.error("$TAG toggleConversationPin error: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 主页会话列表的长按菜单是官方 ConversationLongClickListener（com.tencent.mm.ui.conversation.x3）。
     * 长按虚拟「群助手」入口时，官方会弹出完整会话菜单（标为已读/未读、置顶聊天、不显示该聊天、删除该聊天）；
     * 群助手是聚合入口，不需要前两项，这里在官方菜单构造完后只保留「不显示该聊天」和「删除该聊天」。
     * 点击后的动作由 v3.onMMMenuItemSelected 处理，对虚拟会话改成隐藏入口（有新群消息时再恢复）。
     */
    private fun hookMainConversationLongPressMenu() {
        try {
            val cl = RuntimeInfo.classloader
            val x3Class = XposedHelpers.findClass("com.tencent.mm.ui.conversation.x3", cl)
            XposedHelpers.findAndHookMethod(x3Class, "onCreateContextMenu",
                    ContextMenu::class.java, View::class.java, ContextMenu.ContextMenuInfo::class.java,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                val talker = getMainLongPressTalker(param.thisObject)
                                if (talker != VirtualConversationHook.VIRTUAL_USERNAME) return
                                val menu = param.args.getOrNull(0) as? ContextMenu ?: return
                                val size = menu.size()
                                val desc = ArrayList<String>()
                                for (i in 0 until size) {
                                    val mi = menu.getItem(i) ?: continue
                                    desc.add("${mi.itemId}:${mi.title}")
                                }
                                HookTrace.debug { "$TAG main menu before filter: $desc" }
                                // 去掉第一、第二个菜单项（标为已读/未读、置顶聊天），保留后面的不显示/删除
                                val removeIds = ArrayList<Int>()
                                val removeCount = minOf(2, size)
                                for (i in 0 until removeCount) {
                                    val mi = menu.getItem(i) ?: continue
                                    removeIds.add(mi.itemId)
                                }
                                for (id in removeIds) {
                                    menu.removeItem(id)
                                }
                                val after = ArrayList<String>()
                                for (i in 0 until menu.size()) {
                                    val mi = menu.getItem(i) ?: continue
                                    after.add("${mi.itemId}:${mi.title}")
                                }
                                HookTrace.debug { "$TAG main menu after filter: $after" }
                            } catch (t: Throwable) {
                                HookTrace.error("$TAG filter main virtual menu error: ${HookTrace.describeThrowable(t)}")
                            }
                        }
                    })

            // 虚拟会话点「不显示该聊天 / 删除该聊天」时，不让官方去操作不存在的数据库会话，
            // 改为把主页群助手入口隐藏（有新群消息时自动恢复）
            val v3Class = XposedHelpers.findClass("com.tencent.mm.ui.conversation.v3", cl)
            XposedHelpers.findAndHookMethod(v3Class, "onMMMenuItemSelected",
                    MenuItem::class.java, Int::class.javaPrimitiveType, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            try {
                                val x3 = getMainLongPressOwner(param.thisObject, x3Class) ?: return
                                val talker = getMainLongPressTalker(x3)
                                if (talker != VirtualConversationHook.VIRTUAL_USERNAME) return
                                val item = param.args.getOrNull(0) as? MenuItem
                                val title = try { item?.title?.toString() ?: "" } catch (_: Throwable) { "" }
                                HookTrace.debug { "$TAG main virtual menu selected id=${item?.itemId} title=$title -> hide entry" }
                                param.result = null
                                VirtualConversationHook.hideVirtualEntry("main menu: $title")
                            } catch (t: Throwable) {
                                HookTrace.error("$TAG main virtual menu selected error: ${HookTrace.describeThrowable(t)}")
                            }
                        }
                    })
            HookTrace.debug { "$TAG hookMainConversationLongPressMenu success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookMainConversationLongPressMenu failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun getMainLongPressTalker(x3: Any?): String? {
        if (x3 == null) return null
        for (name in arrayOf("g", "f236698g")) {
            try {
                val value = XposedHelpers.getObjectField(x3, name) as? String
                if (value == VirtualConversationHook.VIRTUAL_USERNAME) return value
            } catch (_: Throwable) {
            }
        }
        return try {
            for (field in x3.javaClass.declaredFields) {
                if (field.type == String::class.java) {
                    field.isAccessible = true
                    val value = field.get(x3) as? String
                    if (value == VirtualConversationHook.VIRTUAL_USERNAME) return value
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun getMainLongPressOwner(v3: Any?, x3Class: Class<*>): Any? {
        if (v3 == null) return null
        for (name in arrayOf("d", "f236645d")) {
            try {
                val value = XposedHelpers.getObjectField(v3, name)
                if (x3Class.isInstance(value)) return value
            } catch (_: Throwable) {
            }
        }
        return try {
            for (field in v3.javaClass.declaredFields) {
                if (x3Class.isAssignableFrom(field.type)) {
                    field.isAccessible = true
                    val value = field.get(v3)
                    if (value != null) return value
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 点群聊：走官方 BaseConversationUI.startChatting(username, bundle, true)
     * （ConvBoxServiceConversationUI 是 BaseConversationUI 的子类，官方服务号会话盒子点条目也是这么做的），
     * 聊天页会在同一个 Activity 内滑入，返回键回到群助手列表。
     */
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