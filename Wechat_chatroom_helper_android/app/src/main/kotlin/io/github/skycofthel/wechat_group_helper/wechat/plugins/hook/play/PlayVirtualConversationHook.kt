package io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.play

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel
import io.github.skycofthel.wechat_group_helper.wechat.manager.DrawableMaker
import io.github.skycofthel.wechat_group_helper.wechat.plugins.HookTrace
import io.github.skycofthel.wechat_group_helper.wechat.plugins.RuntimeInfo
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Field
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.ArrayList

/**
 * Google Play 版微信（iq5 / oq5 / lh5 / storage.l4 架构）的群助手主列表实现。
 *
 * 与国内版 VirtualConversationHook 业务一致，只是类名/短字段名全部换成 Play 版源码里的：
 *   iq5.e.g(iq5.n0) -> iq5.o0.b ArrayList<iq5.a0>
 *   iq5.a0: d=conv, e=名称(CharSequence), f=名称(String), g=时间, h=摘要, i=左侧图标状态, A=未读展示类型
 *   storage.l4: i1()用户名, c1()未读数, A0()时间, H0()flag, h2()是否置顶, h2 的置顶位=0x4000000000000000
 *   点击 z2.b(Activity, View, l4, int, u2)
 *   长按 x3.onItemLongClick(...)，新增图标绑定 iq5.j0.a(int, iq5.s, iq5.a0, l4)
 *
 * 虚拟会话只存在内存里，不写 rconversation。
 */
object PlayVirtualConversationHook {

    private const val TAG = "PlayVirtualConversationHook"

    const val VIRTUAL_USERNAME = "chatroom_helper_message_box"
    private const val VIRTUAL_NICKNAME = "群助手"

    private const val CLS_E = "iq5.e"
    private const val CLS_A0 = "iq5.a0"
    private const val CLS_N0 = "iq5.n0"
    private const val CLS_Z = "iq5.z"
    private const val CLS_LAYOUT_S = "iq5.s"
    private const val CLS_ITEM_BINDER = "iq5.j0"
    private const val CLS_RECYCLER_ADAPTER = "oq5.v"
    private const val CLS_LEGACY_ADAPTER = "iq5.a1"
    private const val CLS_RECYCLER_DATA_SOURCE = "oq5.l"
    private const val CLS_L4 = "com.tencent.mm.storage.l4"
    private const val CLS_Z3 = "com.tencent.mm.storage.z3"
    private const val CLS_CLICK = "com.tencent.mm.ui.conversation.z2"
    private const val CLS_LONG_CLICK = "com.tencent.mm.ui.conversation.x3"
    private const val CLS_UNREAD_TYPE = "com.tencent.mm.ui.conversation.c4"
    private const val CLS_MENU_POPUP = "fw5.s0"
    private const val CLS_MENU_SELECTED_LISTENER = "gl5.u4"

    private const val CONVERSATION_FLAG_PINNED = 0x4000000000000000L
    private const val FOLD_PARENT_REF = "message_fold"
    private const val CONV_BOX_PARENT_REF = "conversationboxservice"
    private const val FOLD_STATUS_OFF = 65536
    private const val FOLD_STATUS_COLLAPSED = 131072
    private const val CLS_P4 = "com.tencent.mm.sdk.platformtools.p4"
    private const val CLS_SINGLE_CHAT_INFO_UI = "com.tencent.mm.ui.SingleChatInfoUI"
    private const val CLS_J2 = "ln.j2"
    private const val CLS_IJ5_X = "ij5.x"
    private const val CLS_IJ5_Y = "ij5.y"
    private const val CLS_M4 = "com.tencent.mm.storage.m4"
    private const val CLS_H9 = "c61.h9"
    private const val FOLD_CONFIG_PREFS = "message_fold_config2"
    private const val FOLD_STATUS_KEY = "fold_button_status_int_sync"
    private const val FOLD_SETTING_PREF_KEY = "room_set_to_conv_box"
    private const val ATTR_FLAG_REFOLD = 2 // SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING，官方用作“待重新折叠”标记位

    private const val FIELD_O0_LIST = "b"
    private const val FIELD_N0_FLAG_CURSOR = "c"
    private const val FIELD_A0_CONV = "d"
    private const val FIELD_A0_NAME_SEQ = "e"
    private const val FIELD_A0_NAME_STR = "f"
    private const val FIELD_A0_TIME = "g"
    private const val FIELD_A0_CONTENT = "h"
    private const val FIELD_A0_LEFT_DRAWABLE = "i"
    private const val FIELD_A0_UNREAD_TYPE = "A"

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

    /**
     * Play 版专属：官方 storage.m4.h/i 会连续多次写入同一个会话，随之触发多条通知。
     * 这里缓存每个群最近一次已应用到群助手快照的完整展示状态（官方 a0 展示字段 + 会话存储字段），
     * 后续通知如果读到的状态完全一致，就不再重新构造 ChatInfoModel、不重建快照、不刷新 UI。
     */
    private data class PlayDisplayState(
            val parentRef: String,
            val foldStatus: Int,
            val flag: Long,
            val attr: Int,
            val unread: Int,
            val time: Long,
            val name: String,
            val content: String,
            val timeText: String,
            val displayType: Int?,
            val muted: Boolean
    )

    private val playStateLock = Any()
    private val lastPlayDisplayStates = LinkedHashMap<String, PlayDisplayState>()

    private val notifyFlushRunnable = Runnable {
        val jobs = synchronized(pendingNotifyLock) {
            val snapshot = pendingConversationNotifies.entries.map { it.key to it.value }
            pendingConversationNotifies.clear()
            notifyFlushScheduled = false
            snapshot
        }
        HookTrace.debug { "$TAG notify flush jobs=${jobs.size} users=${jobs.joinToString(",") { it.first }}" }
        var refreshNeeded = false
        for ((username, job) in jobs) {
            if (refreshSingleChatRoom(job.dataSource, username, job.type)) {
                refreshNeeded = true
            }
        }
        if (refreshNeeded) {
            scheduleFullRefresh()
            PlayChatRoomActivityHook.scheduleRefresh(150L)
        }
    }

    @Volatile
    private var recyclerAdapter: Any? = null

    @Volatile
    private var legacyAdapter: Any? = null

    private class PendingPreloadEntry(val index: Int, val item: Any)

    @Volatile
    private var pendingPreloadEntry: PendingPreloadEntry? = null

    @Volatile
    private var chatRoomSnapshot: ArrayList<ChatInfoModel> = ArrayList()

    private val snapshotLock = Any()
    private val snapshotMap: LinkedHashMap<String, ChatInfoModel> = LinkedHashMap()

    /** 「消息免打扰 → 折叠该聊天」的群聊 username 集合；展开态 Play 会把 parentRef 清空，需要靠事件 8 的名单维持 */
    private val foldedLock = Any()
    private val foldedGroupUsernames: LinkedHashSet<String> = LinkedHashSet()

    @Volatile
    private var virtualEntryHidden = false

    @Volatile
    private var injectCallCount = 0

    @Volatile
    private var diagnosticTargetUsername: String? = null

    private data class FoldConfigSnapshot(val status: Int, val detail: String)

