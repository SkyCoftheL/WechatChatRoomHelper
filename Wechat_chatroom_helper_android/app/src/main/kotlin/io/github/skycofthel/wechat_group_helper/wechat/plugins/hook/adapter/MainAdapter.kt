package io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.adapter

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.ListView
import io.github.skycofthel.wechat_group_helper.LogUtils
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.ChatRoomViewFactory
import io.github.skycofthel.wechat_group_helper.wechat.manager.DrawableMaker
import io.github.skycofthel.wechat_group_helper.wechat.plugins.RuntimeInfo
import io.github.skycofthel.wechat_group_helper.wechat.plugins.classparser.ConversationReflectFunction
import io.github.skycofthel.wechat_group_helper.wechat.plugins.classparser.WXObject
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.message.MessageFactory
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.message.MessageHandler
import io.github.skycofthel.wechat_group_helper.wechat.plugins.interfaces.MessageEventNotifyListener
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge.hookAllConstructors
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.XposedHelpers.findAndHookMethod

@SuppressLint("StaticFieldLeak")
/**
 * Created by Mr.Zdy on 2018/4/1.
 */
object MainAdapter {

    @Volatile
    lateinit var originAdapter: BaseAdapter
    lateinit var listView: ListView

    @Volatile
    var firstChatRoomPosition = -1

    private var chatRoomItemModel: Any? = null

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    @Volatile
    private var entryRefreshScheduled = false
    @Volatile
    private var entryRefreshAt = 0L
    private val entryRefreshRunnable = Runnable {
        entryRefreshScheduled = false
        entryRefreshAt = 0L
        if (isOriginAdapterIsInitialized()) {
            try {
                XposedHelpers.callMethod(
                    originAdapter,
                    ConversationReflectFunction.notifyPartialConversationListMethod.name,
                    "chatRoomItem",
                    2,
                    null,
                    true
                )
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }
    }

    /**
     * 主界面在消息密集时会被高频调用。群聊助手正在展示时直接用它的数据，
     * 否则用 MessageFactory 的短缓存，避免每次回调都查库。
     */
    private fun getCurrentChatRoomData(): ArrayList<ChatInfoModel> {
        val presenterData = RuntimeInfo.chatRoomViewPresenter
            ?.takeIf { it.isStarted() && it.isShowing }
            ?.getCurrentData()
        return if (presenterData != null && presenterData.isNotEmpty()) {
            presenterData
        } else {
            MessageFactory.getSpecChatRoom()
        }
    }

    /**
     * 判断某个会话是否在群聊助手里。主界面用 HashSet O(1) 判断，
     * 不再为每条群消息遍历整个群聊列表。
     */
    private fun isInChatRoom(username: String): Boolean {
        val presenterData = RuntimeInfo.chatRoomViewPresenter
            ?.takeIf { it.isStarted() && it.isShowing }
            ?.getCurrentData()
        return if (presenterData != null && presenterData.isNotEmpty()) {
            presenterData.any { it.field_username.toString() == username }
        } else {
            MessageFactory.isSpecChatRoom(username)
        }
    }

    /**
     * 将短时间内的多次入口刷新合并成一次。
     * 如果新消息比已安排的刷新更晚，就把刷新推迟到缓存过期之后，确保入口包含最新消息。
     */
    private fun scheduleEntryRefresh(delayMillis: Long) {
        val target = SystemClock.uptimeMillis() + delayMillis
        if (entryRefreshScheduled) {
            if (target > entryRefreshAt) {
                mainHandler.removeCallbacks(entryRefreshRunnable)
                entryRefreshAt = target
                mainHandler.postDelayed(entryRefreshRunnable, delayMillis)
            }
            return
        }
        entryRefreshScheduled = true
        entryRefreshAt = target
        mainHandler.postDelayed(entryRefreshRunnable, delayMillis)
    }

    private fun getSpecItemForPlaceHolder(username: CharSequence): Any {
        val newInstance = ConversationReflectFunction.newBean()
        ConversationReflectFunction.setupItemClassField(newInstance, "field_username", username)
        return newInstance
    }

    fun isOriginAdapterIsInitialized() = MainAdapter::originAdapter.isInitialized

    fun executeHook() {

        /**
         * 主页面的adapter构造时的回调
         */
        hookAllConstructors(
            ConversationReflectFunction.conversationWithCacheAdapter,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val adapter = param.thisObject as? BaseAdapter ?: return
                    originAdapter = adapter
                    // 新 adapter 还没有收到会话查询结果，先清掉旧的位置/占位对象，避免把普通行当成入口
                    firstChatRoomPosition = -1
                    chatRoomItemModel = null
                    // 之前可能在没有 adapter 的情况下构建过“error”时间文案，清掉缓存重新构建
                    MessageFactory.invalidateChatRoomCache()
                }
            })

