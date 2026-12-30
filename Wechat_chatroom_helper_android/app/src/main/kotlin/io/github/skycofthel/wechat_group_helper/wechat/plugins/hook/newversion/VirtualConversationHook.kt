package io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.newversion

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.view.View
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel
import io.github.skycofthel.wechat_group_helper.wechat.plugins.HookTrace
import io.github.skycofthel.wechat_group_helper.wechat.plugins.RuntimeInfo
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.util.ArrayList
import java.util.LinkedHashMap

/**
 * 新版微信（8.0.5x/8.0.8x，会话列表改成 zt5 数据源 + MvvmList）的「群消息归拢」实现。
 *
 * 思路上和微信官方的「服务号 / 消息盒子」一致：
 * 官方的服务号归拢不是自己画一个 item 塞进 Adapter，而是往会话列表里放「虚拟会话」，
 * 会话列表、点击、未读、刷新全走官方原有那一套链路。
 *
 * 这里做的事：
 * 1. 数据源 zt5.e.g(n0) 返回 ArrayList<zt5.a0> 之后，把 @chatroom 的项全部摘掉，
 *    只在第一页里插入一条虚拟会话（固定 username、名字「群助手」、摘要汇总未读数），
 *    真正的群聊列表通过二级界面（ChatRoomView）展示；
 * 2. 会话变更通知里拦掉 @chatroom 的增量更新，改为防抖触发全量刷新（否则官方会把单个群聊又塞回主列表）：
 *    - ListView 分支：zt5.z.m(int, String)，刷新走 zt5.r.b()
 *    - RecyclerView 分支（8.0.8x 默认）：eu5.m.m(ConcurrentMvvmList, int, String)，刷新走 eu5.x.U2()（官方 forceResetAllData → submitRefreshAll → 重新 g()）
 * 3. 点击 com.tencent.mm.ui.conversation.z2.b(Activity, View, m4, int, u2) 时，
 *    识别到虚拟会话就打开群聊列表二级界面，不再走官方会话点击逻辑。
 *
 * 全程不往 rconversation 表里写任何东西，虚拟会话只存在于列表数据里。
 *
 * 注意：targe 里反编译出来的代码是 jadx 反混淆后的显示名（比如 f548734b），
 * 运行时 dex 里的真实字段名是注释里 "renamed from: xxx" 的短名（比如 b）。
 * 反射拿字段必须用短名，用 f548734b 这种名字会直接抛 NoSuchFieldException。
 */
object VirtualConversationHook {

    private const val TAG = "VirtualConversationHook"

    /** 虚拟会话的 username，只用于在内存里标识，不会写进数据库 */
    const val VIRTUAL_USERNAME = "chatroom_helper_message_box"

    private const val VIRTUAL_NICKNAME = "群助手"

    private const val CLS_A0 = "zt5.a0"
    private const val CLS_E = "zt5.e"
    private const val CLS_N0 = "zt5.n0"
    private const val CLS_Z = "zt5.z"
    private const val CLS_EU5_M = "eu5.m"
    private const val CLS_EU5_X = "eu5.x"
    private const val CLS_M4 = "com.tencent.mm.storage.m4"
    private const val CLS_A4 = "com.tencent.mm.storage.a4"
    private const val CLS_CLICK = "com.tencent.mm.ui.conversation.z2"
    private const val CLS_CLICK_CALLBACK = "com.tencent.mm.ui.conversation.u2"
    private const val CLS_UNREAD_TYPE = "com.tencent.mm.ui.conversation.c4"
    /** 官方免打扰判断工具类：o61.e2.U(username) 返回该会话是否开启了「消息免打扰」 */
    private const val CLS_E2 = "o61.e2"
    private const val CLS_OB = "com.tencent.mm.ui.conversation.ob"
    private const val CLS_NO_MEASURED_TEXT_VIEW = "com.tencent.mm.ui.base.NoMeasuredTextView"
    private const val CLS_WE_IMAGE_VIEW = "com.tencent.mm.ui.widget.imageview.WeImageView"

    /** 微信会话 flag 里的「置顶」位：it3.b.c(conv, 4, 0L) != 0（0x4000000000000000） */
    private const val CONVERSATION_FLAG_PINNED = 0x4000000000000000L
    private const val FOLD_PARENT_REF = "message_fold"
    private const val CONV_BOX_PARENT_REF = "conversationboxservice"
    private const val FOLD_STATUS_OFF = 65536
    private const val FOLD_STATUS_COLLAPSED = 131072
    private const val CLS_P4 = "com.tencent.mm.sdk.platformtools.p4"
    private const val FOLD_CONFIG_PREFS = "message_fold_config2"
    private const val FOLD_STATUS_KEY = "fold_button_status_int_sync"

    /** zt5.o0 里承载列表结果的字段（jadx 显示名 f548734b，真实名 b） */
    private const val FIELD_O0_LIST = "b"

    /** zt5.a0 的字段（真实短名） */
    private const val FIELD_A0_CONV = "d"
    private const val FIELD_A0_NAME_SEQ = "e"
    private const val FIELD_A0_NAME_STR = "f"
    private const val FIELD_A0_TIME = "g"
    private const val FIELD_A0_CONTENT = "h"
    private const val FIELD_A0_UNREAD_TYPE = "A"

    /** zt5.n0 的字段：c = flag 游标 */
    private const val FIELD_N0_FLAG_CURSOR = "c"

    /** zt5.z 里持有数据控制器 zt5.r 的字段 */
    private const val FIELD_Z_CONTROLLER = "q"

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var pendingRefresh: Runnable? = null

    /**
     * 会话变更通知去重：同一个群在 100ms 窗口内连续收到多条 type=2/3/4 通知时只合并刷新一次，
     * 窗口结束时再通过官方 h(username) 读取最新会话状态，避免丢最新未读/摘要。
     */
    private const val NOTIFY_COALESCE_DELAY_MS = 100L

    private class PendingConversationNotify(val dataSource: Any?, val type: Int)

    private val pendingNotifyLock = Any()
    private val pendingConversationNotifies = LinkedHashMap<String, PendingConversationNotify>()
    private var notifyFlushScheduled = false

    private val notifyFlushRunnable = Runnable {
        val jobs = synchronized(pendingNotifyLock) {
            val snapshot = pendingConversationNotifies.entries.map { it.key to it.value }
            pendingConversationNotifies.clear()
            notifyFlushScheduled = false
            snapshot
        }
        HookTrace.debug { "$TAG notify flush jobs=${jobs.size} users=${jobs.joinToString(",") { it.first }}" }
        var refreshNeeded = false
        var changedCount = 0
        for ((username, job) in jobs) {
            if (refreshSingleChatRoom(job.dataSource, username, job.type)) {
                refreshNeeded = true
                changedCount++
            }
        }
        if (refreshNeeded) {
            // 国内版二级页走 MessageFactory.getSpecChatRoom()，一次批次只失效一次短缓存，
            // 随后的二级页刷新用 getSpecChatRoom(false) 查一次 DB 并在 800ms 内复用结果。
            io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.message.MessageFactory.invalidateChatRoomCache()
            HookTrace.debug { "$TAG notify batch refresh jobs=${jobs.size} changed=$changedCount invalidate MessageFactory once" }
            scheduleFullRefresh()
            ChatRoomActivityHook.scheduleRefresh(150L)
        }
    }

    /** RecyclerView 分支的适配器实例（eu5.x），刷新用它自己的 U2()（forceResetAllData） */
    @Volatile
    private var recyclerAdapter: Any? = null

    /**
     * 冷启动首帧：eu5.x 构造函数里先用 pageSize=30 预载一次作为第一帧数据，
     * 这时适配器还没构造完，如果把虚拟会话直接插进预载结果，后续完整加载会再插一次；
     * 所以先在这里暂存预载生成的虚拟项，等 eu5.x 构造结束、第一帧绑定前再插进它的展示列表
     * （ConcurrentMvvmList 的展示列表字段，jadx 显示名 f174390r，运行时真实短名 r），
     * 这样冷启动第一帧就有「群助手」，同时预载的 g() 返回结果里不带虚拟项，不会和完整加载重复。
     */
    private class PendingPreloadEntry(val index: Int, val item: Any)

    @Volatile
    private var pendingPreloadEntry: PendingPreloadEntry? = null

    /** ListView 分支的数据控制器（zt5.r），刷新走它的 b() */
    @Volatile
    private var listController: Any? = null

