package io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.message

import android.database.Cursor
import android.os.SystemClock
import io.github.skycofthel.wechat_group_helper.LogUtils
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel
import io.github.skycofthel.wechat_group_helper.wechat.plugins.classparser.ConversationReflectFunction
import io.github.skycofthel.wechat_group_helper.wechat.plugins.classparser.WXObject
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.adapter.MainAdapter
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.newversion.VirtualConversationHook
import de.robv.android.xposed.XposedHelpers
import java.nio.ByteBuffer

object MessageFactory {

    private fun buildSqlForGetAllChatRoom(): String {
        // 官方折叠区未启用（fold_button_status_int_sync=65536）时，
        // rconversation.parentRef='message_fold' 只是微信对“置顶且未读为 0”会话的存储维护，
        // 不代表群聊被折叠，必须继续查询出来收入群助手；conversationboxservice 始终排除。
        val parentRefFilter = if (VirtualConversationHook.isFoldFolderEnabled()) {
            "and ( parentRef is null or parentRef = '' )"
        } else {
            "and ( parentRef is null or parentRef = '' or parentRef = 'message_fold' )"
        }
        return "select unReadCount, status, isSend, flag, conversationTime, rcontact.usernameFlag, " +
                "rconversation.username, rcontact.nickname, rcontact.lvbuff, content, msgType, digest, digestUser, attrflag, editingMsg, " +
                "atCount, unReadMuteCount, UnReadInvite from rconversation, rcontact " +
                "where rcontact.username = rconversation.username " +
                "and rconversation.username like '%chatroom' " +
                parentRefFilter + " " +
                "order by flag desc"
    }

    private fun SqlForByUsername(field_username: String) = "select unReadCount, status, flag, isSend, conversationTime, rcontact.usernameFlag, " +
            "rconversation.username, rcontact.nickname, rcontact.lvbuff, content, msgType, digest, digestUser, attrflag, editingMsg, " +
            "atCount, unReadMuteCount, UnReadInvite from rconversation, rcontact " +
            "where rconversation.username = rcontact.username and rconversation.username = '$field_username'"

    private val ChatRoomColumns = arrayOf(
            "unReadCount", "status", "isSend", "flag", "conversationTime", "usernameFlag",
            "username", "nickname", "lvbuff", "content", "msgType", "digest", "digestUser",
            "attrflag", "editingMsg", "atCount", "unReadMuteCount", "UnReadInvite"
    )

    /**
     * 群聊列表短缓存。
     *
     * 主界面收到大量消息时，notifyChange/getView 会在很短的时间内反复触发，
     * 如果每次都全量查询 rconversation + rcontact 并重建 ChatInfoModel，会直接卡住主线程。
     * 这里做一个几百毫秒的快照缓存，把密集回调合并成少量查询。
     */
    private const val ChatRoomCacheDuration = 800L

    private var cachedChatRoomList: ArrayList<ChatInfoModel>? = null
    private var cachedChatRoomNames: HashSet<String>? = null
    private var cachedChatRoomTime = 0L


    @JvmStatic
    fun getDataBaseFactory(any: Any) = XposedHelpers.findField(any::class.java, "mCursorFactory").apply { isAccessible = true }.get(any)


    fun getAllChatRoom(): ArrayList<ChatInfoModel> {
        // 新版微信（虚拟会话方案）拿不到旧的数据库对象时，直接用从会话列表数据源里摘出来的群聊快照
        val database = MessageHandler.MessageDatabaseObject ?: return VirtualConversationHook.getChatRoomListSnapshot()
        val cursor = try {
            XposedHelpers.callMethod(database, "rawQuery", buildSqlForGetAllChatRoom(), null) as Cursor
        } catch (t: Throwable) {
            LogUtils.log("MessageFactory, getAllChatRoom query failed, use snapshot. $t")
            return VirtualConversationHook.getChatRoomListSnapshot()
        }
        val list = arrayListOf<ChatInfoModel>()
        val indexes = buildColumnIndexes(cursor)

        if (LogUtils.isOpen()) {
            LogUtils.log("MessageFactory, chatRoomCount = ${cursor.count}")
        }

        try {
            while (cursor.moveToNext()) {
                list.add(buildChatInfoModelByCursor(cursor, indexes))
            }
        } finally {
            cursor.close()
        }

        // 展示字段（群名 / 消息摘要 / 时间文案）优先用官方会话列表 a0 里已经处理好的文案：
        // 官方摘要里群成员显示的是昵称、小程序消息显示的是小程序名/摘要，而不是 wxid 和原始 xml；
        // 数据库那边只提供完整群列表和未读数等数据。
        val snapshot = VirtualConversationHook.getChatRoomListSnapshot()
        if (snapshot.isNotEmpty()) {
            val snapshotByUsername = HashMap<String, ChatInfoModel>(snapshot.size)
            for (item in snapshot) {
                snapshotByUsername[item.field_username.toString()] = item
            }
            for (item in list) {
                val s = snapshotByUsername[item.field_username.toString()] ?: continue
                if (s.nickname.isNotEmpty() && s.nickname != "群聊") {
                    item.nickname = s.nickname
                    item.field_nickname = s.field_nickname
                }
                if (s.content.isNotEmpty()) {
                    item.content = s.content
                    item.field_content = s.field_content
                }
                if (s.conversationTime.isNotEmpty() && s.conversationTime != "error") {
                    item.conversationTime = s.conversationTime
                }
            }
        }
        return list
    }