        /**
         * 修改主页面Adapter的返回数量 【群聊列表要新增一个的长度】
         */
        findAndHookMethod(
            ConversationReflectFunction.conversationWithCacheAdapter.superclass,
            WXObject.Adapter.M.GetCount,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val count = param.result as Int + (if (firstChatRoomPosition != -1) 1 else 0)
                    param.result = count
                }
            })

        findAndHookMethod(ConversationReflectFunction.conversationClickListener,
            WXObject.Adapter.M.OnItemClick,
            AdapterView::class.java,
            View::class.java,
            Int::class.java,
            Long::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {

                    val position = (param.args[2] as Int) - listView.headerViewsCount

                    LogUtils.log(
                        "TrackHelperCan'tOpen, MainAdapter -> HookItemClickListener -> onItemClick. " +
                                "position = $position, firstChatRoomPosition = $firstChatRoomPosition"
                    )

                    if (position == firstChatRoomPosition) {
                        LogUtils.log("TrackHelperCan'tOpen, MainAdapter -> HookItemClickListener -> onItemClick -> chatRoomClickPerform, RuntimeInfo.chatRoomViewPresenter = ${RuntimeInfo.chatRoomViewPresenter}")
                        RuntimeInfo.chatRoomViewPresenter?.show()
                        param.result = null
                    }
                }
            })

        /**
         * 将多出来的入口【其实就是ListView里面多出来的那个View】 绑定ui
         */
        findAndHookMethod(ConversationReflectFunction.conversationWithCacheAdapter,
            WXObject.Adapter.M.GetView,
            Int::class.java,
            View::class.java,
            ViewGroup::class.java,
            object : XC_MethodHook() {

                override fun beforeHookedMethod(param: MethodHookParam) {
                    val position = param.args[0] as Int
                    val view = param.args[1] as View?

                    if (LogUtils.isOpen()) {
                        LogUtils.log("MMBaseAdapter_getView, beforeHookedMethod, index = $position, view = $view")
                    }

                    /**
                     * getView如果返回的View为空 说明是第一次初始化 直接return
                     */
                    if (view == null) {
                        return
                    }

                    /**
                     * 如果这个时候入口的View不为空，修改ui，然后直接返回，本身微信的getView就直接跳过
                     */
                    if (position == firstChatRoomPosition) {
                        refreshChatRoomEntryView(view, position)
                        param.result = view
                    }

                    /**
                     *因为存在跳过原微信逻辑的情况，全局每个itemView都手动添加点击事件
                     */
                    view.apply {
                        setOnClickListener {
                            listView.performItemClick(
                                view,
                                position + listView.headerViewsCount,
                                view.id.toLong()
                            )
                        }
                        setOnLongClickListener {
                            val onItemLongClickListener = XposedHelpers.getObjectField(
                                listView,
                                "mOnItemLongClickListener"
                            ) as AdapterView.OnItemLongClickListener
                            onItemLongClickListener.onItemLongClick(
                                listView,
                                view,
                                position + listView.headerViewsCount,
                                view.id.toLong()
                            )
                        }
                    }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val position = param.args[0] as Int
                    val view = param.result as View?

                    if (LogUtils.isOpen()) {
                        LogUtils.log("MMBaseAdapter_getView, afterHookedMethod, index = $position, view = $view")
                    }
                }

                private fun refreshChatRoomEntryView(view: View?, position: Int) {
                    if (LogUtils.isOpen()) {
                        LogUtils.log(
                            "MessageHooker, refreshChatRoomEntryView, position = $position, " +
                                    "firstChatRoomPosition = $firstChatRoomPosition \n"
                        )
                    }

                    val itemView = view as ViewGroup
                    val mainItemViewHolder = MainItemViewHolder(itemView)

                    mainItemViewHolder.unReadCount.visibility = View.GONE
                    XposedHelpers.callMethod(
                        mainItemViewHolder.content,
                        "setDrawLeftDrawable",
                        false
                    )
                    setTextForNoMeasuredTextView(mainItemViewHolder.nickname, "群助手")
                    mainItemViewHolder.avatar.setImageDrawable(
                        DrawableMaker.handleAvatarDrawable(
                            mainItemViewHolder.avatar.context
                        )
                    )
                    mainItemViewHolder.sendStatus.visibility = View.GONE
                    mainItemViewHolder.muteImage.visibility = View.GONE

                    val allChatRoom = getCurrentChatRoomData()

                    if (allChatRoom.isEmpty()) {
                        itemView.post {
                            setTextForNoMeasuredTextView(mainItemViewHolder.time, "")
                            setTextForNoMeasuredTextView(mainItemViewHolder.content, "暂无群聊")
                            mainItemViewHolder.unMuteReadIndicators.visibility = View.GONE
                            mainItemViewHolder.containerView.background =
                                ChatRoomViewFactory.getItemViewBackground(itemView.context)
                        }
                        return
                    }

                    val unReadCountItem = MessageFactory.getUnReadCountItem(allChatRoom)
                    val totalUnReadCount = MessageFactory.getUnReadCount(allChatRoom)
                    val unMuteUnReadCount = MessageFactory.getUnMuteUnReadCount(allChatRoom)
                    if (LogUtils.isOpen()) {
                        LogUtils.log("getUnReadCountItemChatRoom " + allChatRoom.joinToString { "unReadCount = ${it.unReadCount}" })
                    }

                    val chatInfoModel = allChatRoom.maxByOrNull { it.field_conversationTime }!!

                    if (chatRoomItemModel == null) {
                        chatRoomItemModel = getSpecItemForPlaceHolder("chatRoomItem")
                    }

                    itemView.post {
                        setTextForNoMeasuredTextView(
                            mainItemViewHolder.time,
                            chatInfoModel.conversationTime
                        )
                        if (unReadCountItem > 0) {
                            val spannableStringBuilder = SpannableStringBuilder().apply {
                                var firstLength = 0
                                if (unMuteUnReadCount > 0) {
                                    append("[${unMuteUnReadCount}条] ")
                                    firstLength = length
                                    setSpan(
                                        ForegroundColorSpan(MainItemViewHolder.Conversation_Red_Text_Color),
                                        0,
                                        firstLength,
                                        SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE
                                    )
                                }
                                append("[ $unReadCountItem 个群聊收到 $totalUnReadCount 条新消息]")
                                setSpan(
                                    ForegroundColorSpan(MainItemViewHolder.Conversation_Light_Text_Color),
                                    firstLength,
                                    length,
                                    SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE
                                )
                            }
                            setTextForNoMeasuredTextView(
                                mainItemViewHolder.content,
                                spannableStringBuilder
                            )

                            mainItemViewHolder.unMuteReadIndicators.visibility = View.VISIBLE
                        } else {
                            setTextColorForNoMeasuredTextView(
                                mainItemViewHolder.content,
                                Color.parseColor(
                                    "#" + AppSaveInfo.contentColorInfo(mainItemViewHolder.content.context)
                                )
                            )
                            setTextForNoMeasuredTextView(
                                mainItemViewHolder.content,
                                "${chatInfoModel.nickname}：${chatInfoModel.content}"
                            )
                            mainItemViewHolder.unMuteReadIndicators.visibility = View.GONE
                        }

                        val isSticky = try {
                            MessageFactory.getStickFlagInfo(chatRoomItemModel) != 0L
                        } catch (e: Throwable) {
                            false
                        }
                        if (isSticky) {
                            mainItemViewHolder.containerView.background =
                                ChatRoomViewFactory.getItemViewBackgroundSticky(itemView.context)
                        } else {
                            mainItemViewHolder.containerView.background =
                                ChatRoomViewFactory.getItemViewBackground(itemView.context)
                        }

                    }
                }
            })

        /**
         * 修改 getObject 的数据下标 【 插入一个view 原来getObject的位置也要发生变化】
         */

        LogUtils.log("MessageHook 2023-01-09 17:02:00, ${ConversationReflectFunction.conversationWithCacheAdapterGetItemMethodName}")
        findAndHookMethod(ConversationReflectFunction.conversationWithCacheAdapter.superclass,
            ConversationReflectFunction.conversationWithCacheAdapterGetItemMethodName,
            Int::class.java, object : XC_MethodHook() {

                private var getItemChatRoomFlag = false

                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (LogUtils.isOpen()) {
                        LogUtils.log("MessageHook 2023-01-09 17:02:00, GetItemMethodName invoke GetItemMethodName = ${param.thisObject::class.java.name}")
                    }
                    if (param.thisObject::class.java.name != ConversationReflectFunction.conversationWithCacheAdapter.name) return

                    /**
                     * 附加长按逻辑
                     *
                     * 在 onItemLongClick 内会调用 getItem 方法来获取 bean ，使用 flag 来判断是否有必要拦截
                     */
                    if (MainAdapterLongClick.onItemLongClickMethodInvokeGetItemFlagNickName != "") {
                        param.result =
                            getSpecItemForPlaceHolder(MainAdapterLongClick.onItemLongClickMethodInvokeGetItemFlagNickName)
                        MainAdapterLongClick.onItemLongClickMethodInvokeGetItemFlagNickName = ""
                        return
                    }
                    /**
                     * 长按逻辑结束
                     */

                    val index = param.args[0] as Int

                    if (LogUtils.isOpen()) {
                        LogUtils.log("MessageHook 2019-04-02 09:18:31, size = ${originAdapter.count}, firstChatRoomPosition = $firstChatRoomPosition")
                    }

                    val newIndex =
                        //如果没有群助手
                        if (firstChatRoomPosition == -1) {
                            index
                        } else {
                            when {
                                index < firstChatRoomPosition -> index
                                index == firstChatRoomPosition -> handleEntryPosition(index)
                                else -> index - 1
                            }
                        }

                    if (LogUtils.isOpen()) {
                        LogUtils.log("MessageHook 2019-04-03 15:30:00, size = ${originAdapter.count}, oldIndex = ${param.args[0]}, newIndex = $newIndex")
                    }

                    param.args[0] = newIndex
                }

                override fun afterHookedMethod(param: MethodHookParam) {

                    if (param.thisObject::class.java.name != ConversationReflectFunction.conversationWithCacheAdapter.name) return

                    if (LogUtils.isOpen()) {
                        LogUtils.log("MessageHook 2020-07-04 16:02:08, index = ${param.args[0]}, getItemChatRoomFlag = $getItemChatRoomFlag")
                    }

                    when {
                        /**
                         * adapter需要群助手的的adapter model 然后返还给它
                         */
                        getItemChatRoomFlag -> {
                            getItemChatRoomFlag = false

                            val result = getCustomItemForEntry(firstChatRoomPosition)
                            param.result = result
                        }

                        else -> {
                            try {
                                val result = param.result

                                //todo 返回了空的数据，此时getcount和getitem已经无法对应 所以直接刷新list
                                if (result == null && firstChatRoomPosition != -1) {
                                    LogUtils.log("MessageHook 2019-04-01 15:30:00, index = ${param.args[0]}")
                                    // MainLauncherUI.restartMainActivity()
                                    param.result = getCustomItemForEntry(firstChatRoomPosition)
                                }
                            } catch (e: Throwable) {
                                e.printStackTrace()
                            }
                        }
                    }

                }

                /**
                 * 判断传入的位置是不是助手的位置
                 */
                private fun handleEntryPosition(index: Int): Int {
                    if (firstChatRoomPosition == index) {
                        getItemChatRoomFlag = true
                    }
                    return 0
                }


                /**
                 * 构造助手的Bean然后返回
                 */
                private fun getCustomItemForEntry(currentPosition: Int): Any {

                    val currentData = getCurrentChatRoomData()
                    val first = currentData.firstOrNull()

                    if (chatRoomItemModel == null)
                        chatRoomItemModel = getSpecItemForPlaceHolder("chatRoomItem")

                    val item = chatRoomItemModel as Any

                    if (first != null) {
                        XposedHelpers.setLongField(item, "field_flag", first.field_flag)
                        XposedHelpers.setLongField(
                            item,
                            "field_conversationTime",
                            first.field_conversationTime
                        )

                        if (LogUtils.isOpen()) {
                            LogUtils.log("MessageHook 2019-04-05 14:11:46, index = $currentPosition, flag = ${first.field_flag}, field_conversationTime = ${first.field_conversationTime}")
                        }
                    } else {
                        // 群聊为空时重置占位对象，避免复用上一次的置顶标记
                        XposedHelpers.setLongField(item, "field_flag", 0L)
                        XposedHelpers.setLongField(item, "field_conversationTime", 0L)
                    }

                    return item
                }

            })


        findAndHookMethod(ConversationReflectFunction.conversationWithCacheAdapter,
            ConversationReflectFunction.conversationNotifyChangeMethod.name,
            Int::class.java,
            ConversationReflectFunction.conversationNotifyChangeMethod.parameterTypes[1],
            Any::class.java,
            object : XC_MethodHook() {

                override fun beforeHookedMethod(param: MethodHookParam) {

                    val args = param.args!!

                    val username = args[2] as? String ?: return

                    // 非群助手（联系人、服务号等）与群聊助手无关，直接放行，避免任何查库/刷新
                    if (!username.endsWith("chatroom")) return

                    val logOpen = LogUtils.isOpen()
                    if (logOpen) {
                        LogUtils.log("MessageHook 2021-09-16 23:11:46, type = ${args[0]}, username = $username")
                    }

                    val eventTime = SystemClock.uptimeMillis()
                    val containsChatRoom = isInChatRoom(username)

                    if (logOpen) {
                        val presenter = RuntimeInfo.chatRoomViewPresenter
                        val chatRoomDataSize = if (presenter != null && presenter.isStarted()) {
                            presenter.getCurrentData().size
                        } else {
                            0
                        }
                        LogUtils.log(
                            "MessageHook 2021-09-16 23:11:46, " +
                                    "isInChatRoom = $containsChatRoom, " +
                                    "chatRoomData size = $chatRoomDataSize"
                        )
                    }

                    if (containsChatRoom) {
                        val presenter = RuntimeInfo.chatRoomViewPresenter
                        if (presenter != null && presenter.isStarted() && presenter.isShowing) {
                            presenter.refreshList(false, Any())
                        }

                        // 如果判断成员关系时刚好刷新了缓存，说明缓存已经包含本次消息，120ms 后即可刷新入口；
                        // 否则等缓存过期后再刷新，避免入口一直停留在旧快照上。
                        val cacheTime = MessageFactory.getChatRoomCacheTime()
                        val delay = if (cacheTime >= eventTime) {
                            120L
                        } else {
                            val remaining = MessageFactory.getChatRoomCacheRemainingTime()
                            if (remaining > 120L) remaining + 20L else 120L
                        }
                        scheduleEntryRefresh(delay)
                        param.result = null
                    }
                }

            })

        MessageHandler.addMessageEventNotifyListener(object : MessageEventNotifyListener {

            override fun onEntryPositionChanged(chatroomPosition: Int) {
                super.onEntryPositionChanged(chatroomPosition)

                if (firstChatRoomPosition != chatroomPosition) {
                    firstChatRoomPosition = chatroomPosition
                }

                if (LogUtils.isOpen()) {
                    LogUtils.log("onEntryPositionChanged, firstChatRoomPosition = ${firstChatRoomPosition}")
                }
            }

        })

        val notifyPartialMethod = ConversationReflectFunction.notifyPartialConversationListMethod
        findAndHookMethod(ConversationReflectFunction.conversationWithCacheAdapter.superclass,
            notifyPartialMethod.name,
            Any::class.java,
            Int::class.java,
            notifyPartialMethod.parameterTypes[2],
            Boolean::class.java,
            object : XC_MethodHook() {

                override fun afterHookedMethod(param: MethodHookParam) {
                    val args = param.args
                    val s = args[0] as String
                    val i = args[1] as Int

                    if (LogUtils.isOpen()) {
                        LogUtils.log("MessageHook 2021-09-18 17:02:00, s = $s, i = $i")
                    }
                }
            })
    }

    fun setTextForNoMeasuredTextView(noMeasuredTextView: Any, charSequence: CharSequence) =
        XposedHelpers.callMethod(noMeasuredTextView, "setText", charSequence)

    fun setTextColorForNoMeasuredTextView(noMeasuredTextView: Any, color: Int) =
        XposedHelpers.callMethod(noMeasuredTextView, "setTextColor", color)

    fun adapterIsInitialized() = MainAdapter::originAdapter.isInitialized
}
