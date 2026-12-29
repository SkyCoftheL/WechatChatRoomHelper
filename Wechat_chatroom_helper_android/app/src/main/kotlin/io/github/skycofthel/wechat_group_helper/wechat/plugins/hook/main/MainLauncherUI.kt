package io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.main

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.*
import io.github.skycofthel.wechat_group_helper.LogUtils
import io.github.skycofthel.wechat_group_helper.PageType
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.ChatRoomViewPresenter
import io.github.skycofthel.wechat_group_helper.wechat.plugins.HookTrace
import io.github.skycofthel.wechat_group_helper.wechat.plugins.RuntimeInfo
import io.github.skycofthel.wechat_group_helper.wechat.plugins.classparser.ConversationReflectFunction
import io.github.skycofthel.wechat_group_helper.wechat.plugins.classparser.WXObject
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.adapter.MainAdapter
import io.github.skycofthel.wechat_group_helper.wechat.utils.findViewByClassName
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.XposedHelpers.findAndHookMethod
import java.lang.reflect.Modifier

@SuppressLint("StaticFieldLeak")
/**
 * Created by Mr.Zdy on 2018/4/1.
 */
object MainLauncherUI {

    var NOTIFY_MAIN_LAUNCHER_UI_LIST_VIEW_FLAG = false
    lateinit var launcherUI: Activity
    var container: ViewGroup? = null