    fun getWechatTeam(): Any {
        val cursor = XposedHelpers.callMethod(MessageHandler.MessageDatabaseObject, "rawQuery", SqlForByUsername("weixin"), null) as Cursor
        val indexes = buildColumnIndexes(cursor)
        try {
            cursor.moveToNext()
            return buildChatInfoModelByCursor(cursor, indexes)
        } finally {
            cursor.close()
        }
    }


    @Synchronized
    fun getSpecChatRoom(forceRefresh: Boolean = false): ArrayList<ChatInfoModel> {
        val now = SystemClock.uptimeMillis()
        val cached = cachedChatRoomList
        if (!forceRefresh && cached != null && now - cachedChatRoomTime < ChatRoomCacheDuration) {
            return cached
        }

        val list = getAllChatRoom()
        val chatroomList = AppSaveInfo.getWhiteList(AppSaveInfo.WHITE_LIST_CHAT_ROOM).toHashSet()
        val data = ArrayList<ChatInfoModel>(list.size)

        for (item in list) {
            if (!chatroomList.contains(item.field_username.toString())) {
                data.add(item)
            }
        }

        cachedChatRoomList = data
        cachedChatRoomNames = HashSet<String>(data.size).apply {
            data.forEach { add(it.field_username.toString()) }
        }
        cachedChatRoomTime = SystemClock.uptimeMillis()

        if (LogUtils.isOpen()) {
            LogUtils.log("MessageFactory, getSpecChatRoom, list = ${list.joinToString { it.toString() }}, data = ${data.joinToString { it.toString() }}")
        }
        return data
    }

    /**
     * 判断某个会话是否属于群聊助手（带缓存，避免每次会话变更都查数据库）
     */
    @Synchronized
    fun isSpecChatRoom(username: String): Boolean {
        val now = SystemClock.uptimeMillis()
        if (cachedChatRoomNames == null || now - cachedChatRoomTime >= ChatRoomCacheDuration) {
            getSpecChatRoom()
        }
        return cachedChatRoomNames?.contains(username) == true
    }

    @Synchronized
    fun invalidateChatRoomCache() {
        cachedChatRoomList = null
        cachedChatRoomNames = null
        cachedChatRoomTime = 0L
    }

    @Synchronized
    fun getChatRoomCacheTime(): Long = cachedChatRoomTime

    @Synchronized
    fun getChatRoomCacheRemainingTime(): Long {
        if (cachedChatRoomList == null || cachedChatRoomTime == 0L) return 0L
        val remaining = ChatRoomCacheDuration - (SystemClock.uptimeMillis() - cachedChatRoomTime)
        return if (remaining > 0) remaining else 0L
    }

    fun clearSpecChatRoomUnRead() {
        clearListUnRead(getSpecChatRoom())
        invalidateChatRoomCache()
    }

    private fun clearListUnRead(list: ArrayList<ChatInfoModel>) {
        list.forEach { chatInfoModel: ChatInfoModel ->
            if (chatInfoModel.field_unReadCount > 0) {
                XposedHelpers.callMethod(MessageHandler.MessageDatabaseObject, WXObject.Message.M.EXECSQL,
                        "update rconversation set unReadCount = 0 where username = '${chatInfoModel.field_username}'")
            }
        }
    }

