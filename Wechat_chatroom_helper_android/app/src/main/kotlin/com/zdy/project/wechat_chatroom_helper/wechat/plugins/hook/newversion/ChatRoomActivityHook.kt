package com.zdy.project.wechat_chatroom_helper.wechat.plugins.hook.newversion

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.zdy.project.wechat_chatroom_helper.io.AppSaveInfo
import com.zdy.project.wechat_chatroom_helper.wechat.chatroomView.ChatRoomRecyclerViewAdapter
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.HookTrace
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.RuntimeInfo
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.hook.message.MessageFactory
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers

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

    /** 官方 ConvBox 启动时默认带的会话 username（不传 Contact_User 时官方自己也用这个默认值） */
    private const val DEFAULT_CONTACT_USER = "conversationboxservice"

    @Volatile
    private var activeFragment: Any? = null

    @Volatile
    private var activeRecyclerView: RecyclerView? = null

    @Volatile
    private var activeAdapter: ChatRoomRecyclerViewAdapter? = null

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private val refreshRunnable = Runnable {
        try {
            refreshIfActive()
        } catch (t: Throwable) {
            HookTrace.log("$TAG refreshRunnable error: ${HookTrace.describeThrowable(t)}")
        }
    }

    fun executeHook() {
        hookFragment()
        hookActivityFallback()
    }

    /**
     * 防抖刷新二级页面：新消息到达时调用，避免短时间多条消息反复查库/刷新
     */
    fun scheduleRefresh(delayMs: Long = 400L) {
        try {
            mainHandler.removeCallbacks(refreshRunnable)
            mainHandler.postDelayed(refreshRunnable, delayMs)
        } catch (t: Throwable) {
            HookTrace.log("$TAG scheduleRefresh error: ${HookTrace.describeThrowable(t)}")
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
            activity.startActivity(intent)
            HookTrace.log("$TAG launch $ACTIVITY_CLASS ok")
        } catch (t: Throwable) {
            HookTrace.log("$TAG launch failed: ${HookTrace.describeThrowable(t)}")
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
                // 强制取最新数据：新消息到达时主列表快照刚更新，不能命中旧缓存
                val data = MessageFactory.getSpecChatRoom(true)
                adapter.data = data
                adapter.notifyDataSetChanged()
                HookTrace.log("$TAG refreshIfActive ok size=${data.size}")
            } catch (t: Throwable) {
                HookTrace.log("$TAG refreshIfActive error: ${HookTrace.describeThrowable(t)}")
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
                        HookTrace.log("$TAG onFragmentReady error: ${HookTrace.describeThrowable(t)}")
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
                        HookTrace.log("$TAG fragment onResume error: ${HookTrace.describeThrowable(t)}")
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
                            HookTrace.log("$TAG active page cleared")
                            // 二级页面在后台期间可能收到了新消息（LauncherUI 不在前台，主列表刷新被冻结/延迟），
                            // 退出二级页面回到主界面时主动走一次官方整表刷新，确保主列表的未读数/最新预览是最新的
                            VirtualConversationHook.scheduleFullRefresh()
                            HookTrace.log("$TAG active page cleared -> request main list refresh")
                        }
                    } catch (_: Throwable) {
                    }
                }
            })

            HookTrace.log("$TAG hookFragment success")
        } catch (t: Throwable) {
            HookTrace.log("$TAG hookFragment failed: ${HookTrace.describeThrowable(t)}")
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
                        val rv = activeRecyclerView
                        if (rv != null && rv.context === activity) return
                        val fragment = findConvBoxFragment(activity) ?: return
                        onFragmentReady(fragment)
                    } catch (t: Throwable) {
                        HookTrace.log("$TAG activity onResume fallback error: ${HookTrace.describeThrowable(t)}")
                    }
                }
            })
            HookTrace.log("$TAG hookActivityFallback success")
        } catch (t: Throwable) {
            HookTrace.log("$TAG hookActivityFallback failed: ${HookTrace.describeThrowable(t)}")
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
            HookTrace.log("$TAG findConvBoxFragment error: ${HookTrace.describeThrowable(t)}")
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

        // 已经注入过（同一 Activity）就不重复注入
        val existing = activeRecyclerView
        if (existing != null && existing.context === activity && activeFragment === fragment) {
            return
        }

        // 标题：复用官方 MMFragment.setMMTitle(String)，不再显示服务号相关标题
        try {
            XposedHelpers.callMethod(fragment, "setMMTitle", VIRTUAL_TITLE)
        } catch (t: Throwable) {
            HookTrace.log("$TAG setMMTitle error: ${HookTrace.describeThrowable(t)}")
        }
        // 去掉官方在服务号会话盒子上加的那个「更多」菜单（打开的是服务号消息盒子设置，不是群助手需要的）
        try {
            XposedHelpers.callMethod(fragment, "removeOptionMenu", 0)
        } catch (_: Throwable) {
        }

        val listView = findOfficialListView(activity, root) ?: run {
            HookTrace.log("$TAG onFragmentReady: official ListView not found")
            return
        }
        val parent = listView.parent as? ViewGroup ?: run {
            HookTrace.log("$TAG onFragmentReady: ListView parent is not ViewGroup")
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

        val rv = RecyclerView(activity)
        rv.layoutManager = LinearLayoutManager(activity)
        try {
            rv.setBackgroundColor(Color.parseColor("#" + AppSaveInfo.helperColorInfo(activity)))
        } catch (_: Throwable) {
        }

        val adapter = ChatRoomRecyclerViewAdapter(activity)
        adapter.setOnItemActionListener(object : ChatRoomRecyclerViewAdapter.OnItemActionListener {
            override fun onItemClick(view: View, relativePosition: Int, chatInfoModel: com.zdy.project.wechat_chatroom_helper.io.model.ChatInfoModel) {
                openConversation(activity, chatInfoModel)
            }

            override fun onItemLongClick(view: View, relativePosition: Int, chatInfoModel: com.zdy.project.wechat_chatroom_helper.io.model.ChatInfoModel): Boolean {
                // 新版微信的长按监听依赖旧 Adapter 对象，拿不到，直接不响应
                return false
            }
        })
        try {
            adapter.data = MessageFactory.getSpecChatRoom(true)
        } catch (t: Throwable) {
            HookTrace.log("$TAG load data error: ${HookTrace.describeThrowable(t)}")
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
        HookTrace.log("$TAG inject success activity=${activity.javaClass.name} parent=${parent.javaClass.name} " +
                "index=$insertIndex list=${adapter.data.size} lp=${lp?.javaClass?.simpleName}")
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
     * 点群聊：走官方 BaseConversationUI.startChatting(username, bundle, true)
     * （ConvBoxServiceConversationUI 是 BaseConversationUI 的子类，官方服务号会话盒子点条目也是这么做的），
     * 聊天页会在同一个 Activity 内滑入，返回键回到群助手列表。
     */
    private fun openConversation(activity: Activity, chatInfoModel: com.zdy.project.wechat_chatroom_helper.io.model.ChatInfoModel) {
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
            HookTrace.log("$TAG startChatting username=$username")
        } catch (t: Throwable) {
            HookTrace.log("$TAG openConversation error: ${HookTrace.describeThrowable(t)}")
        }
    }
}