    fun executeHook() {
        findAndHookMethod(Activity::class.java, WXObject.MainUI.M.OnCreate, Bundle::class.java, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                try {
                    val activity = param.thisObject as? Activity ?: return
                    if (activity.javaClass.name != WXObject.MainUI.C.LauncherUI) return
                    HookTrace.debug { "MainLauncherUI, onCreate" }
                    // 微信启动后可能换过自己的 handler，这里再装一次
                    HookTrace.installCrashLogger()

                    launcherUI = activity

                    // 群助手二级页面已改为独立 Activity（微信官方 ConvBoxServiceConversationUI），
                    // 不再把模块 View 挂到 LauncherUI 层级上盖住主页，也不再创建覆盖层 Presenter。
                    RuntimeInfo.chatRoomViewPresenter = null
                    HookTrace.debug { "MainLauncherUI, overlay mount disabled, chat room list uses ConvBox Activity" }
                } catch (t: Throwable) {
                    HookTrace.error("MainLauncherUI, onCreate hook error: ${HookTrace.describeThrowable(t)}")
                }
            }
        })

        /**
         * hook 按下返回键 修改返回键逻辑
         */
        findAndHookMethod(WXObject.MainUI.C.LauncherUI, RuntimeInfo.classloader,
                WXObject.MainUI.M.DispatchKeyEventOfLauncherUI, KeyEvent::class.java, object : XC_MethodHook() {
            @Throws(Throwable::class)
            override fun beforeHookedMethod(param: MethodHookParam) {
                hookDispatchKeyEvent(param)
            }
        })

        /**
         * hook 关闭聊天窗口和开启聊天窗口时 改变页面状态
         */
        findAndHookMethod(WXObject.MainUI.C.LauncherUI, RuntimeInfo.classloader,
                WXObject.MainUI.M.StartChattingOfLauncherUI, String::class.java, Bundle::class.java, Boolean::class.java,
                object : XC_MethodHook() {
                    @Throws(Throwable::class)
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        LogUtils.log("MainLauncherUI, startChatting")
                        if (RuntimeInfo.currentPage == PageType.CHAT_ROOMS) RuntimeInfo.currentPage = PageType.CHATTING_WITH_CHAT_ROOMS

                        if (AppSaveInfo.autoCloseInfo()) {
                            if (RuntimeInfo.currentPage == PageType.CHATTING_WITH_CHAT_ROOMS) RuntimeInfo.chatRoomViewPresenter?.dismiss()
                        }
                    }
                })

        findAndHookMethod(WXObject.MainUI.C.LauncherUI, RuntimeInfo.classloader,
                WXObject.MainUI.M.CloseChattingOfLauncherUI, Boolean::class.java,
                object : XC_MethodHook() {
                    @Throws(Throwable::class)
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        LogUtils.log("MainLauncherUI, closeChatting")
                        if (RuntimeInfo.currentPage == PageType.CHATTING_WITH_CHAT_ROOMS) {
                            if (RuntimeInfo.chatRoomViewPresenter?.isShowing == true)
                                RuntimeInfo.currentPage = PageType.CHAT_ROOMS
                            else RuntimeInfo.currentPage = PageType.MAIN
                        }
                    }

                })

        try {
            findAndHookMethod(ConversationReflectFunction.conversationListView,
                    WXObject.Adapter.M.SetActivity,
                    XposedHelpers.findClass(WXObject.MainUI.C.MMFragmentActivity, RuntimeInfo.classloader), object : XC_MethodHook() {

                override fun afterHookedMethod(param: MethodHookParam) {

                    val adapter = param.args[0]
                    MainAdapter.listView = param.thisObject as ListView

                    val chatRoomViewPresenter = RuntimeInfo.chatRoomViewPresenter ?: return

                    if (chatRoomViewPresenter.isStarted()) return

                    chatRoomViewPresenter.setAdapter(adapter)

                    chatRoomViewPresenter.start()
                }
            })

        } catch (e: Throwable) {
            e.printStackTrace()
        }

    }

    private var detectAttempt = 0

    /**
     * 通过 Activity 的 LauncherUI 的DecorView 来获取子元素FitSystemWindowLayoutView 来添加群助手View
     */
    private fun handleDetectFitWindowView(activity: Activity) {
        try {
            if (activity.isDestroyed || activity.isFinishing) return
            val decorView = activity.window.decorView as ViewGroup?

            val fitSystemView = decorView?.findViewByClassName(WXObject.MainUI.C.FitSystemWindowLayoutView) as? ViewGroup

            if (fitSystemView != null) {
                if (fitSystemView !== lastFitSystemView) {
                    detectAttempt = 0
                    lastFitSystemView = fitSystemView
                    HookTrace.debug { "MainLauncherUI, fitSystemView found: ${fitSystemView.javaClass.name} childCount=${fitSystemView.childCount}" }
                }
                addHelperViewToFitSystemView(fitSystemView)
            } else {
                detectAttempt++
                if (detectAttempt == 1 || detectAttempt % 25 == 0) {
                    HookTrace.debug { "MainLauncherUI, fitSystemView not found yet, attempt=$detectAttempt" }
                }
                Handler(launcherUI.mainLooper).postDelayed({
                    handleDetectFitWindowView(activity)
                }, 200)
            }
        } catch (t: Throwable) {
            HookTrace.error("MainLauncherUI, handleDetectFitWindowView error: ${HookTrace.describeThrowable(t)}")
        }
    }

    private var lastFitSystemView: ViewGroup? = null

    private var helperViewLogged = false

    private var attachAttempt = 0

    private var attachLogged = false

    /**
     * 挂载点：把助手容器插到 parent 的 index 位置（聊天层所在分支的前面、主列表的上面）
     */
    private class AttachPoint(val parent: ViewGroup, val index: Int, val sample: View?, val how: String)

    /**
     * 将助手View添加到微信的相应View中。
     *
     * 微信 8.0.81 的层级（日志实测）：
     *   FitSystemWindowLayoutView
     *     ├─ FrameLayout        只有 DynamicBgContainer / GradientColorBackgroundView 背景层
     *     └─ iw3.e
     *          ├─ FrameLayout → FrameLayout(id=7f0a3e8c)   ← 主界面内容 + 聊天层都在这一层
     *          │     ├─ FrameLayout(id=7f0a3e8b)            主界面
     *          │     ├─ ImageView(id=7f0a5408)
     *          │     ├─ TestTimeForChatting(id=7f0a0fa6)    聊天层  ← 助手容器要插在它前面
     *          │     └─ VASRootLayout(id=7f0a3f5c)
     *          └─ FrameLayout → FrameLayout (MultiTaskContainerView 等多任务层)
     *
     * 旧逻辑只认 FitSystemWindowLayoutView 的直接子 View 里有 TestTimeForChatting，
     * 8.0.81 里它嵌在子树中，直接子 View 只有背景 FrameLayout 和 iw3.e，
     * 所以永远找不到插入点。现在改成找到 TestTimeForChatting 后，插到它直接父容器里它的前面：
     * 层级变成 主界面 → 群助手 → 聊天层，和旧版模块效果一致。
     */
    private fun addHelperViewToFitSystemView(fitSystemWindowLayoutView: ViewGroup) {
        try {
            attachAttempt++

            val point = findAttachPoint(fitSystemWindowLayoutView)

            if (!helperViewLogged && fitSystemWindowLayoutView.childCount > 0) {
                helperViewLogged = true
                val sb = StringBuilder()
                for (index in 0 until fitSystemWindowLayoutView.childCount) {
                    sb.append("\n[child ").append(index).append("]\n")
                    dumpViewTree(fitSystemWindowLayoutView.getChildAt(index), 0, 3, sb)
                }
                HookTrace.debug { "MainLauncherUI, fitSystemView dump (attach=${point?.how}@${point?.parent?.javaClass?.name}:${point?.index}):$sb" }
            }

            if (point == null) {
                // 聊天层还没出现：每 200ms 重试，3 秒后仍找不到就退化追加到 FitSystemWindowLayoutView 最上层
                if (attachAttempt < 15) {
                    Handler(launcherUI.mainLooper).postDelayed({
                        addHelperViewToFitSystemView(fitSystemWindowLayoutView)
                    }, 200)
                    return
                }
                HookTrace.debug { "MainLauncherUI, attach point not found after $attachAttempt attempts, fallback append top" }
                val c = container ?: AbsoluteLayout(launcherUI).also { container = it }
                if (c.parent == null) {
                    fitSystemWindowLayoutView.addView(c, FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
                onFitSystemWindowLayoutViewReady(fitSystemWindowLayoutView)
                return
            }

            val containerView = container ?: AbsoluteLayout(launcherUI).also { container = it }
            val currentParent = containerView.parent as? ViewGroup
            val currentIndex = currentParent?.indexOfChild(containerView) ?: -1

            if (currentParent !== point.parent || currentIndex != point.index) {
                val params = buildMatchParentParams(point.parent, point.sample)
                if (currentParent != null) currentParent.removeView(containerView)
                point.parent.addView(containerView, minOf(point.index, point.parent.childCount), params)
                if (!attachLogged) {
                    attachLogged = true
                    HookTrace.debug {
                        "MainLauncherUI, container attached: how=${point.how} parent=${point.parent.javaClass.name} " +
                                "index=${point.parent.indexOfChild(containerView)} childCount=${point.parent.childCount}"
                    }
                }
            }

            onFitSystemWindowLayoutViewReady(fitSystemWindowLayoutView)
        } catch (t: Throwable) {
            HookTrace.error("MainLauncherUI, addHelperViewToFitSystemView error: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 聊天层 TestTimeForChatting 的直接父容器就是「主界面内容 + 聊天层」的共同容器：
     * 8.0.81 里是 FrameLayout(id=7f0a3e8c)，它的 4 个子 View 是
     *   [0] FrameLayout(id=7f0a3e8b) 主界面（会话列表等）
     *   [1] ImageView(id=7f0a5408)
     *   [2] TestTimeForChatting    聊天层
     *   [3] VASRootLayout
     * 把助手容器插在 TestTimeForChatting 前面（index=2）就是 主界面 → 群助手 → 聊天层，
     * 跟旧版模块「插在 FitSystemWindowLayoutView 的 TestTimeForChatting 子 View 前面」是同一个意思，
     * 只是现在 TestTimeForChatting 不在 FitSystemWindowLayoutView 的直接子 View 里，而是嵌在子树中。
     */
    private fun findAttachPoint(fitSystemWindowLayoutView: ViewGroup): AttachPoint? {
        val chatting = findViewInSubtreeByClassName(fitSystemWindowLayoutView, "TestTimeForChatting") ?: return null
        val parent = chatting.parent as? ViewGroup ?: return null
        val index = parent.indexOfChild(chatting)
        if (index < 0) return null

        // 安全校验：如果聊天层的父容器里正好还有主界面的会话列表（正常情况），直接插在聊天层前面；
        // 即使没有（比如以后又被挪走），插在聊天层本身前面也是「盖住主界面、被聊天层盖住」的正确层级
        return AttachPoint(parent, index, chatting, "before-chatting-parent")
    }

    /**
     * 造一个 MATCH_PARENT 的 LayoutParams，类型尽量跟目标父容器已有子 View 的一致
     * （iw3.e 如果不是标准 FrameLayout，可能要求它自己的 LayoutParams 类型）
     */
    private fun buildMatchParentParams(parent: ViewGroup, sample: View?): ViewGroup.LayoutParams {
        if (parent is FrameLayout) {
            return FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val cls = sample?.layoutParams?.javaClass
        if (cls != null) {
            try {
                val ctor = cls.getConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                val lp = ctor.newInstance(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                if (lp is ViewGroup.LayoutParams) return lp
            } catch (_: Throwable) {
            }
        }
        return ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    private fun findViewInSubtreeByClassName(view: View, keyword: String): View? {
        if (view.javaClass.name.contains(keyword)) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                val found = findViewInSubtreeByClassName(view.getChildAt(index), keyword)
                if (found != null) return found
            }
        }
        return null
    }

    private fun dumpViewTree(view: View, depth: Int, maxDepth: Int, sb: StringBuilder) {
        for (i in 0 until depth) sb.append("  ")
        sb.append(view.javaClass.name)
        sb.append("(id=").append(if (view.id == View.NO_ID) "-" else Integer.toHexString(view.id))
        sb.append(",vis=").append(view.visibility)
        if (view is ViewGroup) sb.append(",cc=").append(view.childCount)
        sb.append(",${view.width}x${view.height})\n")
        if (view is ViewGroup && depth < maxDepth) {
            for (index in 0 until minOf(view.childCount, 12)) {
                dumpViewTree(view.getChildAt(index), depth + 1, maxDepth, sb)
            }
        }
    }



    private fun hookDispatchKeyEvent(param: XC_MethodHook.MethodHookParam) {
        val keyEvent = param.args[0] as KeyEvent

        //手指离开返回键的事件
        if (keyEvent.keyCode == KeyEvent.KEYCODE_BACK && keyEvent.action == KeyEvent.ACTION_DOWN) {

            //群消息助手在屏幕上显示
            val chatRoomViewPresenter = RuntimeInfo.chatRoomViewPresenter ?: return
            if (RuntimeInfo.currentPage == PageType.CHAT_ROOMS && chatRoomViewPresenter.isShowing) {
                chatRoomViewPresenter.dismiss()
                param.result = true
            }
        }
    }


    private fun onFitSystemWindowLayoutViewReady(fitSystemWindowLayoutView: ViewGroup) {
        try {
            val chatRoomViewPresenter = RuntimeInfo.chatRoomViewPresenter ?: return
            val containerView = container ?: return
            val presenterView = chatRoomViewPresenter.presenterView
            if (presenterView.parent === containerView) return

            (presenterView.parent as? ViewGroup)?.removeView(presenterView)
            containerView.removeAllViews()
            presenterView.layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            containerView.addView(presenterView)
            HookTrace.debug { "MainLauncherUI, presenterView attached to container ${containerView.javaClass.name}" }
        } catch (t: Throwable) {
            HookTrace.error("MainLauncherUI, onFitSystemWindowLayoutViewReady error: ${HookTrace.describeThrowable(t)}")
        }
    }


    fun refreshListMainUI() {

        val adapterClass = MainAdapter.originAdapter::class.java
        val adapterSuperclass = adapterClass.superclass

        //其实筛选有两个方法，混淆之后刚好在前面的那个是 notify 方法
        try {
            val notifyMethod = adapterSuperclass.methods.filter { it.parameterTypes.size == 1 }
                    .filter { Modifier.isFinal(it.modifiers) }
                    .first { it.parameterTypes[0].name == Boolean::class.java.name }

            NOTIFY_MAIN_LAUNCHER_UI_LIST_VIEW_FLAG = true
            notifyMethod.invoke(MainAdapter.originAdapter, false)
        } catch (e: Throwable) {
            e.printStackTrace()
        }

    }

    fun restartMainActivity() {
        val activity = launcherUI
        activity.finish()
        activity.startActivity(Intent(activity, activity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_ACTIVITY_TASK_ON_HOME)
        })
        activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

}