    fun getUnReadCountItem(list: ArrayList<ChatInfoModel>) = list.count { it.unReadCount > 0 }

    fun getUnMuteUnReadCount(list: ArrayList<ChatInfoModel>) = list.filter { it.chatRoomMuteFlag }.sumBy { it.unReadCount }

    fun getUnReadCount(list: ArrayList<ChatInfoModel>) = list.sumBy { it.unReadCount }

    fun getUnMuteChatRoomList(list: ArrayList<ChatInfoModel>) = list.filter { it.chatRoomMuteFlag }

    fun getSingle(field_username: String): ChatInfoModel {
        val cursor = XposedHelpers.callMethod(MessageHandler.MessageDatabaseObject,
                WXObject.Message.M.QUERY, getDataBaseFactory(MessageHandler.MessageDatabaseObject!!),
                SqlForByUsername(field_username), null, null) as Cursor
        val indexes = buildColumnIndexes(cursor)
        try {
            cursor.moveToNext()
            return buildChatInfoModelByCursor(cursor, indexes)
        } finally {
            cursor.close()
        }
    }

    fun getStickFlagInfo(obj: Any?) =
            ConversationReflectFunction.stickyHeaderHandlerMethod.invoke(null, obj, 4, 0L) as Long

    private fun buildColumnIndexes(cursor: Cursor): HashMap<String, Int> {
        val indexes = HashMap<String, Int>(ChatRoomColumns.size)
        ChatRoomColumns.forEach { indexes[it] = cursor.getColumnIndex(it) }
        return indexes
    }

    private fun buildChatInfoModelByCursor(cursor: Cursor, indexes: Map<String, Int>): ChatInfoModel {

        return ChatInfoModel().apply {
            field_username = cursor.getString(indexes.getValue("username"))
            field_nickname = cursor.getString(indexes.getValue("nickname"))
            field_content = cursor.getString(indexes.getValue("content"))
            field_digest = cursor.getString(indexes.getValue("digest"))
            field_digestUser = cursor.getString(indexes.getValue("digestUser"))
            field_editingMsg = cursor.getString(indexes.getValue("editingMsg"))
            field_msgType = cursor.getString(indexes.getValue("msgType"))
            field_conversationTime = cursor.getLong(indexes.getValue("conversationTime"))
            field_isSend = cursor.getInt(indexes.getValue("isSend"))
            field_status = cursor.getInt(indexes.getValue("status"))
            field_flag = cursor.getLong(indexes.getValue("flag"))
            field_attrflag = cursor.getInt(indexes.getValue("attrflag"))
            field_atCount = cursor.getInt(indexes.getValue("atCount"))
            field_unReadMuteCount = cursor.getInt(indexes.getValue("unReadMuteCount"))
            field_UnReadInvite = cursor.getInt(indexes.getValue("UnReadInvite"))
            field_unReadCount = cursor.getInt(indexes.getValue("unReadCount"))
            field_lvbuff = cursor.getBlob(indexes.getValue("lvbuff"))
            field_usernameFlag = cursor.getInt(indexes.getValue("usernameFlag"))

            // 微信 8.0.81 官方置顶标记：it3.b.c(conv, 4, 0L) != 0，
            // 即 flag 的 0x4000000000000000 位（见 targe 的 storage.n4.M 与 it3.b.b case 4）
            stickyFlag = if ((field_flag and 0x4000000000000000L) != 0L) 1L else 0L

            if (MainAdapter.isOriginAdapterIsInitialized()) {
                content = try {
                    ConversationReflectFunction.getConversationContent(MainAdapter.originAdapter, this)
                } catch (e: Throwable) {
                    e.printStackTrace()
                    ""
                }
                nickname = if (field_nickname.isEmpty()) "群聊" else field_nickname
            } else {
                content = field_content
                nickname = if (field_nickname.isEmpty()) "群聊" else field_nickname
            }

            chatRoomMuteFlag = try {
                ByteBuffer.wrap(field_lvbuff).apply { position(1) }.getInt(39) > 0
            } catch (e: Throwable) {
                false
            }

            conversationTime = if (MainAdapter.adapterIsInitialized()) {
                ConversationReflectFunction.getConversationTimeString(MainAdapter.originAdapter, field_conversationTime)
            } else {
                "error"
            }

            unReadCount = field_unReadCount
            unReadMuteCount = field_unReadMuteCount
        }
    }


}