    /**
     * 最近一次从主列表里摘出来的群聊快照（ChatInfoModel 形式），
     * 给二级界面（ChatRoomView）展示用。
     * 官方 a0 里的名字/摘要/时间已经是微信处理好的显示文案（群成员昵称、小程序名等），
     * 所以这里按 username 累计保存所有在会话列表里出现过的群聊，刷新时覆盖更新。
     */
    @Volatile
    private var chatRoomSnapshot: ArrayList<ChatInfoModel> = ArrayList()

    private val snapshotLock = Any()

    private val snapshotMap: LinkedHashMap<String, ChatInfoModel> = LinkedHashMap()

    /** 「消息免打扰 → 折叠该聊天」的群聊 username 集合；展开态若 parentRef 被清空仍能识别 */
    private val foldedLock = Any()
    private val foldedGroupUsernames: LinkedHashSet<String> = LinkedHashSet()

    /** 主页长按群助手入口选择「不显示/删除该聊天」后，暂时不向主列表插入虚拟入口；有新群消息时自动恢复 */
    @Volatile
    private var virtualEntryHidden = false

    @Volatile
    private var injectCallCount = 0

    @Volatile
    private var invalidDrawableCount = 0

    /**
     * 「第一页」请求的游标值。
     * 直接在运行时新建一个 zt5.n0，读它构造出来的默认 c 字段（= wcdb 的 DictDefaultMatchValue），
     * 不依赖任何写死的常量值。
     */
    private val firstPageCursor: Long by lazy {
        try {
            val n0Class = XposedHelpers.findClass(CLS_N0, RuntimeInfo.classloader)
            val fresh = XposedHelpers.newInstance(n0Class)
            XposedHelpers.getLongField(fresh, FIELD_N0_FLAG_CURSOR)
        } catch (t: Throwable) {
            try {
                val databaseClass = XposedHelpers.findClass("com.tencent.wcdb.core.Database", RuntimeInfo.classloader)
                XposedHelpers.getStaticLongField(databaseClass, "DictDefaultMatchValue")
            } catch (t2: Throwable) {
                Long.MAX_VALUE
            }
        }
    }

    fun getChatRoomListSnapshot(): ArrayList<ChatInfoModel> =
            synchronized(snapshotLock) { ArrayList(chatRoomSnapshot) }

    /**
     * 与微信官方会话列表保持一致：SQL 排序为 order by flag desc, conversationTime desc。
     * flag 高位包含置顶等状态，低 56 位是最近消息时间；先按原始 flag 降序，再按会话时间降序。
     * 调用方必须已经持有 snapshotLock。
     */
    private fun buildSortedSnapshotLocked(): ArrayList<ChatInfoModel> {
        val sorted = ArrayList(snapshotMap.values)
        sorted.sortWith(
                compareByDescending<ChatInfoModel> { it.field_flag }
                        .thenByDescending { it.field_conversationTime }
        )
        return sorted
    }

    fun executeHook() {
        hookConversationDataSource()
        hookConversationChangeNotify()
        hookRecyclerBranch()
        hookConversationClick()
        hookAdapterDiagnostics()
        hookConversationItemDrawableGuard()
        hookVirtualEntryAvatar()
    }