    private val firstPageCursor: Long by lazy {
        try {
            val n0Class = XposedHelpers.findClass(CLS_N0, RuntimeInfo.classloader)
            val fresh = XposedHelpers.newInstance(n0Class)
            XposedHelpers.getLongField(fresh, FIELD_N0_FLAG_CURSOR)
        } catch (_: Throwable) {
            Long.MAX_VALUE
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
        hookRecyclerAndLegacyAdapters()
        hookConversationChangeNotify()
        hookConversationClick()
        hookVirtualEntryAvatar()
        hookMainLongPressMenu()
        // Play 版折叠诊断 Hook（SingleChatInfoUI / parentRefSet / ij5.x / m4.k/h/i）只用于排查，
        // release 不安装，避免每次 m4.h/i 写入都执行额外反射与折叠状态读取。
        if (HookTrace.isDebug) {
            hookFoldDiagnostics()
        }
    }

    // ---------------------------------------------------------------------
    // 1. 主列表数据源
    // ---------------------------------------------------------------------

    private fun hookConversationDataSource() {
        try {
            val cl = RuntimeInfo.classloader
            val n0Class = XposedHelpers.findClass(CLS_N0, cl)
            XposedHelpers.findAndHookMethod(CLS_E, cl, "g", n0Class,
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

    private fun injectVirtualConversation(param: XC_MethodHook.MethodHookParam) {
        val request = param.args.getOrNull(0) ?: return
        val result = param.result ?: return
        val rawList = try {
            XposedHelpers.getObjectField(result, FIELD_O0_LIST) as? ArrayList<*>
        } catch (_: Throwable) {
            null
        } ?: return
        if (rawList.isEmpty()) return

        val dataSource = param.thisObject
        val isFirstPage = try {
            XposedHelpers.getLongField(request, FIELD_N0_FLAG_CURSOR) == firstPageCursor
        } catch (_: Throwable) {
            false
        }
        val foldInfo = getFoldStatusSnapshot()
        val foldStatus = foldInfo.status

        val sourceName = dataSource?.javaClass?.name ?: ""
        // 冷启动时 oq5.v 构造函数先用 pageSize=30 预载一次；此时适配器还没构造完。
        // 暂存虚拟项，等构造结束再塞进首帧展示列表，避免预载与后续完整加载各插一次。
        val isRecyclerPreload = sourceName == CLS_RECYCLER_DATA_SOURCE && recyclerAdapter == null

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
        var pinnedGroupCount = 0
        var parentRefGroupCount = 0
        var attrFlag2GroupCount = 0
        var foldPseudoInRaw = false
        var targetSeenInRaw = false

        for (element in rawList) {
            val item = element ?: continue
            val conv = try {
                XposedHelpers.getObjectField(item, FIELD_A0_CONV)
            } catch (_: Throwable) {
                null
            }
            if (conv == null) {
                kept.add(item)
                continue
            }

            val username = getUserName(conv)
            if (username == diagnosticTargetUsername) {
                targetSeenInRaw = true
                HookTrace.debug { "$TAG inject target inRaw: ${formatConvState(conv)}" }
            }
            if (username == FOLD_PARENT_REF) foldPseudoInRaw = true
            if (!isGroupUsername(username)) {
                kept.add(item)
                continue
            }
            if (isPinned(conv)) pinnedGroupCount++
            val rawParentRef = getParentRef(conv)
            if (!rawParentRef.isNullOrEmpty()) parentRefGroupCount++
            if ((getAttrFlag(conv) and ATTR_FLAG_REFOLD) != 0) attrFlag2GroupCount++
            if (isWhiteList(username)) {
                kept.add(item)
                continue
            }
            val parentRef = rawParentRef
            val folded = isFoldedGroup(username, conv, foldStatus)
            // 只缓存真正位于官方折叠区或启用了“折叠该聊天”的群聊。
            // foldStatus=65536 时 parentRef=message_fold 只是官方 m4.i(conv,false) 对“置顶且无未读”会话的存储状态，
            // 不能当作折叠群，否则置顶群会被从群助手移除并留在首页。
            if (folded) addFoldedUsername(username) else removeFoldedUsername(username)
            if (folded) {
                foldedInRaw.add(username)
                // 已折叠的群聊交给微信官方「折叠的聊天」区域显示，不能再收进群助手
                kept.add(item)
                continue
            }

            val unread = getUnread(conv)
            val displayType = getUnreadDisplayType(conv)
            val muted = displayType != null && displayType != 2
            if (unread > 0) {
                if (muted) mutedUnread += unread else totalUnread += unread
                HookTrace.debug { "$TAG unreadGroup user=$username unread=$unread muted=$muted displayType=$displayType" }
            }
            val time = getConversationTime(conv)
            if (time > latestTime) latestTime = time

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
                snapshot[username] = buildChatInfoModel(item, conv, displayType)
            } catch (t: Throwable) {
                HookTrace.error("$TAG snapshot item error: ${HookTrace.describeThrowable(t)}")
            }

            if (template == null) {
                val isPinned = isPinned(conv)
                if (!isPinned) {
                    template = item
                    templateIndex = kept.size
                } else if (pinnedTemplate == null) {
                    pinnedTemplate = item
                }
            }
            removedCount++
        }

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
                if (!isPinned(keepConv)) {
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
                if (getUserName(keepConv) == FOLD_PARENT_REF || getUserName(keepConv) == CONV_BOX_PARENT_REF) continue
                if (!isPinned(keepConv)) {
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
                    if (getUserName(keepConv) != FOLD_PARENT_REF && getUserName(keepConv) != CONV_BOX_PARENT_REF) {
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
        if (snapshot.isNotEmpty()) {
            PlayChatRoomActivityHook.scheduleRefresh(350L)
        }

        val callNo = ++injectCallCount
        if (isFirstPage && template != null) {
            if (virtualEntryHidden) {
                HookTrace.debug { "$TAG virtual entry hidden, skip main list insert" }
            } else {
                val virtualItem = createVirtualItem(dataSource, template, totalUnread, latestTime, latestPreview)
                if (virtualItem != null) {
                    if (isRecyclerPreload) {
                        pendingPreloadEntry = PendingPreloadEntry(templateIndex.coerceIn(0, kept.size), virtualItem)
                        HookTrace.debug { "$TAG preload virtual entry stashed idx=$templateIndex unread=$totalUnread" }
                    } else if (templateIndex in 0..kept.size) {
                        kept.add(templateIndex, virtualItem)
                    }
                }
            }
        }

        XposedHelpers.setObjectField(result, FIELD_O0_LIST, kept)

        val foldDb = if (HookTrace.isDebug) getMessageFoldSnapshot() else null
        val targetMissing = diagnosticTargetUsername?.let { it.isNotEmpty() && !targetSeenInRaw } ?: false
        HookTrace.debug {
            "$TAG inject: call=$callNo source=$sourceName raw=${rawList.size} " +
                    "removed=$removedCount kept=${kept.size} folded=${foldedInRaw.size} " +
                    "foldStatus=$foldStatus detail=${foldInfo.detail} foldPseudoInRaw=$foldPseudoInRaw " +
                    "pinnedGroups=$pinnedGroupCount parentRefGroups=$parentRefGroupCount attr2Groups=$attrFlag2GroupCount " +
                    "foldDbCount=${foldDb?.first ?: -1} foldDb=${foldDb?.second ?: ""} target=${diagnosticTargetUsername ?: "-"} targetMissing=$targetMissing " +
                    "firstPage=$isFirstPage template=${template != null} preload=$isRecyclerPreload unread=$totalUnread mutedUnread=$mutedUnread"
        }
        if (callNo <= 2 && snapshot.isNotEmpty()) {
            snapshot.entries.take(3).forEach { (username, model) ->
                HookTrace.debug { "$TAG snapshot item: $username | ${model.nickname} | ${model.content.take(80)} | ${model.conversationTime}" }
            }
        }
    }

    // ---------------------------------------------------------------------
    // 2. 适配器捕获 / 刷新
    // ---------------------------------------------------------------------

    private fun hookRecyclerAndLegacyAdapters() {
        try {
            val cl = RuntimeInfo.classloader
            XposedBridge.hookAllConstructors(XposedHelpers.findClass(CLS_RECYCLER_ADAPTER, cl),
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                recyclerAdapter = param.thisObject
                                HookTrace.debug { "$TAG recycler adapter captured: ${param.thisObject?.javaClass?.name}" }
                                applyPendingPreloadToAdapter(param.thisObject)
                            } catch (t: Throwable) {
                                HookTrace.error("$TAG recycler adapter capture error: ${HookTrace.describeThrowable(t)}")
                            }
                        }
                    })
            XposedBridge.hookAllConstructors(XposedHelpers.findClass(CLS_LEGACY_ADAPTER, cl),
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                legacyAdapter = param.thisObject
                                HookTrace.debug { "$TAG legacy adapter captured: ${param.thisObject?.javaClass?.name}" }
                            } catch (_: Throwable) {
                            }
                        }
                    })
            HookTrace.debug { "$TAG hookRecyclerAndLegacyAdapters success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookRecyclerAndLegacyAdapters failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun applyPendingPreloadToAdapter(adapter: Any) {
        if (virtualEntryHidden) {
            pendingPreloadEntry = null
            return
        }
        val pending = pendingPreloadEntry ?: return
        pendingPreloadEntry = null
        try {
            val mvvmList = findMvvmList(adapter)
            val currentList = findMvvmDisplayList(mvvmList)
            if (currentList == null) {
                HookTrace.debug { "$TAG applyPendingPreload: display list not found in ${mvvmList.javaClass.name}" }
                return
            }
            if (containsVirtualItem(currentList)) return
            val idx = pending.index.coerceIn(0, currentList.size)
            @Suppress("UNCHECKED_CAST")
            (currentList as ArrayList<Any>).add(idx, pending.item)
            HookTrace.debug { "$TAG applyPendingPreload ok: idx=$idx size=${currentList.size}" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG applyPendingPreload failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun findMvvmList(adapter: Any): Any {
        for (name in arrayOf("I", "f167904r")) {
            try {
                val v = XposedHelpers.getObjectField(adapter, name)
                if (v != null) return v
            } catch (_: Throwable) {
            }
        }
        var best: Any? = null
        for (field in adapter.javaClass.declaredFields) {
            try {
                field.isAccessible = true
                val v = field.get(adapter) ?: continue
                if (v.javaClass.name.contains("ConcurrentMvvmList") || v.javaClass.name.contains("MvvmList")) {
                    best = v
                    break
                }
            } catch (_: Throwable) {
            }
        }
        return best ?: adapter
    }

    private fun findMvvmDisplayList(mvvmList: Any): ArrayList<*>? {
        for (name in arrayOf("r", "f167904r")) {
            try {
                val value = XposedHelpers.getObjectField(mvvmList, name)
                if (value is ArrayList<*>) return value
            } catch (_: Throwable) {
            }
        }
        return try {
            var fallback: ArrayList<*>? = null
            for (field in mvvmList.javaClass.declaredFields) {
                if (ArrayList::class.java.isAssignableFrom(field.type)) {
                    field.isAccessible = true
                    val value = field.get(mvvmList) as? ArrayList<*> ?: continue
                    if (fallback == null || value.isNotEmpty()) fallback = value
                }
            }
            fallback
        } catch (_: Throwable) {
            null
        }
    }

    private fun containsVirtualItem(list: List<*>): Boolean {
        for (element in list) {
            val item = element ?: continue
            try {
                val conv = XposedHelpers.getObjectField(item, FIELD_A0_CONV) ?: continue
                if (getUserName(conv) == VIRTUAL_USERNAME) return true
            } catch (_: Throwable) {
            }
        }
        return false
    }

    fun scheduleFullRefresh() {
        try {
            mainHandler.post {
                pendingRefresh?.let { mainHandler.removeCallbacks(it) }
                val runnable = Runnable {
                    var done = false
                    val recycler = recyclerAdapter
                    if (recycler != null) {
                        try {
                            XposedHelpers.callMethod(recycler, "U2")
                            done = true
                            HookTrace.debug { "$TAG scheduleFullRefresh -> recyclerAdapter.U2(forceResetAllData)" }
                        } catch (t: Throwable) {
                            HookTrace.error("$TAG recyclerAdapter.U2 error: ${HookTrace.describeThrowable(t)}")
                        }
                    }
                    val legacy = legacyAdapter
                    if (legacy != null) {
                        try {
                            XposedHelpers.callMethod(legacy, "U2")
                            done = true
                            HookTrace.debug { "$TAG scheduleFullRefresh -> legacyAdapter.U2(forceResetAllData)" }
                        } catch (t: Throwable) {
                            HookTrace.error("$TAG legacyAdapter.U2 error: ${HookTrace.describeThrowable(t)}")
                        }
                    }
                    if (!done) {
                        HookTrace.error("$TAG scheduleFullRefresh: no refresh target")
                    }
                }
                pendingRefresh = runnable
                mainHandler.postDelayed(runnable, 250)
            }
        } catch (t: Throwable) {
            HookTrace.error("$TAG scheduleFullRefresh error: ${HookTrace.describeThrowable(t)}")
        }
    }

    // ---------------------------------------------------------------------
    // 3. 会话变更通知
    // ---------------------------------------------------------------------

    private fun hookConversationChangeNotify() {
        try {
            val cl = RuntimeInfo.classloader
            // ListView 分支：iq5.z.m(int, String)
            XposedHelpers.findAndHookMethod(CLS_Z, cl, "m",
                    Int::class.javaPrimitiveType, String::class.java,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            handleConversationNotify(param.thisObject, param.args.getOrNull(0) as? Int, param.args.getOrNull(1) as? String, param)
                        }
                    })
            // RecyclerView 分支：oq5.l.m(ConcurrentMvvmList, int, String)
            XposedBridge.hookAllMethods(XposedHelpers.findClass(CLS_RECYCLER_DATA_SOURCE, cl), "m",
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val args = param.args ?: return
                            if (args.size != 3) return
                            handleConversationNotify(param.thisObject, args[1] as? Int, args[2] as? String, param)
                        }
                    })
            HookTrace.debug { "$TAG hookConversationChangeNotify success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookConversationChangeNotify failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun handleConversationNotify(dataSource: Any?, type: Int?, username: String?, param: XC_MethodHook.MethodHookParam) {
        try {
            if (type == null || username == null) return
            if (type == 8) {
                // 折叠/展开「折叠的聊天」：payload 是官方批量更新的 username（分号拼接）
                handleFoldBatchNotify(username)
                return
            }
            if (!isGroupUsername(username)) return
            if (type != 2 && type != 3 && type != 4 && type != 5) return
            if (isWhiteList(username)) return

            HookTrace.debug { "$TAG notify: type=$type user=$username source=${dataSource?.javaClass?.name}" }

            // 群聊的增量更新不交给官方处理，避免单个群聊又被塞回主列表
            param.result = null
            dispatchGroupConversationNotify(dataSource, username, type)
        } catch (t: Throwable) {
            HookTrace.error("$TAG handleConversationNotify error: ${HookTrace.describeThrowable(t)}")
        }
    }

    /**
     * 会话变更通知分流：
     * - type=2/3/4（新增/更新）按 username 合并到 100ms 窗口，窗口结束时读取最新会话状态刷新一次；
     * - type=5（删除）立即执行，先移除该群尚未执行的合并任务，避免旧更新覆盖删除。
     */
    private fun dispatchGroupConversationNotify(dataSource: Any?, username: String, type: Int) {
        if (type == 5) {
            synchronized(pendingNotifyLock) {
                pendingConversationNotifies.remove(username)
            }
            if (refreshSingleChatRoom(dataSource, username, type)) {
                scheduleFullRefresh()
                PlayChatRoomActivityHook.scheduleRefresh(150L)
            }
            return
        }
        val (pendingCount, shouldSchedule) = synchronized(pendingNotifyLock) {
            pendingConversationNotifies[username] = PendingConversationNotify(dataSource, type)
            val schedule = !notifyFlushScheduled
            if (schedule) notifyFlushScheduled = true
            pendingConversationNotifies.size to schedule
        }
        HookTrace.debug { "$TAG notify queued type=$type user=$username pending=$pendingCount" }
        if (shouldSchedule) {
            mainHandler.postDelayed(notifyFlushRunnable, NOTIFY_COALESCE_DELAY_MS)
        }
    }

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
            val foldInfo = getFoldStatusSnapshot()
            val foldStatus = foldInfo.status
            val pinned = isPinned(conv)
            val folded = isFoldedGroup(username, conv, foldStatus)
            if (folded) addFoldedUsername(username) else removeFoldedUsername(username)
            val foldDb = if (HookTrace.isDebug) getMessageFoldSnapshot() else null
            HookTrace.debug {
                "$TAG refreshSingleChatRoom state type=$type ${formatConvState(conv)} " +
                        "folded=$folded foldStatus=$foldStatus detail=${foldInfo.detail} " +
                        "foldDbCount=${foldDb?.first ?: -1} foldDb=${foldDb?.second ?: ""}"
            }
            if (folded) {
                val removed = synchronized(snapshotLock) { snapshotMap.remove(username) != null }
                if (removed) {
                    synchronized(snapshotLock) { chatRoomSnapshot = buildSortedSnapshotLocked() }
                    synchronized(playStateLock) { lastPlayDisplayStates.remove(username) }
                    PlayChatRoomActivityHook.scheduleRefresh(150L)
                }
                HookTrace.debug { "$TAG refreshSingleChatRoom folded, skip group assistant user=$username type=$type removed=$removed" }
                // 折叠群本来就不在群助手快照里时，后续 m4 写入/通知不再触发任何群助手刷新
                return removed
            }
            val displayType = getUnreadDisplayType(conv)
            val currentState = buildPlayDisplayState(username, fresh, conv, parentRef, foldStatus, displayType)
            val previous = synchronized(snapshotLock) { snapshotMap[username] }
            val previousState = synchronized(playStateLock) { lastPlayDisplayStates[username] }
            if (previous != null && previousState == currentState) {
                HookTrace.debug { "$TAG refreshSingleChatRoom play-state unchanged type=$type user=$username" }
                return false
            }
            val model = buildChatInfoModel(fresh, conv, displayType, currentState.muted)
            if (previous != null && isSameDisplayModel(previous, model)) {
                synchronized(playStateLock) { lastPlayDisplayStates[username] = currentState }
                HookTrace.debug { "$TAG refreshSingleChatRoom unchanged type=$type user=$username" }
                return false
            }
            synchronized(snapshotLock) {
                snapshotMap[username] = model
                chatRoomSnapshot = buildSortedSnapshotLocked()
            }
            synchronized(playStateLock) {
                lastPlayDisplayStates[username] = currentState
                if (lastPlayDisplayStates.size > 500) {
                    val it = lastPlayDisplayStates.entries.iterator()
                    if (it.hasNext()) {
                        it.next()
                        it.remove()
                    }
                }
            }
            val previousUnread = previous?.unReadCount ?: 0
            val previousTime = previous?.field_conversationTime ?: 0L
            if (virtualEntryHidden && (model.unReadCount > previousUnread || model.field_conversationTime > previousTime)) {
                virtualEntryHidden = false
                HookTrace.debug { "$TAG virtual entry restored by new group message user=$username unread=${model.unReadCount}" }
                scheduleFullRefresh()
            }
            HookTrace.debug {
                "$TAG refreshSingleChatRoom ok type=$type user=$username " +
                        "content=${model.content.take(60)} time=${model.conversationTime}"
            }
            return true
        } catch (t: Throwable) {
            HookTrace.error("$TAG refreshSingleChatRoom error: ${HookTrace.describeThrowable(t)}")
            return true
        }
    }

    private fun buildPlayDisplayState(
            username: String,
            item: Any,
            conv: Any,
            parentRef: String?,
            foldStatus: Int,
            displayType: Int?
    ): PlayDisplayState {
        val displayName = (XposedHelpers.getObjectField(item, FIELD_A0_NAME_SEQ) as? CharSequence)?.toString()
                ?: (XposedHelpers.getObjectField(item, FIELD_A0_NAME_STR) as? String)
                ?: ""
        val content = (XposedHelpers.getObjectField(item, FIELD_A0_CONTENT) as? CharSequence)?.toString() ?: ""
        val timeText = (XposedHelpers.getObjectField(item, FIELD_A0_TIME) as? CharSequence)?.toString() ?: ""
        val unread = getUnread(conv)
        val muted = if (unread > 0 && displayType != null) {
            displayType != 2
        } else {
            isConversationMuted(username)
        }
        return PlayDisplayState(
                parentRef = parentRef ?: "",
                foldStatus = foldStatus,
                flag = getFlag(conv),
                attr = getAttrFlag(conv),
                unread = unread,
                time = getConversationTime(conv),
                name = displayName,
                content = content,
                timeText = timeText,
                displayType = displayType,
                muted = muted
        )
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

    // ---------------------------------------------------------------------
    // 4. 点击
    // ---------------------------------------------------------------------

    private fun hookConversationClick() {
        try {
            val cl = RuntimeInfo.classloader
            val clickClass = XposedHelpers.findClass(CLS_CLICK, cl)
            XposedBridge.hookAllMethods(clickClass, "b", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val args = param.args ?: return
                        if (args.size < 3) return
                        val conv = args[2] ?: return
                        if (!CLS_L4.let { conv.javaClass.name == it || XposedHelpers.findClass(it, cl).isInstance(conv) }) return
                        val username = getUserName(conv)
                        if (username != VIRTUAL_USERNAME) return
                        val activity = args[0] as? Activity
                                ?: (args.getOrNull(1) as? View)?.let { findActivity(it.context) }
                        HookTrace.debug { "$TAG virtual conversation clicked" }
                        param.result = true
                        if (activity != null) {
                            PlayChatRoomActivityHook.launch(activity)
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

    // ---------------------------------------------------------------------
    // 5. 虚拟入口头像
    // ---------------------------------------------------------------------

    private fun hookVirtualEntryAvatar() {
        try {
            val cl = RuntimeInfo.classloader
            val j0Class = XposedHelpers.findClass(CLS_ITEM_BINDER, cl)
            val sClass = XposedHelpers.findClass(CLS_LAYOUT_S, cl)
            val a0Class = XposedHelpers.findClass(CLS_A0, cl)
            val l4Class = XposedHelpers.findClass(CLS_L4, cl)
            XposedHelpers.findAndHookMethod(j0Class, "a",
                    Int::class.javaPrimitiveType, sClass, a0Class, l4Class,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                val item = param.args.getOrNull(2) ?: return
                                val conv = XposedHelpers.getObjectField(item, FIELD_A0_CONV) ?: return
                                if (getUserName(conv) != VIRTUAL_USERNAME) return
                                val holder = param.args.getOrNull(1) ?: return
                                val avatar = XposedHelpers.getObjectField(holder, "a") as? ImageView ?: return
                                avatar.setImageDrawable(DrawableMaker.handleAvatarDrawable(avatar.context))
                            } catch (_: Throwable) {
                            }
                        }
                    })
            HookTrace.debug { "$TAG hookVirtualEntryAvatar success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookVirtualEntryAvatar failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    // ---------------------------------------------------------------------
    // 6. 主页长按群助手入口：只保留「不显示该聊天」「删除该聊天」
    // ---------------------------------------------------------------------

    private fun hookMainLongPressMenu() {
        try {
            val cl = RuntimeInfo.classloader
            val x3Class = XposedHelpers.findClass(CLS_LONG_CLICK, cl)
            XposedHelpers.findAndHookMethod(x3Class, "onItemLongClick",
                    android.widget.AdapterView::class.java, View::class.java,
                    Int::class.javaPrimitiveType, Long::class.javaPrimitiveType,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            try {
                                val view = param.args.getOrNull(1) as? View ?: return
                                val talker = getLongPressTalker(view)
                                if (talker != VIRTUAL_USERNAME) return
                                HookTrace.debug { "$TAG main virtual entry long pressed" }
                                param.result = true
                                showMainVirtualMenu(view)
                            } catch (t: Throwable) {
                                HookTrace.error("$TAG main long press error: ${HookTrace.describeThrowable(t)}")
                            }
                        }
                    })
            HookTrace.debug { "$TAG hookMainLongPressMenu success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookMainLongPressMenu failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun getLongPressTalker(view: View): String? {
        val tag = try {
            view.tag
        } catch (_: Throwable) {
            null
        } ?: return null
        for (name in arrayOf("m", "f323538m")) {
            try {
                val v = XposedHelpers.getObjectField(tag, name)
                if (v is String) return v
            } catch (_: Throwable) {
            }
        }
        // 兜底：扫描 tag 里的 String 字段，查找虚拟 username
        try {
            for (field in tag.javaClass.declaredFields) {
                field.isAccessible = true
                val v = field.get(tag)
                if (v is String && v == VIRTUAL_USERNAME) return v
            }
        } catch (_: Throwable) {
        }
        return null
    }

    private fun showMainVirtualMenu(view: View) {
        val activity = findActivity(view.context) ?: return
        try {
            val cl = RuntimeInfo.classloader
            val popupClass = XposedHelpers.findClass(CLS_MENU_POPUP, cl)
            val popup = XposedHelpers.newInstance(popupClass, activity)
            val listener = View.OnCreateContextMenuListener { menu, _, _ ->
                menu.add(0, 3, 0, "不显示该聊天")
                menu.add(0, 4, 0, "删除该聊天")
            }
            val listenerClass = XposedHelpers.findClass(CLS_MENU_SELECTED_LISTENER, cl)
            val proxy = Proxy.newProxyInstance(listenerClass.classLoader ?: cl, arrayOf<Class<*>>(listenerClass),
                    object : InvocationHandler {
                        override fun invoke(proxy: Any?, method: Method, args: Array<out Any?>?): Any? {
                            if (method.name == "onMMMenuItemSelected") {
                                val item = args?.getOrNull(0) as? MenuItem
                                val title = try {
                                    item?.title?.toString() ?: ""
                                } catch (_: Throwable) {
                                    ""
                                }
                                HookTrace.debug { "$TAG main virtual menu selected id=${item?.itemId} title=$title" }
                                hideVirtualEntry("main menu: $title")
                                return null
                            }
                            return when (method.name) {
                                "equals" -> proxy === args?.getOrNull(0)
                                "hashCode" -> System.identityHashCode(proxy)
                                "toString" -> "PlayMainVirtualMenuProxy"
                                else -> null
                            }
                        }
                    })
            XposedHelpers.callMethod(popup, "g", view, 0, 0L, listener, proxy, 0, 0)
            HookTrace.debug { "$TAG main virtual menu shown via official popup" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG official main menu failed, fallback AlertDialog: ${HookTrace.describeThrowable(t)}")
            try {
                AlertDialog.Builder(activity)
                        .setItems(arrayOf("不显示该聊天", "删除该聊天")) { _, which ->
                            hideVirtualEntry(if (which == 0) "main menu: 不显示该聊天" else "main menu: 删除该聊天")
                        }
                        .show()
            } catch (t2: Throwable) {
                HookTrace.error("$TAG fallback AlertDialog failed: ${HookTrace.describeThrowable(t2)}")
            }
        }
    }

    fun hideVirtualEntry(reason: String) {
        try {
            virtualEntryHidden = true
            HookTrace.debug { "$TAG hideVirtualEntry: $reason -> main list refresh" }
            scheduleFullRefresh()
        } catch (t: Throwable) {
            HookTrace.error("$TAG hideVirtualEntry error: ${HookTrace.describeThrowable(t)}")
        }
    }

    // ---------------------------------------------------------------------
    // 7. 创建虚拟 a0 / 快照
    // ---------------------------------------------------------------------

    private fun createVirtualItem(
            dataSource: Any?,
            template: Any,
            totalUnread: Int,
            latestTime: Long,
            latestPreview: CharSequence
    ): Any? {
        return try {
            val cl = RuntimeInfo.classloader
            val a0Class = XposedHelpers.findClass(CLS_A0, cl)
            val l4Class = XposedHelpers.findClass(CLS_L4, cl)
            val templateConv = XposedHelpers.getObjectField(template, FIELD_A0_CONV)

            val conv = XposedHelpers.newInstance(l4Class, VIRTUAL_USERNAME)
            if (totalUnread > 0) {
                runCatching { XposedHelpers.callMethod(conv, "W1", totalUnread) }
            }
            if (latestTime > 0) {
                runCatching { XposedHelpers.callMethod(conv, "n1", latestTime) }
            }
            val rawFlag = try {
                (XposedHelpers.callMethod(templateConv, "H0") as? Long) ?: 0L
            } catch (_: Throwable) {
                0L
            }
            val flag = rawFlag and CONVERSATION_FLAG_PINNED.inv()
            runCatching { XposedHelpers.callMethod(conv, "u1", flag) }
            // 避免 null 字段进入 l4 的展示逻辑
            runCatching { XposedHelpers.callMethod(conv, "p1", "") }
            runCatching { XposedHelpers.callMethod(conv, "m1", "") }
            runCatching { XposedHelpers.callMethod(conv, "K1", "0") }
            runCatching { XposedHelpers.callMethod(conv, "k1", 0) }
            runCatching { XposedHelpers.callMethod(conv, "b2", 0) }

            val builtByOfficial = tryBuildItemByOfficial(dataSource, conv)
            val virtual: Any = if (builtByOfficial != null) {
                builtByOfficial
            } else {
                val manual = XposedHelpers.newInstance(a0Class)
                copyNonDisplayFields(template, manual)
                manual
            }

            XposedHelpers.setObjectField(virtual, FIELD_A0_CONV, conv)
            XposedHelpers.setObjectField(virtual, FIELD_A0_NAME_SEQ, VIRTUAL_NICKNAME)
            XposedHelpers.setObjectField(virtual, FIELD_A0_NAME_STR, VIRTUAL_NICKNAME)
            val summary: CharSequence = if (latestPreview.isNotEmpty()) latestPreview else "暂无群聊新消息"
            XposedHelpers.setObjectField(virtual, FIELD_A0_CONTENT, summary)
            val timeText: CharSequence = if (latestTime > 0 && dataSource != null) {
                try {
                    XposedHelpers.callMethod(dataSource, "f", conv) as? CharSequence ?: ""
                } catch (_: Throwable) {
                    ""
                }
            } else {
                ""
            }
            XposedHelpers.setObjectField(virtual, FIELD_A0_TIME, timeText)
            // 官方 j0.a 在 i != -1 时直接 getDrawable(i)，虚拟项必须保持 -1 防止 Resource ID 0x0 闪退
            XposedHelpers.setObjectField(virtual, FIELD_A0_LEFT_DRAWABLE, -1)
            // 未读展示类型：2=普通未读数字（主列表显示角标），0=不显示
            XposedHelpers.setObjectField(virtual, FIELD_A0_UNREAD_TYPE, if (totalUnread > 0) 2 else 0)
            // 清掉可能从模板/联系人状态带过来的展示标志，避免虚拟入口出现草稿、免打扰图标、@ 提示等
            runCatching { XposedHelpers.setObjectField(virtual, "q", false) }
            runCatching { XposedHelpers.setObjectField(virtual, "r", false) }
            runCatching { XposedHelpers.setObjectField(virtual, "s", false) }
            runCatching { XposedHelpers.setObjectField(virtual, "u", false) }
            runCatching { XposedHelpers.setObjectField(virtual, "v", false) }
            runCatching { XposedHelpers.setObjectField(virtual, "y", false) }
            runCatching { XposedHelpers.setObjectField(virtual, "z", "") }
            runCatching { XposedHelpers.setObjectField(virtual, "m", -1) }
            runCatching { XposedHelpers.setObjectField(virtual, "n", -1) }

            if (injectCallCount <= 3) {
                HookTrace.debug { "$TAG virtual item created unread=$totalUnread preview=${summary.toString().take(60)}" }
            }
            virtual
        } catch (t: Throwable) {
            HookTrace.error("$TAG createVirtualItem error: ${HookTrace.describeThrowable(t)}")
            null
        }
    }

    private fun tryBuildItemByOfficial(dataSource: Any?, conv: Any): Any? {
        if (dataSource == null) return null
        return try {
            val cl = RuntimeInfo.classloader
            val a0Class = XposedHelpers.findClass(CLS_A0, cl)
            val l4Class = XposedHelpers.findClass(CLS_L4, cl)
            val z3Class = XposedHelpers.findClass(CLS_Z3, cl)
            val buildMethod = XposedHelpers.findMethodExact(CLS_E, cl, "d", l4Class, z3Class)
            val item = buildMethod.invoke(dataSource, conv, null)
            if (item != null && a0Class.isInstance(item)) item else null
        } catch (t: Throwable) {
            HookTrace.error("$TAG tryBuildItemByOfficial failed: ${HookTrace.describeThrowable(t)}")
            null
        }
    }

    private val NON_DISPLAY_A0_FIELDS = arrayOf("j", "k", "m", "n", "o", "p", "q", "r", "s", "t", "u", "v", "w", "x", "y", "z")

    private fun copyNonDisplayFields(from: Any, to: Any) {
        for (name in NON_DISPLAY_A0_FIELDS) {
            try {
                XposedHelpers.setObjectField(to, name, XposedHelpers.getObjectField(from, name))
            } catch (_: Throwable) {
            }
        }
    }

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

    private fun buildChatInfoModel(item: Any, conv: Any, displayType: Int?, mutedOverride: Boolean? = null): ChatInfoModel {
        val displayName = (XposedHelpers.getObjectField(item, FIELD_A0_NAME_SEQ) as? CharSequence)
                ?: (XposedHelpers.getObjectField(item, FIELD_A0_NAME_STR) as? String)
                ?: ""
        val content = (XposedHelpers.getObjectField(item, FIELD_A0_CONTENT) as? CharSequence) ?: ""
        val timeText = (XposedHelpers.getObjectField(item, FIELD_A0_TIME) as? CharSequence) ?: ""
        val unread = getUnread(conv)
        val time = getConversationTime(conv)
        val flagValue = getFlag(conv)
        val userName = getUserName(conv)

        return ChatInfoModel().apply {
            field_username = userName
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
            stickyFlag = if ((flagValue and CONVERSATION_FLAG_PINNED) != 0L) 1L else 0L
            // 二级页面适配器：true=正常群显示未读数字，false=免打扰群显示免打扰图标+红点。
            // c4.b 在未读为 0 时统一返回 0，不能拿它判断“是否免打扰”，所以无未读时单独查联系人免打扰状态。
            val muted = mutedOverride ?: if (unread > 0 && displayType != null) {
                displayType != 2
            } else {
                isConversationMuted(userName)
            }
            chatRoomMuteFlag = !muted
        }
    }

    // ---------------------------------------------------------------------
    // 工具方法：全部使用 Play 源码里的真实短方法名/短字段名
    // ---------------------------------------------------------------------

    // ---------------------------------------------------------------------
    // 7. 折叠诊断 Hook（仅 debug 日志用，不改变官方行为）
    // ---------------------------------------------------------------------

    private fun hookFoldDiagnostics() {
        val cl = RuntimeInfo.classloader

        // 聊天设置页：「消息免打扰 -> 折叠该聊天」开关 key=room_set_to_conv_box
        try {
            val prefClass = XposedHelpers.findClass("com.tencent.mm.ui.base.preference.Preference", cl)
            XposedBridge.hookAllMethods(
                    XposedHelpers.findClass(CLS_SINGLE_CHAT_INFO_UI, cl),
                    "onPreferenceTreeClick",
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                val preference = param.args?.lastOrNull() ?: return
                                val key = getPreferenceKey(preference) ?: return
                                if (key != FOLD_SETTING_PREF_KEY) return
                                val talker = try {
                                    XposedHelpers.getObjectField(param.thisObject, "f216209n") as? String
                                } catch (_: Throwable) {
                                    null
                                } ?: ""
                                if (talker.isNotEmpty()) diagnosticTargetUsername = talker
                                val checked = try {
                                    XposedHelpers.callMethod(preference, "V") as? Boolean
                                } catch (_: Throwable) {
                                    null
                                }
                                val conv = queryConversation(talker)
                                val foldInfo = getFoldStatusSnapshot()
                                val foldDb = getMessageFoldSnapshot()
                                HookTrace.debug {
                                    "$TAG SETTINGS click key=$key talker=$talker checked=$checked result=${param.result} " +
                                            "conv=${summarizeConv(conv)} foldStatus=${foldInfo.status} detail=${foldInfo.detail} " +
                                            "foldDbCount=${foldDb.first} foldDb=${foldDb.second}"
                                }
                            } catch (t: Throwable) {
                                HookTrace.error("$TAG settings click log error: ${HookTrace.describeThrowable(t)}")
                            }
                        }
                    })
            HookTrace.debug { "$TAG hookFoldDiagnostics settings success prefClass=${prefClass.name}" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookFoldDiagnostics settings failed: ${HookTrace.describeThrowable(t)}")
        }

        // parentRef setter: ln.j2.M1(String)（l4 继承自 ln.j2）
        try {
            XposedHelpers.findAndHookMethod(CLS_J2, cl, "M1", String::class.java,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            try {
                                val conv = param.thisObject ?: return
                                val user = getUserName(conv)
                                val oldRef = getParentRef(conv)
                                val newRef = param.args.getOrNull(0) as? String
                                if (isGroupUsername(user) || user == FOLD_PARENT_REF ||
                                        oldRef == FOLD_PARENT_REF || newRef == FOLD_PARENT_REF ||
                                        user == diagnosticTargetUsername) {
                                    val foldInfo = getFoldStatusSnapshot()
                                    HookTrace.debug {
                                        "$TAG parentRefSet before old=${formatConvState(conv)} newParentRef=$newRef " +
                                                "foldStatus=${foldInfo.status} detail=${foldInfo.detail}"
                                    }
                                }
                            } catch (t: Throwable) {
                                HookTrace.error("$TAG parentRefSet log error: ${HookTrace.describeThrowable(t)}")
                            }
                        }
                    })
            HookTrace.debug { "$TAG hookFoldDiagnostics parentRefSet success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookFoldDiagnostics parentRefSet failed: ${HookTrace.describeThrowable(t)}")
        }

        // 官方折叠写入入口：ij5.x.g/h/i
        try {
            val xClass = XposedHelpers.findClass(CLS_IJ5_X, cl)
            XposedBridge.hookAllMethods(xClass, "g", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    logIj5xCall("g", param, param.args)
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    logIj5xResult("g", param)
                }
            })
            XposedBridge.hookAllMethods(xClass, "h", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    logIj5xCall("h", param, param.args)
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    logIj5xResult("h", param)
                }
            })
            XposedBridge.hookAllMethods(xClass, "i", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    logIj5xCall("i", param, param.args)
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    logIj5xResult("i", param)
                }
            })
            HookTrace.debug { "$TAG hookFoldDiagnostics ij5.x success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookFoldDiagnostics ij5.x failed: ${HookTrace.describeThrowable(t)}")
        }

        // 会话存储更新：m4.k 删除折叠项；m4.h / m4.i 写入或更新会话（服务端响应最终落库入口）
        try {
            val m4Class = XposedHelpers.findClass(CLS_M4, cl)
            XposedBridge.hookAllMethods(m4Class, "k", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val arg = param.args?.getOrNull(0)
                        if (arg == FOLD_PARENT_REF || arg == CONV_BOX_PARENT_REF) {
                            val foldInfo = getFoldStatusSnapshot()
                            HookTrace.debug { "$TAG m4.k delete $arg foldStatus=${foldInfo.status} detail=${foldInfo.detail}" }
                        }
                    } catch (_: Throwable) {
                    }
                }
            })
            XposedBridge.hookAllMethods(m4Class, "h", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    logM4ConvUpdate("h.before", param)
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    logM4ConvUpdate("h.after", param)
                }
            })
            XposedBridge.hookAllMethods(m4Class, "i", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    logM4ConvUpdate("i.before", param)
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    logM4ConvUpdate("i.after", param)
                }
            })
            HookTrace.debug { "$TAG hookFoldDiagnostics m4 success" }
        } catch (t: Throwable) {
            HookTrace.error("$TAG hookFoldDiagnostics m4 failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun getPreferenceKey(preference: Any): String? {
        try {
            val v = XposedHelpers.getObjectField(preference, "f216944q")
            if (v is String) return v
        } catch (_: Throwable) {
        }
        try {
            val v = XposedHelpers.callMethod(preference, "getKey") as? String
            if (v != null) return v
        } catch (_: Throwable) {
        }
        return null
    }

    private fun logIj5xCall(methodName: String, param: XC_MethodHook.MethodHookParam, args: Array<Any?>?) {
        try {
            if (args == null || args.size !in 2..3) return
            val target = when (val first = args[0]) {
                is String -> first
                is Collection<*> -> first.joinToString(",")
                else -> return
            }
            val parentRef = args[1] as? String ?: return
            val interesting = isGroupUsername(target) || target.contains(FOLD_PARENT_REF) ||
                    diagnosticTargetUsername?.let { target.contains(it) } == true
            if (!interesting) return
            val foldInfo = getFoldStatusSnapshot()
            val foldDb = getMessageFoldSnapshot()
            HookTrace.debug {
                "$TAG ij5.x.$methodName before target=$target parentRef=$parentRef arg2=${args.getOrNull(2) ?: "-"} " +
                        "foldStatus=${foldInfo.status} detail=${foldInfo.detail} foldDbCount=${foldDb.first} foldDb=${foldDb.second}"
            }
        } catch (t: Throwable) {
            HookTrace.error("$TAG ij5x log error: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun logIj5xResult(methodName: String, param: XC_MethodHook.MethodHookParam) {
        try {
            val args = param.args ?: return
            if (args.size !in 2..3) return
            val first = args[0]
            val target = if (first is String) first else if (first is Collection<*>) {
                val s = first.joinToString(",") { it.toString() }
                if (!s.contains("@chatroom") && !s.contains(FOLD_PARENT_REF) && diagnosticTargetUsername?.let { s.contains(it) } != true) return
                s
            } else return
            if (!(isGroupUsername(target) || target.contains(FOLD_PARENT_REF) ||
                            diagnosticTargetUsername?.let { target.contains(it) } == true)) return
            val afterUser = if (first is String) queryConversation(first) else null
            val foldDb = getMessageFoldSnapshot()
            HookTrace.debug {
                "$TAG ij5.x.$methodName after target=$target result=${param.result} " +
                        "convAfter=${summarizeConv(afterUser)} foldDbCount=${foldDb.first} foldDb=${foldDb.second}"
            }
        } catch (t: Throwable) {
            HookTrace.error("$TAG ij5x result log error: ${HookTrace.describeThrowable(t)}")
        }
    }

    private fun logM4ConvUpdate(stage: String, param: XC_MethodHook.MethodHookParam) {
        try {
            val args = param.args ?: return
            if (args.size != 2) return
            val conv = args[0] ?: return
            if (!isL4Instance(conv)) return
            val user = getUserName(conv)
            val parentRef = getParentRef(conv)
            val attr = getAttrFlag(conv)
            val interesting = user == diagnosticTargetUsername ||
                    isFoldedParentRef(parentRef) ||
                    user == FOLD_PARENT_REF || user == CONV_BOX_PARENT_REF ||
                    ((attr and ATTR_FLAG_REFOLD) != 0 && isGroupUsername(user))
            if (!interesting) return
            val foldInfo = getFoldStatusSnapshot()
            val foldDb = getMessageFoldSnapshot()
            HookTrace.debug {
                "$TAG m4.$stage ${formatConvState(conv)} arg1=${args.getOrNull(1)} " +
                        "foldStatus=${foldInfo.status} detail=${foldInfo.detail} foldDbCount=${foldDb.first} foldDb=${foldDb.second}"
            }
        } catch (_: Throwable) {
        }
    }

    private fun isL4Instance(obj: Any): Boolean {
        return try {
            XposedHelpers.findClass(CLS_L4, RuntimeInfo.classloader).isInstance(obj)
        } catch (_: Throwable) {
            false
        }
    }

    private fun isGroupUsername(username: String): Boolean {
        return username.endsWith("@chatroom") || username.endsWith("@im.chatroom")
    }

    private fun getUserName(conv: Any): String {
        return try {
            XposedHelpers.callMethod(conv, "i1") as? String ?: ""
        } catch (_: Throwable) {
            ""
        }
    }

    private fun getUnread(conv: Any): Int {
        return try {
            XposedHelpers.callMethod(conv, "c1") as? Int ?: 0
        } catch (_: Throwable) {
            0
        }
    }

    private fun getConversationTime(conv: Any): Long {
        return try {
            XposedHelpers.callMethod(conv, "A0") as? Long ?: 0L
        } catch (_: Throwable) {
            0L
        }
    }

    private fun getFlag(conv: Any): Long {
        return try {
            XposedHelpers.callMethod(conv, "H0") as? Long ?: 0L
        } catch (_: Throwable) {
            0L
        }
    }

    private fun isPinned(conv: Any): Boolean {
        return (getFlag(conv) and CONVERSATION_FLAG_PINNED) != 0L
    }

    private fun getUnreadDisplayType(conv: Any): Int? {
        return try {
            XposedHelpers.callStaticMethod(
                    XposedHelpers.findClass(CLS_UNREAD_TYPE, RuntimeInfo.classloader), "b", conv) as? Int
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 查询群联系人是否开启消息免打扰（Play 版 c4.b 无未读时返回 0，不能直接复用做显示判断）。
     * 对应官方 c4.b 免打扰分支：c61.d2.S(contact) && contact.E2()，或群聊 contact.T == 0。
     */
    internal fun isConversationMuted(username: String): Boolean {
        if (username.isEmpty()) return false
        return try {
            val cl = RuntimeInfo.classloader
            val base = XposedHelpers.callStaticMethod(XposedHelpers.findClass("c61.h9", cl), "b")
            val contactStorage = XposedHelpers.callMethod(base, "r")
            val contact = XposedHelpers.callMethod(contactStorage, "n", username, true) ?: return false
            val e2 = try {
                XposedHelpers.callMethod(contact, "E2") as? Boolean ?: false
            } catch (_: Throwable) {
                false
            }
            if (e2) {
                val mutedFlag = try {
                    XposedHelpers.callStaticMethod(XposedHelpers.findClass("c61.d2", cl), "S", contact) as? Boolean
                } catch (_: Throwable) {
                    null
                }
                if (mutedFlag == true) return true
            }
            val isGroup = try {
                XposedHelpers.callStaticMethod(XposedHelpers.findClass(CLS_Z3, cl), "V4", username) as? Boolean ?: false
            } catch (_: Throwable) {
                false
            }
            if (isGroup) {
                val notify = try {
                    XposedHelpers.getIntField(contact, "T")
                } catch (_: Throwable) {
                    -1
                }
                if (notify == 0) return true
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    private fun getParentRef(conv: Any): String? {
        return try {
            XposedHelpers.callMethod(conv, "W0") as? String
        } catch (_: Throwable) {
            null
        }
    }

    private fun getFoldStatusSnapshot(): FoldConfigSnapshot {
        return try {
            val cl = RuntimeInfo.classloader
            val p4Class = XposedHelpers.findClass(CLS_P4, cl)
            val prefs = XposedHelpers.callStaticMethod(p4Class, "R", FOLD_CONFIG_PREFS)
            val value = (XposedHelpers.callMethod(prefs, "o", FOLD_STATUS_KEY, 65536) as? Int) ?: 65536
            FoldConfigSnapshot(value, "ok")
        } catch (t: Throwable) {
            FoldConfigSnapshot(65536, "error=${HookTrace.describeThrowable(t)}")
        }
    }

    private fun getFoldStatus(): Int = getFoldStatusSnapshot().status

    private fun getAttrFlag(conv: Any): Int {
        return try {
            XposedHelpers.callMethod(conv, "t0") as? Int ?: 0
        } catch (_: Throwable) {
            0
        }
    }

    private fun formatConvState(conv: Any): String {
        val flag = getFlag(conv)
        val attr = getAttrFlag(conv)
        return "user=${getUserName(conv)} parentRef=${getParentRef(conv)} " +
                "pinned=${(flag and CONVERSATION_FLAG_PINNED) != 0L} " +
                "flag=0x${java.lang.Long.toHexString(flag)} attr=0x${Integer.toHexString(attr)} " +
                "attrBit2=${(attr and ATTR_FLAG_REFOLD) != 0}"
    }

    private fun getMessageFoldSnapshot(): Pair<Int, String> {
        return try {
            val cl = RuntimeInfo.classloader
            val yClass = XposedHelpers.findClass(CLS_IJ5_Y, cl)
            val xObj = XposedHelpers.getStaticObjectField(yClass, "f318897a")
            val count = (XposedHelpers.callMethod(xObj, "c") as? Int) ?: -1
            val list = (XposedHelpers.callMethod(xObj, "b") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            val shown = if (list.size > 6) list.take(6) + "..." else list
            count to shown.joinToString(",")
        } catch (t: Throwable) {
            -1 to "error=${HookTrace.describeThrowable(t)}"
        }
    }

    private fun queryConversation(username: String): Any? {
        if (username.isEmpty()) return null
        return try {
            val cl = RuntimeInfo.classloader
            val base = XposedHelpers.callStaticMethod(XposedHelpers.findClass(CLS_H9, cl), "b")
            val storage = XposedHelpers.callMethod(base, "s")
            XposedHelpers.callMethod(storage, "p", username)
        } catch (_: Throwable) {
            null
        }
    }

    private fun summarizeConv(conv: Any?): String {
        return try {
            if (conv == null) "conv=null" else formatConvState(conv)
        } catch (t: Throwable) {
            "convStateError=${HookTrace.describeThrowable(t)}"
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

    private fun isFoldedParentRef(parentRef: String?): Boolean =
            parentRef == FOLD_PARENT_REF || parentRef == CONV_BOX_PARENT_REF

    private fun isFoldedGroup(username: String, conv: Any?, foldStatus: Int): Boolean {
        if (conv == null) return false
        val parentRef = getParentRef(conv)
        // “消息免打扰 -> 折叠该聊天”会写 conversationboxservice，且 foldStatus 仍可能是 65536，
        // 这是用户明确折叠的群聊，任何折叠状态下都按已折叠处理。
        if (parentRef == CONV_BOX_PARENT_REF) return true
        // 官方 m4.O() 在 foldStatus=65536/262144 时会把 message_fold 当作主列表普通会话查询；
        // 官方 m4.H(conv) 也只有在 foldStatus != 65536 且会话置顶时才返回 true。
        // foldStatus=65536 表示官方折叠区未启用，此时 parentRef=message_fold 只是官方
        // m4.i(conv,false) 对“置顶且未读为 0”会话的存储维护，不能据此把置顶群移出群助手。
        if (foldStatus == FOLD_STATUS_OFF) return false
        // 折叠区启用时官方按置顶 flag 判定折叠成员（m4.J + foldStatus != 65536），
        // 展开态即使 parentRef 被清空，置顶群仍属于官方折叠区。
        return isPinned(conv)
    }

    private fun handleFoldBatchNotify(payload: String) {
        try {
            val names = payload.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            if (names.isEmpty()) return
            val groupNames = names.filter { isGroupUsername(it) && !isWhiteList(it) }
            val foldInfo = getFoldStatusSnapshot()
            val foldedGroups = ArrayList<String>()
            // type=8 的 payload 只是本次批量更新 parentRef 的 username 名单，既可能是折叠也可能是展开/清空，
            // 不能再把名单里的群聊无条件当作折叠群。逐个回查官方会话存储，按官方当前状态重新判定。
            for (name in groupNames) {
                val conv = queryConversation(name)
                if (conv == null) {
                    removeFoldedUsername(name)
                    continue
                }
                val folded = isFoldedGroup(name, conv, foldInfo.status)
                if (folded) {
                    addFoldedUsername(name)
                    foldedGroups.add(name)
                } else {
                    removeFoldedUsername(name)
                }
            }
            synchronized(playStateLock) {
                names.forEach { lastPlayDisplayStates.remove(it) }
            }
            purgeFoldedFromSnapshot(foldedGroups)
            HookTrace.debug {
                "$TAG fold batch notify names=${names.size} groups=${groupNames.size} folded=${foldedGroups.size} " +
                        "foldStatus=${foldInfo.status} detail=${foldInfo.detail} sample=${names.take(3).joinToString(",")}"
            }
            // 等官方完成折叠/展开动画后整表重载，确保主列表和群助手入口摘要同步刷新
            scheduleFullRefresh()
            PlayChatRoomActivityHook.scheduleRefresh(120L)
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
        if (changed) PlayChatRoomActivityHook.scheduleRefresh(120L)
    }

    private fun isWhiteList(username: String): Boolean {
        return try {
            AppSaveInfo.getWhiteList(AppSaveInfo.WHITE_LIST_CHAT_ROOM).contains(username)
        } catch (_: Throwable) {
            false
        }
    }

    private fun findActivity(context: Context?): Activity? {
        var ctx = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return ctx as? Activity
    }
}