    /**
     * 主界面虚拟会话（群助手）的头像：
     * 官方绑定 zt5.j0.a(int, zt5.s, zt5.a0, m4) 会拿 conv 的 username 去加载头像，
     * 我们虚拟会话的 username 在微信里不存在，会显示成默认灰色头像。
     * 这里在官方绑定完成后，把虚拟会话那一行的头像替换成模块自带的蓝色群助手图标。
     * （zt5.s 里头像 ImageView 的字段短名是 a）
     */
    private fun hookVirtualEntryAvatar() {
        try {
            val j0Class = XposedHelpers.findClass("zt5.j0", RuntimeInfo.classloader)
            val sClass = XposedHelpers.findClass("zt5.s", RuntimeInfo.classloader)
            val a0Class = XposedHelpers.findClass(CLS_A0, RuntimeInfo.classloader)
            val m4Class = XposedHelpers.findClass(CLS_M4, RuntimeInfo.classloader)
            XposedHelpers.findAndHookMethod(j0Class, "a",
                    Int::class.javaPrimitiveType, sClass, a0Class, m4Class,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                val item = param.args.getOrNull(2) ?: return
                                val conv = XposedHelpers.getObjectField(item, FIELD_A0_CONV) ?: return
                                val username = XposedHelpers.callMethod(conv, "e1") as? String ?: return
                                if (username != VIRTUAL_USERNAME) return
                                val holder = param.args.getOrNull(1) ?: return
                                val avatar = XposedHelpers.getObjectField(holder, "a") as? android.widget.ImageView ?: return
                                avatar.setImageDrawable(io.github.skycofthel.wechat_group_helper.wechat.manager.DrawableMaker
                                        .handleAvatarDrawable(avatar.context))
                            } catch (_: Throwable) {
                            }
                        }
                    })
            HookTrace.debug { "$TAG hookVirtualEntryAvatar success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookVirtualEntryAvatar failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 5. 会话行绑定保护：
     * zt5.j0.a 绑定每个会话行时会调 ob.a(NoMeasuredTextView, WeImageView, resId) 设置名字左侧图标，
     * 其中 resId != -1 就会被当作 drawable 资源 id 直接 getDrawable。
     * 虚拟会话的 a0 里部分展示状态字段若还是默认值 0，传进来就是 0 →
     * Resources$NotFoundException: Resource ID #0x0 → 主界面第一帧绑定就闪退。
     * 这里在 ob.a 执行前校验资源 id，无效（0/非法）时改成 -1（含义：不显示图标）。
     */
    private fun hookConversationItemDrawableGuard() {
        try {
            val obClass = XposedHelpers.findClass(CLS_OB, RuntimeInfo.classloader)
            val nmtvClass = XposedHelpers.findClass(CLS_NO_MEASURED_TEXT_VIEW, RuntimeInfo.classloader)
            val weivClass = XposedHelpers.findClass(CLS_WE_IMAGE_VIEW, RuntimeInfo.classloader)
            XposedHelpers.findAndHookMethod(obClass, "a", nmtvClass, weivClass,
                    Int::class.javaPrimitiveType, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            try {
                                val resId = param.args.getOrNull(2) as? Int ?: return
                                if (resId == -1) return
                                val view = param.args.getOrNull(0) as? View ?: return
                                val valid = try {
                                    view.resources.getDrawable(resId)
                                    true
                                } catch (t: Throwable) {
                                    false
                                }
                                if (!valid) {
                                    val count = ++invalidDrawableCount
                                    if (count <= 5) {
                                        val text = try {
                                            (view as? android.widget.TextView)?.text?.toString()
                                        } catch (_: Throwable) {
                                            null
                                        }
                                        HookTrace.debug { "$TAG ob.a invalid resId=$resId -> -1 text=$text" }
                                    }
                                    param.args[2] = -1
                                }
                            } catch (t: Throwable) {
                                HookTrace.error("$TAG ob.a guard error: ${HookTrace.describeThrowable(t)}")
                            }
                        }
                    })
            HookTrace.debug { "$TAG hookConversationItemDrawableGuard success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookConversationItemDrawableGuard failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 4. 只读诊断：记录 RecyclerView 适配器（eu5.x）的 diff 下发 / forceResetAllData / 重复 username 检测，
     * 用来定位「空白 + 闪退」到底是哪一步触发的。不修改任何行为。
     */
    private fun hookAdapterDiagnostics() {
        try {
            val eu5xClass = XposedHelpers.findClass(CLS_EU5_X, RuntimeInfo.classloader)
            val a0Class = XposedHelpers.findClass(CLS_A0, RuntimeInfo.classloader)
            val s1Class = XposedHelpers.findClass("cy3.s1", RuntimeInfo.classloader)

            // forceResetAllData
            XposedBridge.hookAllMethods(eu5xClass, "U2", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    HookTrace.debug { "$TAG adapter U2 forceResetAllData called" }
                }
            })

            // o(cy3.s1): MvvmList 把一轮 diff 结果下发给 adapter
            var enterCount = 0
            XposedHelpers.findAndHookMethod(eu5xClass, "o", s1Class, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val n = ++enterCount
                        if (n > 15) return
                        val s1 = param.args.getOrNull(0) ?: return
                        val latest = XposedHelpers.getObjectField(s1, "a") as? List<*> ?: emptyList<Any>()
                        val diff = XposedHelpers.getObjectField(s1, "c") as? List<*> ?: emptyList<Any>()
                        HookTrace.debug { "$TAG adapter o(s1) enter#$n latest=${latest.size} diffActions=${diff.size}" }
                    } catch (t: Throwable) {
                        HookTrace.error("$TAG adapter o(s1) before inspect error: ${HookTrace.describeThrowable(t)}")
                    }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val n = enterCount
                        if (n > 15) return
                        val s1 = param.args.getOrNull(0) ?: return
                        val latest = XposedHelpers.getObjectField(s1, "a") as? List<*> ?: emptyList<Any>()
                        var virtualCount = 0
                        for (item in latest) {
                            if (item == null) continue
                            val conv = try {
                                XposedHelpers.getObjectField(item, FIELD_A0_CONV)
                            } catch (_: Throwable) {
                                null
                            } ?: continue
                            val username = XposedHelpers.callMethod(conv, "e1") as? String
                            if (username == VIRTUAL_USERNAME) virtualCount++
                        }
                        HookTrace.debug { "$TAG adapter o(s1) exit#$n latest=${latest.size} virtualCount=$virtualCount" }
                    } catch (t: Throwable) {
                        HookTrace.error("$TAG adapter o(s1) after inspect error: ${HookTrace.describeThrowable(t)}")
                    }
                }
            })

            // T0: 重复 username 检测（命中会打 Get Item duplicated 并可能 forceResetAllData）
            XposedHelpers.findAndHookMethod(eu5xClass, "T0", Int::class.javaPrimitiveType, a0Class,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            try {
                                val index = param.args[0] as Int
                                val item = param.args[1] ?: return
                                val conv = XposedHelpers.getObjectField(item, FIELD_A0_CONV) ?: return
                                val username = XposedHelpers.callMethod(conv, "e1") as? String ?: return
                                val map = XposedHelpers.getObjectField(param.thisObject, "S") as? Map<*, *> ?: return
                                val prev = map[username] as? Int
                                if (prev != null && prev != index) {
                                    HookTrace.debug { "$TAG adapter T0 duplicate username=$username prev=$prev new=$index" }
                                }
                            } catch (_: Throwable) {
                            }
                        }
                    })

            HookTrace.debug { "$TAG hookAdapterDiagnostics success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookAdapterDiagnostics failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 1. 会话列表数据源：zt5.e.g(zt5.n0) -> zt5.o0
     * zt5.z（ListView 分支）和 eu5.m（RecyclerView 分支）都继承 zt5.e 且不重写 g()，
     * 所以 hook 在 zt5.e 上两条分支都能拦到。
     */
    private fun hookConversationDataSource() {
        try {
            val n0Class = XposedHelpers.findClass(CLS_N0, RuntimeInfo.classloader)
            XposedHelpers.findAndHookMethod(CLS_E, RuntimeInfo.classloader, "g", n0Class,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                injectVirtualConversation(param)
                            } catch (t: Throwable) {
                                HookTrace.error("$TAG injectVirtualConversation error: ${HookTrace.describeThrowable(t)}")
                            }
                        }
                    })
            HookTrace.debug { "$TAG hookConversationDataSource success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookConversationDataSource failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 2-a. ListView 分支的会话变更通知：zt5.z.m(int type, String username)
     * type: 2 新增会话 / 3、4 会话更新 / 5 删除会话 / 8 置顶状态变化
     */
    private fun hookConversationChangeNotify() {
        try {
            XposedHelpers.findAndHookMethod(CLS_Z, RuntimeInfo.classloader, "m",
                    Int::class.javaPrimitiveType, String::class.java,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            try {
                                val type = param.args[0] as? Int ?: return
                                val username = param.args[1] as? String ?: return
                                // 顺手记下数据控制器，后面刷新用
                                try {
                                    val controller = XposedHelpers.getObjectField(param.thisObject, FIELD_Z_CONTROLLER)
                                    if (controller != null) listController = controller
                                } catch (_: Throwable) {
                                }
                                if (type == 8) {
                                    // 折叠/展开「折叠的聊天」：payload 是官方批量更新的 username（分号拼接）
                                    handleFoldBatchNotify(username)
                                    return
                                }
                                if (!username.endsWith("@chatroom")) return
                                if (type != 2 && type != 3 && type != 4 && type != 5) return
                                if (isWhiteList(username)) return

                                HookTrace.debug { "$TAG z.m notify: type=$type user=$username" }

                                // ListView 是旧版兼容分支，不参与 eu5.m.m 的合并队列，保持独立立即刷新
                                param.result = null
                                refreshGroupImmediately(param.thisObject, username, type)
                            } catch (t: Throwable) {
                                HookTrace.error("$TAG onZConversationChange error: ${HookTrace.describeThrowable(t)}")
                            }
                        }
                    })
            HookTrace.debug { "$TAG hookConversationChangeNotify success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookConversationChangeNotify failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 2-b. RecyclerView 分支（8.0.8x 默认走的 eu5.x 适配器）：
     * eu5.v 收到会话存储变更后调 eu5.m.m(ConcurrentMvvmList, int, String)，
     * 这里同样把群聊的增量更新拦掉，改成整表重载。
     * 同时 hook eu5.x 的构造函数，把适配器实例记下来。
     */
    private fun hookRecyclerBranch() {
        try {
            val eu5mClass = XposedHelpers.findClass(CLS_EU5_M, RuntimeInfo.classloader)
            val eu5xClass = XposedHelpers.findClass(CLS_EU5_X, RuntimeInfo.classloader)

            XposedBridge.hookAllConstructors(eu5xClass, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        recyclerAdapter = param.thisObject
                        HookTrace.debug { "$TAG recycler adapter captured: ${param.thisObject?.javaClass?.name}" }
                        applyPendingPreloadToAdapter(param.thisObject)
                    } catch (_: Throwable) {
                    }
                }
            })

            XposedBridge.hookAllMethods(eu5mClass, "m", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val args = param.args ?: return
                        if (args.size != 3) return
                        val type = args[1] as? Int ?: return
                        val username = args[2] as? String ?: return
                        if (type == 8) {
                            // 折叠/展开「折叠的聊天」：payload 是官方批量更新的 username（分号拼接）
                            handleFoldBatchNotify(username)
                            return
                        }
                        if (!username.endsWith("@chatroom")) return
                        if (type != 2 && type != 3 && type != 4 && type != 5) return
                        if (isWhiteList(username)) return

                        HookTrace.debug { "$TAG eu5.m.m notify: type=$type user=$username" }

                        // 群聊的增量通知不交给官方处理，避免单个群聊又被塞回主列表
                        param.result = null
                        dispatchGroupConversationNotify(param.thisObject, username, type)
                    } catch (t: Throwable) {
                        HookTrace.error("$TAG onRecyclerConversationChange error: ${HookTrace.describeThrowable(t)}")
                    }
                }
            })
            HookTrace.debug { "$TAG hookRecyclerBranch success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookRecyclerBranch failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 3. 会话点击：com.tencent.mm.ui.conversation.z2.b(Activity, View, m4, int, u2)
     */
    private fun hookConversationClick() {
        try {
            val m4Class = XposedHelpers.findClass(CLS_M4, RuntimeInfo.classloader)
            val u2Class = XposedHelpers.findClass(CLS_CLICK_CALLBACK, RuntimeInfo.classloader)
            val clickClass = XposedHelpers.findClass(CLS_CLICK, RuntimeInfo.classloader)
            XposedHelpers.findAndHookMethod(clickClass, "b",
                    Activity::class.java, View::class.java, m4Class, Int::class.javaPrimitiveType, u2Class,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            try {
                                val conv = param.args.getOrNull(2) ?: return
                                val username = XposedHelpers.callMethod(conv, "e1") as? String ?: return
                                if (username != VIRTUAL_USERNAME) return

                                HookTrace.debug { "$TAG click: virtual conversation clicked, open ConvBox Activity" }
                                // 已经消费掉这次点击，官方点击逻辑不再执行
                                param.result = true
                                val activity = param.args.getOrNull(0) as? Activity
                                if (activity != null) {
                                    ChatRoomActivityHook.launch(activity)
                                } else {
                                    HookTrace.error("$TAG click: activity is null")
                                }
                            } catch (t: Throwable) {
                                HookTrace.error("$TAG onConversationClick error: ${HookTrace.describeThrowable(t)}")
                            }
                        }
                    })
            HookTrace.debug { "$TAG hookConversationClick success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookConversationClick failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 数据源返回结果后：摘掉群聊 + 首屏插入虚拟会话 + 记录群聊快照
     */
    private fun injectVirtualConversation(param: XC_MethodHook.MethodHookParam) {
        val request = param.args.getOrNull(0) ?: return
        val result = param.result ?: return
        val rawList = XposedHelpers.getObjectField(result, FIELD_O0_LIST) as? ArrayList<*> ?: run {
            HookTrace.debug { "$TAG inject: o0.$FIELD_O0_LIST is not ArrayList, result=${result.javaClass.name}" }
            return
        }
        if (rawList.isEmpty()) return

        // 顺手记下 ListView 分支的数据控制器
        val dataSource = param.thisObject
        if (dataSource != null && dataSource.javaClass.name == CLS_Z) {
            try {
                val controller = XposedHelpers.getObjectField(dataSource, FIELD_Z_CONTROLLER)
                if (controller != null) listController = controller
            } catch (_: Throwable) {
            }
        }

        val isFirstPage = XposedHelpers.getLongField(request, FIELD_N0_FLAG_CURSOR) == firstPageCursor
        val foldStatus = getFoldStatus()

        // eu5.x 构造函数里会先自己 g() 一次(pageSize=30)拿 initList，
        // 紧接着 MvvmList 还会以 pageSize=100 重新加载首页；
        // 如果两次都插虚拟会话，会出现两条同名虚拟会话，这里只在 MvvmList 自己的加载(adapter 已创建)里插。
        val isRecyclerPreload = dataSource?.javaClass?.name == CLS_EU5_M && recyclerAdapter == null

        val kept = ArrayList<Any>(rawList.size + 1)
        val snapshot = LinkedHashMap<String, ChatInfoModel>()
        val foldedInRaw = ArrayList<String>()

        var template: Any? = null
        var templateIndex = -1
        var pinnedTemplate: Any? = null

        var totalUnread = 0
        var mutedUnread = 0
        var latestTime = 0L
        var latestPreview: CharSequence = ""
        var latestPreviewTime = -1L
        var removedCount = 0
        var ignoredMessageFoldCount = 0

        for (item in rawList) {
            if (item == null) continue

            val conv = XposedHelpers.getObjectField(item, FIELD_A0_CONV)
            if (conv == null) {
                kept.add(item)
                continue
            }

            val username = XposedHelpers.callMethod(conv, "e1") as? String ?: ""
            if (!username.endsWith("@chatroom")) {
                // 普通会话原样保留
                kept.add(item)
                continue
            }

            // 白名单里的群聊保持官方原样显示在列表里
            if (isWhiteList(username)) {
                kept.add(item)
                continue
            }
            val parentRef = getParentRef(conv)
            val folded = isFoldedGroup(username, conv, foldStatus)
            if (foldStatus == FOLD_STATUS_OFF && parentRef == FOLD_PARENT_REF && isPinned(conv)) {
                ignoredMessageFoldCount++
            }
            // 只缓存真正位于官方折叠区或启用了“折叠该聊天”的群聊。
            // foldStatus=65536 时 parentRef=message_fold 只是官方 n4.j(conv,false) 对“置顶且无未读”会话的存储状态，
            // 不能当作折叠群，否则置顶群会被从群助手移除并留在首页。
            if (folded) addFoldedUsername(username) else removeFoldedUsername(username)
            if (folded) {
                foldedInRaw.add(username)
                // 已折叠的群聊交给微信官方「折叠的聊天」区域显示，不能再收进群助手
                kept.add(item)
                continue
            }

            val unread = (XposedHelpers.callMethod(conv, "Y0") as? Int) ?: 0
            if (unread > 0) {
                // 群助手角标只统计没有开启「消息免打扰」的群聊未读数。
                // 直接复用微信官方的会话未读展示类型 com.tencent.mm.ui.conversation.c4.b(conv)：
                //   = 2 普通未读数字（未开免打扰，计入角标）
                //   = 1 红点（免打扰群，c4.b 里判断 e2.T(contact) 或群聊 contact.T == 0）
                //   = 0 不展示（特殊会话）
                // 这样同时覆盖「消息免打扰」的两种官方存储：联系人 type 的 512 位，以及群聊的 contact.T(ChatRoomNotify)==0。
                val displayType = try {
                    XposedHelpers.callStaticMethod(
                            XposedHelpers.findClass(CLS_UNREAD_TYPE, RuntimeInfo.classloader), "b", conv) as? Int
                } catch (_: Throwable) {
                    null
                }
                val officialMuted = try {
                    XposedHelpers.getObjectField(item, "s") as? Boolean
                } catch (_: Throwable) {
                    null
                }
                val apiMuted = isConversationMuted(username)
                val muted = if (displayType != null) {
                    displayType != 2
                } else {
                    officialMuted ?: apiMuted
                }
                if (muted) {
                    mutedUnread += unread
                } else {
                    totalUnread += unread
                }
                HookTrace.debug { "$TAG unreadGroup user=$username unread=$unread muted=$muted displayType=$displayType officialS=$officialMuted apiMuted=$apiMuted" }
            }
            val time = (XposedHelpers.callMethod(conv, "w0") as? Long) ?: 0L
            if (time > latestTime) latestTime = time

            // 主页虚拟会话的摘要：仿服务号，只预览最新一条群消息「群名: 摘要」
            try {
                val preview = buildMessagePreview(item)
                if (preview.isNotEmpty() && (latestPreview.isEmpty() || time > latestPreviewTime)) {
                    latestPreview = preview
                    latestPreviewTime = time
                }
            } catch (t: Throwable) {
                HookTrace.error("$TAG build preview error: ${HookTrace.describeThrowable(t)}")
            }

            try {
                snapshot[username] = buildChatInfoModel(item, conv)
            } catch (t: Throwable) {
                HookTrace.error("$TAG snapshot item error: ${HookTrace.describeThrowable(t)}")
            }

            if (template == null) {
                val convFlag = try {
                    (XposedHelpers.callMethod(conv, "F0") as? Long) ?: 0L
                } catch (_: Throwable) {
                    0L
                }
                val isPinned = (convFlag and CONVERSATION_FLAG_PINNED) != 0L
                if (!isPinned) {
                    // 群助手入口放在第一个「没有置顶」的群聊原位置，
                    // 不再沿用置顶群聊的 flag，避免有群聊置顶时群助手入口也跟着被置顶
                    template = item
                    templateIndex = kept.size
                } else if (pinnedTemplate == null) {
                    pinnedTemplate = item
                }
            }
            removedCount++
            // 群聊不进主列表
        }

        // 如果所有群聊都被置顶了（没有非置顶群聊可做模板/定位），
        // 借用一条置顶群聊做模板（createVirtualItem 里会清掉置顶位），
        // 入口插到所有置顶会话之后、第一条非置顶会话之前
        if (template == null && pinnedTemplate != null) {
            template = pinnedTemplate
            var insertAt = kept.size
            for (i in kept.indices) {
                val keepItem = kept[i] ?: continue
                val keepConv = try {
                    XposedHelpers.getObjectField(keepItem, FIELD_A0_CONV)
                } catch (_: Throwable) {
                    null
                } ?: continue
                val keepFlag = try {
                    (XposedHelpers.callMethod(keepConv, "F0") as? Long) ?: 0L
                } catch (_: Throwable) {
                    0L
                }
                if ((keepFlag and CONVERSATION_FLAG_PINNED) == 0L) {
                    insertAt = i
                    break
                }
            }
            templateIndex = insertAt
        }
        // 所有群聊都折叠后，普通群聊模板不存在了，群助手入口仍然保留（空列表），不抢占官方折叠区域
        if (template == null && kept.isNotEmpty()) {
            var fallbackIndex = -1
            for (i in kept.indices) {
                val keepItem = kept[i] ?: continue
                val keepConv = try {
                    XposedHelpers.getObjectField(keepItem, FIELD_A0_CONV)
                } catch (_: Throwable) {
                    null
                } ?: continue
                val keepName = try {
                    XposedHelpers.callMethod(keepConv, "e1") as? String ?: ""
                } catch (_: Throwable) {
                    ""
                }
                if (keepName == FOLD_PARENT_REF || keepName == CONV_BOX_PARENT_REF) continue
                val keepFlag = try {
                    (XposedHelpers.callMethod(keepConv, "F0") as? Long) ?: 0L
                } catch (_: Throwable) {
                    0L
                }
                if ((keepFlag and CONVERSATION_FLAG_PINNED) == 0L) {
                    fallbackIndex = i
                    break
                }
            }
            if (fallbackIndex == -1) {
                for (i in kept.indices) {
                    val keepItem = kept[i] ?: continue
                    val keepConv = try {
                        XposedHelpers.getObjectField(keepItem, FIELD_A0_CONV)
                    } catch (_: Throwable) {
                        null
                    } ?: continue
                    val keepName = try {
                        XposedHelpers.callMethod(keepConv, "e1") as? String ?: ""
                    } catch (_: Throwable) {
                        ""
                    }
                    if (keepName != FOLD_PARENT_REF && keepName != CONV_BOX_PARENT_REF) {
                        fallbackIndex = i
                        break
                    }
                }
            }
            if (fallbackIndex == -1) fallbackIndex = 0
            template = kept[fallbackIndex]
            templateIndex = fallbackIndex
        }

        val foldedNames = LinkedHashSet<String>(foldedInRaw)
        synchronized(foldedLock) { foldedNames.addAll(foldedGroupUsernames) }
        synchronized(snapshotLock) {
            for (name in foldedNames) snapshotMap.remove(name)
            for ((key, value) in snapshot) snapshotMap[key] = value
            chatRoomSnapshot = buildSortedSnapshotLocked()
        }
        // 官方会话列表刷新后，群聊的最新消息预览/未读数快照也随之更新；
        // 二级页面（群助手）如果正开着，稍后按新快照刷新一次列表
        if (snapshot.isNotEmpty()) {
            ChatRoomActivityHook.scheduleRefresh(350L)
        }

        val callNo = ++injectCallCount
        if (isFirstPage && template != null) {
            if (virtualEntryHidden) {
                HookTrace.debug { "$TAG virtual entry hidden, skip main list insert" }
            } else {
                val virtualItem = createVirtualItem(dataSource, template, totalUnread, latestTime, latestPreview)
                if (virtualItem != null) {
                    if (isRecyclerPreload) {
                        // 冷启动预载：先暂存，等 eu5.x 构造结束再塞进首帧展示列表，
                        // 不修改预载的 g() 返回结果，避免后续完整加载时出现两条「群助手」
                        pendingPreloadEntry = PendingPreloadEntry(templateIndex.coerceIn(0, kept.size), virtualItem)
                        HookTrace.debug { "$TAG preload virtual entry stashed idx=$templateIndex unread=$totalUnread" }
                    } else if (templateIndex in 0..kept.size) {
                        kept.add(templateIndex, virtualItem)
                    }
                }
            }
        }

        XposedHelpers.setObjectField(result, FIELD_O0_LIST, kept)

        if (callNo <= 3 || removedCount == 0) {
            HookTrace.debug {
                "$TAG inject: call=$callNo source=${dataSource?.javaClass?.name} raw=${rawList.size} " +
                        "removed=$removedCount kept=${kept.size} folded=${foldedInRaw.size} foldStatus=$foldStatus firstPage=$isFirstPage template=${template != null} " +
                        "preload=$isRecyclerPreload unread=$totalUnread mutedUnread=$mutedUnread ignoredMessageFold=$ignoredMessageFoldCount"
            }
        }
        if (callNo <= 2 && snapshot.isNotEmpty()) {
            snapshot.entries.take(3).forEach { (username, model) ->
                HookTrace.debug { "$TAG snapshot item: $username | ${model.nickname} | ${model.content.take(80)} | ${model.conversationTime}" }
            }
        }
    }

    /**
     * 国内版 8.0.8x 的 RecyclerView 热路径：eu5.m.m 的 type=2/3/4 按 username 合并到 100ms 窗口；
     * type=5（删除）立即执行，先移除该群尚未执行的合并任务，避免旧更新覆盖删除。
     */
    private fun dispatchGroupConversationNotify(dataSource: Any?, username: String, type: Int) {
        if (type == 5) {
            synchronized(pendingNotifyLock) {
                pendingConversationNotifies.remove(username)
            }
            refreshGroupImmediately(dataSource, username, type)
            return
        }
        val (pendingCount, shouldSchedule) = synchronized(pendingNotifyLock) {
            pendingConversationNotifies[username] = PendingConversationNotify(dataSource, type)
            val schedule = !notifyFlushScheduled
            if (schedule) notifyFlushScheduled = true
            pendingConversationNotifies.size to schedule
        }
        HookTrace.debug { "$TAG eu5.m.m notify queued type=$type user=$username pending=$pendingCount" }
        if (shouldSchedule) {
            mainHandler.postDelayed(notifyFlushRunnable, NOTIFY_COALESCE_DELAY_MS)
        }
    }

    /**
     * 非合并路径（旧版 zt5.z.m、删除事件 type=5）：单群立即刷新，同样只在发生变化时失效一次缓存。
     */
    private fun refreshGroupImmediately(dataSource: Any?, username: String, type: Int) {
        if (refreshSingleChatRoom(dataSource, username, type)) {
            io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.message.MessageFactory.invalidateChatRoomCache()
            scheduleFullRefresh()
            ChatRoomActivityHook.scheduleRefresh(150L)
        }
    }

    /**
     * 某个群聊会话发生变更（收到新消息等）时，不等 LauncherUI 主列表整表重载，
     * 先用官方数据源的 h(username) 实时构建这条群聊最新的官方 a0（官方已经把摘要处理成昵称/小程序名等文案），
     * 更新到快照里，二级页面随即刷新就能显示最新消息预览。
     * 返回 true 表示需要刷新主列表/二级页；返回 false 表示会话内容与旧快照完全一致，可安全跳过。
     * 删除类事件（type=5 等）h() 可能返回 null，保留旧快照不影响（群聊还在 DB 里才会被二级页列出）。
     */
    private fun refreshSingleChatRoom(dataSource: Any?, username: String, type: Int): Boolean {
        try {
            if (dataSource == null) return true
            val fresh = try {
                XposedHelpers.callMethod(dataSource, "h", username)
            } catch (t: Throwable) {
                HookTrace.error("$TAG refreshSingleChatRoom h() error: ${HookTrace.describeThrowable(t)}")
                return true
            }
            if (fresh == null) {
                HookTrace.debug { "$TAG refreshSingleChatRoom: h($username) null type=$type" }
                return true
            }
            val conv = XposedHelpers.getObjectField(fresh, FIELD_A0_CONV) ?: return true
            val parentRef = getParentRef(conv)
            val foldStatus = getFoldStatus()
            val pinned = isPinned(conv)
            val folded = isFoldedGroup(username, conv, foldStatus)
            val foldReason = when {
                parentRef == CONV_BOX_PARENT_REF -> "conv_box"
                folded -> "pinned_in_fold_area"
                foldStatus == FOLD_STATUS_OFF && parentRef == FOLD_PARENT_REF && pinned -> "ignored_message_fold_off"
                else -> "normal"
            }
            if (folded) addFoldedUsername(username) else removeFoldedUsername(username)
            if (folded) {
                val removed = synchronized(snapshotLock) { snapshotMap.remove(username) != null }
                if (removed) {
                    synchronized(snapshotLock) { chatRoomSnapshot = buildSortedSnapshotLocked() }
                    ChatRoomActivityHook.scheduleRefresh(150L)
                }
                HookTrace.debug { "$TAG refreshSingleChatRoom folded, skip group assistant user=$username type=$type parentRef=$parentRef pinned=$pinned foldStatus=$foldStatus foldReason=$foldReason removed=$removed" }
                // 已经折叠且本来就不在群助手快照中时无需再触发 DB 刷新/主列表刷新
                return removed
            }
            val model = buildChatInfoModel(fresh, conv)
            val previous = synchronized(snapshotLock) { snapshotMap[username] }
            if (previous != null && isSameDisplayModel(previous, model)) {
                HookTrace.debug {
                "$TAG refreshSingleChatRoom unchanged type=$type user=$username parentRef=$parentRef " +
                        "pinned=$pinned foldStatus=$foldStatus foldReason=$foldReason"
            }
                return false
            }
            val previousUnread = previous?.unReadCount ?: 0
            val previousTime = previous?.field_conversationTime ?: 0L
            synchronized(snapshotLock) {
                snapshotMap[username] = model
                chatRoomSnapshot = buildSortedSnapshotLocked()
            }
            if (virtualEntryHidden && (model.unReadCount > previousUnread || model.field_conversationTime > previousTime)) {
                virtualEntryHidden = false
                HookTrace.debug { "$TAG virtual entry restored by new group message user=$username unread=${model.unReadCount}" }
                scheduleFullRefresh()
            }
            HookTrace.debug {
                "$TAG refreshSingleChatRoom ok type=$type user=$username parentRef=$parentRef pinned=$pinned " +
                        "foldStatus=$foldStatus foldReason=$foldReason content=${model.content.take(60)} time=${model.conversationTime}"
            }
            return true
        } catch (t: Throwable) {
            HookTrace.error("$TAG refreshSingleChatRoom error: ${HookTrace.describeThrowable(t)}")
            return true
        }
    }

    private fun isSameDisplayModel(previous: ChatInfoModel, current: ChatInfoModel): Boolean {
        return previous.field_username.toString() == current.field_username.toString() &&
                previous.field_nickname.toString() == current.field_nickname.toString() &&
                previous.nickname == current.nickname &&
                previous.field_content.toString() == current.field_content.toString() &&
                previous.content == current.content &&
                previous.field_conversationTime == current.field_conversationTime &&
                previous.conversationTime == current.conversationTime &&
                previous.field_unReadCount == current.field_unReadCount &&
                previous.unReadCount == current.unReadCount &&
                previous.field_unReadMuteCount == current.field_unReadMuteCount &&
                previous.unReadMuteCount == current.unReadMuteCount &&
                previous.field_flag == current.field_flag &&
                previous.stickyFlag == current.stickyFlag &&
                previous.chatRoomMuteFlag == current.chatRoomMuteFlag
    }

    /**
     * eu5.x 构造结束后，把冷启动预载阶段暂存的虚拟「群助手」插进它的展示列表
     * （cy3.d0.I -> ConcurrentMvvmList.f174390r，适配器 getItemCount/getItem 读的就是这个列表），
     * 这样第一帧就能看到入口，不用等 MvvmList 的第二次完整加载。
     */
    private fun applyPendingPreloadToAdapter(adapter: Any) {
        if (virtualEntryHidden) {
            pendingPreloadEntry = null
            HookTrace.debug { "$TAG applyPendingPreload: virtual entry hidden, skip" }
            return
        }
        val pending = pendingPreloadEntry ?: return
        pendingPreloadEntry = null
        try {
            val mvvmList = XposedHelpers.getObjectField(adapter, "I")
            val currentList = findMvvmDisplayList(mvvmList)
            if (currentList == null) {
                HookTrace.debug { "$TAG applyPendingPreload: display list not found in ${mvvmList.javaClass.name}" }
                return
            }
            if (containsVirtualItem(currentList)) {
                HookTrace.debug { "$TAG applyPendingPreload: virtual already exists" }
                return
            }
            val idx = pending.index.coerceIn(0, currentList.size)
            @Suppress("UNCHECKED_CAST")
            (currentList as ArrayList<Any>).add(idx, pending.item)
            HookTrace.debug { "$TAG applyPendingPreload ok: idx=$idx size=${currentList.size}" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG applyPendingPreload failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 找 ConcurrentMvvmList 当前展示列表（适配器 getItemCount/getItem 读的那一个）。
     * jadx 反混淆后显示成 f174390r，dex 里的真实字段名是 r；两个名字都试一下，再兜底按字段类型扫描。
     */
    private fun findMvvmDisplayList(mvvmList: Any): ArrayList<*>? {
        for (name in arrayOf("r", "f174390r")) {
            try {
                val value = XposedHelpers.getObjectField(mvvmList, name)
                if (value is ArrayList<*>) return value
            } catch (_: Throwable) {
            }
        }
        return try {
            var fallback: ArrayList<*>? = null
            val names = ArrayList<String>()
            for (field in mvvmList.javaClass.declaredFields) {
                names.add("${field.name}:${field.type.simpleName}")
                if (ArrayList::class.java.isAssignableFrom(field.type)) {
                    field.isAccessible = true
                    val value = field.get(mvvmList) as? ArrayList<*> ?: continue
                    // 展示列表初始化时塞的是预载数据（至少有一条），优先选非空列表
                    if (fallback == null || value.isNotEmpty()) fallback = value
                }
            }
            if (fallback == null) {
                HookTrace.debug { "$TAG findMvvmDisplayList fields=${names.joinToString()}" }
            }
            fallback
        } catch (t: Throwable) {
            HookTrace.error("$TAG findMvvmDisplayList scan error: ${HookTrace.describeThrowable(t)}")
            null
        }
    }

    private fun containsVirtualItem(list: List<*>): Boolean {
        for (element in list) {
            val item = element ?: continue
            try {
                val conv = XposedHelpers.getObjectField(item, FIELD_A0_CONV) ?: continue
                val username = XposedHelpers.callMethod(conv, "e1") as? String
                if (username == VIRTUAL_USERNAME) return true
            } catch (_: Throwable) {
            }
        }
        return false
    }

    @Volatile
    private var muteHelperErrorLogged = false

    /**
     * 官方「消息免打扰」判断：o61.e2.U(username) -> T(contactStorage.get(username, true))，
     * 和微信会话列表里显示免打扰图标的判断是同一套逻辑，避免自己解析 a4.type 位出错。
     */
    private fun isConversationMuted(username: String): Boolean {
        if (username.isEmpty()) return false
        return try {
            val cls = XposedHelpers.findClass(CLS_E2, RuntimeInfo.classloader)
            XposedHelpers.callStaticMethod(cls, "U", username) as? Boolean ?: false
        } catch (t: Throwable) {
            if (!muteHelperErrorLogged) {
                muteHelperErrorLogged = true
                HookTrace.error("$TAG isConversationMuted error: ${HookTrace.describeThrowable(t)}")
            }
            false
        }
    }

    private fun getParentRef(conv: Any): String? {
        return try {
            XposedHelpers.callMethod(conv, "T0") as? String
        } catch (_: Throwable) {
            null
        }
    }

    private fun isPinned(conv: Any): Boolean {
        val flag = try {
            XposedHelpers.callMethod(conv, "F0") as? Long ?: 0L
        } catch (_: Throwable) {
            0L
        }
        return (flag and CONVERSATION_FLAG_PINNED) != 0L
    }

    private fun getFoldStatus(): Int {
        return try {
            val cl = RuntimeInfo.classloader
            val p4Class = XposedHelpers.findClass(CLS_P4, cl)
            val prefs = XposedHelpers.callStaticMethod(p4Class, "R", FOLD_CONFIG_PREFS)
            (XposedHelpers.callMethod(prefs, "o", FOLD_STATUS_KEY, 65536) as? Int) ?: 65536
        } catch (_: Throwable) {
            65536
        }
    }

    /** 供 MessageFactory 生成二级页 SQL 时判断官方折叠区是否启用 */
    fun isFoldFolderEnabled(): Boolean = getFoldStatus() != FOLD_STATUS_OFF

    private fun queryConversation(username: String): Any? {
        if (username.isEmpty()) return null
        return try {
            val cl = RuntimeInfo.classloader
            val base = XposedHelpers.callStaticMethod(XposedHelpers.findClass("o61.i9", cl), "b")
            val storage = XposedHelpers.callMethod(base, "s")
            XposedHelpers.callMethod(storage, "q", username)
        } catch (_: Throwable) {
            null
        }
    }

    private fun addFoldedUsername(username: String) {
        if (username.isEmpty()) return
        synchronized(foldedLock) { foldedGroupUsernames.add(username) }
    }

    private fun removeFoldedUsername(username: String) {
        if (username.isEmpty()) return
        synchronized(foldedLock) { foldedGroupUsernames.remove(username) }
    }

    private fun isFoldedGroup(username: String, conv: Any?, foldStatus: Int): Boolean {
        if (conv == null) return false
        val parentRef = getParentRef(conv)
        // “消息免打扰 -> 折叠该聊天”会写 conversationboxservice，且 foldStatus 仍可能是 65536，
        // 这是用户明确折叠的群聊，任何折叠状态下都按已折叠处理。
        if (parentRef == CONV_BOX_PARENT_REF) return true
        // 官方 n4.O() 在 foldStatus=65536/262144 时会把 message_fold 当作主列表普通会话查询；
        // 官方 n4.K(conv) 也只有在 foldStatus != 65536 且会话置顶时才返回 true。
        // foldStatus=65536 表示官方折叠区未启用，此时 parentRef=message_fold 只是官方
        // n4.j(conv,false) 对“置顶且未读为 0”会话的存储维护，不能据此把置顶群移出群助手。
        if (foldStatus == FOLD_STATUS_OFF) return false
        // 折叠区启用时官方按置顶 flag 判定折叠成员（n4.M + foldStatus != 65536），
        // 展开态即使 parentRef 被清空，置顶群仍属于官方折叠区。
        return isPinned(conv)
    }

    private fun handleFoldBatchNotify(payload: String) {
        try {
            val names = payload.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            if (names.isEmpty()) return
            val groupNames = names.filter { it.endsWith("@chatroom") && !isWhiteList(it) }
            val foldStatus = getFoldStatus()
            val foldedGroups = ArrayList<String>()
            // type=8 的 payload 只是本次批量更新 parentRef 的 username 名单，既可能是折叠也可能是展开/清空，
            // 不能再把名单里的群聊无条件当作折叠群。逐个回查官方会话存储，按官方当前状态重新判定。
            for (name in groupNames) {
                val conv = queryConversation(name)
                if (conv == null) {
                    removeFoldedUsername(name)
                    continue
                }
                val folded = isFoldedGroup(name, conv, foldStatus)
                HookTrace.debug {
                    "$TAG fold batch notify item user=$name parentRef=${getParentRef(conv)} " +
                            "pinned=${isPinned(conv)} folded=$folded foldStatus=$foldStatus"
                }
                if (folded) {
                    addFoldedUsername(name)
                    foldedGroups.add(name)
                } else {
                    removeFoldedUsername(name)
                }
            }
            purgeFoldedFromSnapshot(foldedGroups)
            // 折叠关系变化会让 SQL 查询结果变化，清一次 MessageFactory 缓存确保二级页重新查 DB
            io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.message.MessageFactory.invalidateChatRoomCache()
            HookTrace.debug {
                "$TAG fold batch notify names=${names.size} groups=${groupNames.size} folded=${foldedGroups.size} " +
                        "foldStatus=$foldStatus sample=${names.take(3).joinToString(",")}"
            }
            scheduleFullRefresh()
            ChatRoomActivityHook.scheduleRefresh(120L)
        } catch (t: Throwable) {
            HookTrace.error("$TAG handleFoldBatchNotify error: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun purgeFoldedFromSnapshot(names: Collection<String>) {
        if (names.isEmpty()) return
        var changed = false
        synchronized(snapshotLock) {
            for (name in names) {
                if (snapshotMap.remove(name) != null) changed = true
            }
            if (changed) chatRoomSnapshot = buildSortedSnapshotLocked()
        }
        if (changed) ChatRoomActivityHook.scheduleRefresh(120L)
    }

    private fun isWhiteList(username: String): Boolean {
        return try {
            AppSaveInfo.getWhiteList(AppSaveInfo.WHITE_LIST_CHAT_ROOM).contains(username)
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * 新建一条 zt5.a0 虚拟会话（每次刷新都是新对象，
     * 不能复用旧对象，否则 MvvmList 的差异比较会认为没变化而不刷新界面）
     */
    private fun createVirtualItem(
            dataSource: Any?,
            template: Any,
            totalUnread: Int,
            latestTime: Long,
            latestPreview: CharSequence
    ): Any? {
        val a0Class = XposedHelpers.findClass(CLS_A0, RuntimeInfo.classloader)
        val m4Class = XposedHelpers.findClass(CLS_M4, RuntimeInfo.classloader)

        val templateConv = XposedHelpers.getObjectField(template, FIELD_A0_CONV)

        val conv = XposedHelpers.newInstance(m4Class)
        XposedHelpers.callMethod(conv, "d2", VIRTUAL_USERNAME)   // setUsername

        if (totalUnread > 0) {
            runCatching { XposedHelpers.callMethod(conv, "Y1", totalUnread) } // setUnReadCount
        }
        if (latestTime > 0) {
            runCatching { XposedHelpers.callMethod(conv, "l1", latestTime) } // setConversationTime
        }
        // 沿用模板群聊的 flag（用于排序/展示），但清掉「置顶」位：
        // 群助手入口不跟官方置顶状态走，有群聊置顶时入口也不会被自动置顶
        val rawFlag = XposedHelpers.callMethod(templateConv, "F0") as? Long ?: 0L
        val flag = rawFlag and CONVERSATION_FLAG_PINNED.inv()
        runCatching { XposedHelpers.callMethod(conv, "s1", flag) } // setFlag

        // 先让官方的 zt5.e.d(m4, a4) 来构建 a0：
        // a0 里除名字/时间/摘要/未读类型外，还有一批展示状态字段（左侧图标资源 id、各种 boolean 标记等），
        // 官方 d() 会按真实会话的规则把它们全部填好；之前直接 new a0() 这些字段全是默认值 0，
        // 绑定第一帧就因 drawable 资源 id=0 抛 Resources$NotFoundException 闪退。
        val builtByOfficial = tryBuildItemByOfficial(dataSource, conv)

        val virtual: Any = if (builtByOfficial != null) {
            builtByOfficial
        } else {
            // 官方构建失败（返回 null / 抛异常）时退回手工构建，
            // 并把其余字段从模板群聊项上抄过来（保持和真实会话一样的合法取值）
            val manual = XposedHelpers.newInstance(a0Class)
            copyNonDisplayFields(template, manual)
            manual
        }

        // 以下是虚拟会话自己的展示字段，统一覆盖成模块要的样子
        XposedHelpers.setObjectField(virtual, FIELD_A0_CONV, conv)
        XposedHelpers.setObjectField(virtual, FIELD_A0_NAME_SEQ, VIRTUAL_NICKNAME)
        XposedHelpers.setObjectField(virtual, FIELD_A0_NAME_STR, VIRTUAL_NICKNAME)
        // 摘要仿官方服务号：只显示最新一条群消息的「群名: 内容预览」
        val summary: CharSequence = if (latestPreview.isNotEmpty()) latestPreview else "暂无群聊新消息"
        XposedHelpers.setObjectField(virtual, FIELD_A0_CONTENT, summary)

        // 时间文案复用官方数据源的格式化逻辑 e.f(m4)
        val timeText: CharSequence = if (latestTime > 0 && dataSource != null) {
            try {
                XposedHelpers.callMethod(dataSource, "f", conv) as? CharSequence ?: ""
            } catch (t: Throwable) {
                ""
            }
        } else {
            ""
        }
        XposedHelpers.setObjectField(virtual, FIELD_A0_TIME, timeText)

        // 未读展示类型，官方在 e.e() 里用的是 c4.b(conv)
        try {
            val unreadType = XposedHelpers.callStaticMethod(
                    XposedHelpers.findClass(CLS_UNREAD_TYPE, RuntimeInfo.classloader), "b", conv)
            if (unreadType is Int) {
                XposedHelpers.setObjectField(virtual, FIELD_A0_UNREAD_TYPE, unreadType)
            }
        } catch (t: Throwable) {
            HookTrace.error("$TAG c4.b error: ${HookTrace.describeThrowable(t)}")
        }

        if (injectCallCount < 3) {
            dumpA0Fields("template a0:", template)
            dumpA0Fields("virtual a0:", virtual)
        }

        return virtual
    }

    /**
     * 调用官方的 item 构建方法 zt5.e.d(com.tencent.mm.storage.m4, com.tencent.mm.storage.a4)：
     * 传入虚拟会话的 m4 和 null 联系人（官方 h() 也是直接传 null 的，缺联系人时有兜底分支）。
     */
    private fun tryBuildItemByOfficial(dataSource: Any?, conv: Any): Any? {
        if (dataSource == null) return null
        return try {
            val a0Class = XposedHelpers.findClass(CLS_A0, RuntimeInfo.classloader)
            val m4Class = XposedHelpers.findClass(CLS_M4, RuntimeInfo.classloader)
            val a4Class = XposedHelpers.findClass(CLS_A4, RuntimeInfo.classloader)
            val buildMethod = XposedHelpers.findMethodExact(CLS_E, RuntimeInfo.classloader, "d", m4Class, a4Class)
            val item = buildMethod.invoke(dataSource, conv, null)
            if (item != null && a0Class.isInstance(item)) {
                item
            } else {
                HookTrace.debug { "$TAG tryBuildItemByOfficial got unexpected result: $item" }
                null
            }
        } catch (t: Throwable) {
            HookTrace.error("$TAG tryBuildItemByOfficial failed: ${HookTrace.describeThrowable(t)}")
            null
        }
    }

    /** zt5.a0 里除 d/e/f/g/h/A 之外的展示状态字段（真实短名） */
    private val NON_DISPLAY_A0_FIELDS = arrayOf("i", "m", "n", "o", "p", "q", "r", "s", "t", "u", "v", "w", "x", "y", "z")

    private fun copyNonDisplayFields(from: Any, to: Any) {
        for (name in NON_DISPLAY_A0_FIELDS) {
            try {
                XposedHelpers.setObjectField(to, name, XposedHelpers.getObjectField(from, name))
            } catch (_: Throwable) {
            }
        }
    }

    private fun dumpA0Fields(tag: String, item: Any) {
        if (!HookTrace.isDebug) return
        try {
            val sb = StringBuilder("$TAG $tag ")
            for (name in arrayOf("i", "m", "n", "o", "w", "A", "p", "q", "r", "s", "t", "u", "v", "y")) {
                val value = try {
                    XposedHelpers.getObjectField(item, name)
                } catch (_: Throwable) {
                    "?"
                }
                sb.append(name).append('=').append(value).append(' ')
            }
            val xDesc = try {
                XposedHelpers.getObjectField(item, "x")?.javaClass?.simpleName ?: "null"
            } catch (_: Throwable) {
                "?"
            }
            sb.append("x=").append(xDesc)
            HookTrace.debug { sb.toString() }
        } catch (_: Throwable) {
        }
    }

    /**
     * 用官方 a0 里已经格式化好的群名/摘要拼「最新一条消息预览」：
     * 服务号同款文案「139考研: 27考研结束，28考研怎么开始？先看真...」
     */
    private fun buildMessagePreview(item: Any): CharSequence {
        val name = (XposedHelpers.getObjectField(item, FIELD_A0_NAME_SEQ) as? CharSequence)?.toString()
                ?: (XposedHelpers.getObjectField(item, FIELD_A0_NAME_STR) as? String)
                ?: ""
        val content = (XposedHelpers.getObjectField(item, FIELD_A0_CONTENT) as? CharSequence)?.toString() ?: ""
        val cleanContent = content.replace('\n', ' ').trim()
        val cleanName = name.replace('\n', ' ').trim()
        return when {
            cleanName.isNotEmpty() && cleanContent.isNotEmpty() -> "$cleanName: $cleanContent"
            cleanContent.isNotEmpty() -> cleanContent
            else -> ""
        }
    }

    /**
     * 把官方 zt5.a0 转成模块自己的 ChatInfoModel，供群聊列表二级界面使用
     */
    private fun buildChatInfoModel(item: Any, conv: Any): ChatInfoModel {
        val displayName = (XposedHelpers.getObjectField(item, FIELD_A0_NAME_SEQ) as? CharSequence)
                ?: (XposedHelpers.getObjectField(item, FIELD_A0_NAME_STR) as? String)
                ?: ""
        val content = (XposedHelpers.getObjectField(item, FIELD_A0_CONTENT) as? CharSequence) ?: ""
        val timeText = (XposedHelpers.getObjectField(item, FIELD_A0_TIME) as? CharSequence) ?: ""

        val unread = (XposedHelpers.callMethod(conv, "Y0") as? Int) ?: 0
        val time = (XposedHelpers.callMethod(conv, "w0") as? Long) ?: 0L
        val flagValue = (XposedHelpers.callMethod(conv, "F0") as? Long) ?: 0L

        return ChatInfoModel().apply {
            field_username = XposedHelpers.callMethod(conv, "e1") as? String ?: ""
            field_nickname = displayName
            nickname = displayName.toString().ifEmpty { "群聊" }
            field_content = content
            this.content = content.toString()
            field_conversationTime = time
            conversationTime = timeText.toString()
            field_unReadCount = unread
            unReadCount = unread
            field_unReadMuteCount = 0
            unReadMuteCount = 0
            field_flag = flagValue
            // 官方置顶标记：flag 的 0x4000000000000000 位
            stickyFlag = if ((flagValue and 0x4000000000000000L) != 0L) 1L else 0L
            // 二级页面适配器里 chatRoomMuteFlag=true 表示「正常群」，显示未读数字
            chatRoomMuteFlag = true
        }
    }

    /**
     * 群聊有新增/更新/删除时，防抖触发全量刷新列表，
     * 刷新后会再次走到 g()，从而更新虚拟会话上的未读数摘要。
     */
    /**
     * 主页长按群助手入口 → 不显示该聊天 / 删除该聊天：
     * 群助手是内存虚拟会话，没有数据库记录可以删，所以这里先把主页入口隐藏，
     * 等有群聊收到新消息（未读数或会话时间增加）时自动重新出现。
     */
    fun hideVirtualEntry(reason: String) {
        try {
            virtualEntryHidden = true
            HookTrace.debug { "$TAG hideVirtualEntry: $reason -> main list refresh" }
            scheduleFullRefresh()
        } catch (t: Throwable) {
            HookTrace.error("$TAG hideVirtualEntry error: ${HookTrace.describeThrowable(t)}")
        }
    }

    fun scheduleFullRefresh() {
        mainHandler.post {
            pendingRefresh?.let { mainHandler.removeCallbacks(it) }
            val runnable = Runnable {
                var done = false
                // ListView 分支：zt5.r.b()
                val controller = listController
                if (controller != null) {
                    try {
                        XposedHelpers.callMethod(controller, "b")
                        done = true
                    } catch (t: Throwable) {
                        HookTrace.error("$TAG listController.b error: ${HookTrace.describeThrowable(t)}")
                    }
                }
                // RecyclerView 分支：
                // eu5.x.U2() = forceResetAllData -> ConcurrentMvvmList.submitRefreshAll -> 重新走数据源 g()，
                // 我们才能在 g() 的 hook 里重新统计未读数/最新摘要并生成新的虚拟会话。
                // （之前误调了 t6()，它只是 frozenNotify，不会重新查询会话列表，主界面因此不刷新）
                val adapter = recyclerAdapter
                if (adapter != null) {
                    try {
                        XposedHelpers.callMethod(adapter, "U2")
                        done = true
                        HookTrace.debug { "$TAG scheduleFullRefresh -> adapter.U2(forceResetAllData)" }
                    } catch (t: Throwable) {
                        HookTrace.error("$TAG recyclerAdapter.U2 error: ${HookTrace.describeThrowable(t)}")
                    }
                }
                if (!done) {
                    HookTrace.error("$TAG scheduleFullRefresh: no refresh target (controller=${controller != null}, adapter=${adapter != null})")
                }
            }
            pendingRefresh = runnable
            mainHandler.postDelayed(runnable, 250)
        }
    }

    /**
     * 打开群聊列表二级界面。
     * 新版本官方列表不再经过旧 Adapter，旧 setActivity 链路不会触发 start()，
     * 所以这里兜底先把 View init 一遍。
     */
    private fun showChatRoomList() {
        mainHandler.post {
            try {
                val presenter = RuntimeInfo.chatRoomViewPresenter ?: run {
                    HookTrace.error("$TAG showChatRoomList, chatRoomViewPresenter is null")
                    return@post
                }
                val pv = presenter.presenterView
                HookTrace.debug {
                    "$TAG showChatRoomList: isStarted=${presenter.isStarted()} " +
                            "presenterView=${pv.width}x${pv.height} vis=${pv.visibility} " +
                            "parent=${pv.parent?.javaClass?.name} parentSize=${(pv.parent as? View)?.width}x${(pv.parent as? View)?.height}"
                }
                if (!presenter.isStarted()) {
                    presenter.start()
                }
                HookTrace.debug { "$TAG showChatRoomList: start done, call show()" }
                presenter.show()
                HookTrace.debug { "$TAG showChatRoomList: show() returned" }
            } catch (t: Throwable) {
                HookTrace.error("$TAG showChatRoomList error: ${android.util.Log.getStackTraceString(t)}")
            }
        }
    }
}