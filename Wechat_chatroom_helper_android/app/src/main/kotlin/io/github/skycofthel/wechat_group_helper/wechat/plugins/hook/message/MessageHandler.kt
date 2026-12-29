package io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.message

import android.content.ContentValues
import android.database.Cursor
import io.github.skycofthel.wechat_group_helper.LogUtils
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.wechat.plugins.RuntimeInfo
import io.github.skycofthel.wechat_group_helper.wechat.plugins.classparser.WXObject
import io.github.skycofthel.wechat_group_helper.wechat.plugins.interfaces.MessageEventNotifyListener
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers

/**
 * Created by Mr.Zdy on 2018/3/31.
 */
object MessageHandler {

    private const val MessageDBName = "EnMicroMsg.db"

    //查询当前第一个群聊的会话信息
    private const val SqlForGetFirstChatroom = "select username, flag, conversationTime from rconversation " +
            "where  username like '%@chatroom' " +
            "and ( parentRef is null  or parentRef = '' or parentRef = 'message_fold' ) " +
            "order by flag desc limit 1"

    //查询除去群聊的sql语句，可以通过拼接添加自定义名单
    private var SqlForNewAllContactConversation =
            arrayOf("select rconversation.unReadCount, rconversation.status, rconversation.isSend, " +
                    "rconversation.conversationTime, rconversation.username, rconversation.content, " +
                    "rconversation.msgType, rconversation.flag, rconversation.digest, " +
                    "rconversation.digestUser, rconversation.attrflag, rconversation.editingMsg, " +
                    "rconversation.atCount, rconversation.unReadMuteCount, " +
                    "rconversation.UnReadInvite, rconversation.hasTodo, rconversation.hbMarkRed, " +
                    "rconversation.remitMarkRed, rconversation.parentRef " +
                    "from rconversation, rcontact where " +
                    "( rconversation.username = rcontact.username and rcontact.username not like '%@chatroom') ",
                    "and  ( parentRef is null  or parentRef = '' or parentRef = 'message_fold' )",
                    "and rconversation.username != 'qmessage' and rconversation.username != 'appbrand_notify_message' and rconversation.username != 'message_fold' ",
                    "order by flag desc")

    //微信原始的查询所有消息回话的语句，通过分段来筛选出相关逻辑
    private val FilterListForOriginAllConversation =
            arrayOf("select unReadCount, status, isSend, conversationTime, username, content, msgType,",
                    "parentRef is null",
                    //"or parentRef = ''",
                    "and rconversation.username != 'qmessage'",
                    "order by flag desc")

    //判断当前sql语句是否为微信原始的会话列表逻辑
    private fun isQueryOriginAllConversation(sql: String) = FilterListForOriginAllConversation.all { sql.contains(it) }

    /**
     * 我们自己在 Hook 里发起的查询会再次进入 Hook。
     * 用 ThreadLocal 标记，避免重复处理，也避免为了绕过递归再查一次同样的 SQL。
     */
    private val isHandlingConversationQuery = ThreadLocal<Boolean>()

    /**
     * 连接数据库的对象
     */
    @Volatile
    var MessageDatabaseObject: Any? = null

    private var iMainAdapterRefreshes = ArrayList<MessageEventNotifyListener>()

    @Volatile
    var totalUnReadCount: Int = 0

    fun addMessageEventNotifyListener(messageEventNotifyListener: MessageEventNotifyListener) {
        iMainAdapterRefreshes.add(messageEventNotifyListener)
    }

    /**
     * 一次遍历同时计算入口位置和未读总数，避免原来的两次循环、重复取列名，
     * 以及第二次循环因游标已到末尾而实际不生效的问题。
     */
    private fun updateEntryPositionAndUnread(cursor: Cursor, database: Any, factory: Any?) {
        val cursorForChatRoom = XposedHelpers.callMethod(
                database, WXObject.Message.M.QUERY, factory, SqlForGetFirstChatroom, null, null
        ) as Cursor

        val hasChatRoom = cursorForChatRoom.count > 0
        val firstChatRoomConversationTime: Long = if (hasChatRoom) {
            try {
                cursorForChatRoom.moveToNext()
                cursorForChatRoom.getLong(cursorForChatRoom.getColumnIndex("flag"))
            } catch (e: Throwable) {
                e.printStackTrace()
                0L
            }
        } else {
            0L
        }
        try {
            cursorForChatRoom.close()
        } catch (e: Throwable) {
            e.printStackTrace()
        }

        var chatRoomPosition = -1
        var total = 0
        val flagIndex = cursor.getColumnIndex("flag")
        val unreadIndex = cursor.getColumnIndex("unReadCount")

        try {
            while (cursor.moveToNext()) {
                if (chatRoomPosition == -1 && cursor.getLong(flagIndex) < firstChatRoomConversationTime) {
                    chatRoomPosition = cursor.position
                }
                total += cursor.getLong(unreadIndex).toInt()
            }

            // 保持在列表末尾显示入口；如果群聊列表为空，入口视图会显示“暂无群聊”
            if (chatRoomPosition == -1) {
                chatRoomPosition = cursor.count
            }
            totalUnReadCount = total
        } finally {
            // 交还给微信前把游标复位，微信会从第一条开始读
            cursor.moveToPosition(-1)
        }

        if (LogUtils.isOpen()) {
            LogUtils.log("MessageHook 2019-04-12 16:05:28, chatRoomPosition = $chatRoomPosition, totalUnReadCount = $totalUnReadCount")
        }

        iMainAdapterRefreshes.forEach { it.onEntryPositionChanged(chatRoomPosition) }
    }

    fun executeHook() {
        val database =
                XposedHelpers.findClass(WXObject.Message.C.SQLiteDatabase, RuntimeInfo.classloader)
        val databaseFactory =
                XposedHelpers.findClass(WXObject.Message.C.SQLiteDatabaseCursorFactory, RuntimeInfo.classloader)
        val databaseCancellationSignal =
                XposedHelpers.findClass(WXObject.Message.C.SQLiteCancellationSignal, RuntimeInfo.classloader)

        val queryHook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                // 这是本 Hook 内部发起的查询，直接放行
                if (isHandlingConversationQuery.get() == true) return

                val thisObject = param.thisObject
                val factory = param.args[0]
                val sql = param.args[1] as String
                val selectionArgs = param.args[2] as Array<*>?
                val editTable = param.args[3] as String?
                // 老版本微信/系统可能只有 4 个参数，没有 CancellationSignal
                val cancellation = if (param.args.size > 4) param.args[4] else null

                if (MessageDatabaseObject !== thisObject) {
                    val path = thisObject.toString()
                    if (path.endsWith(MessageDBName)) {
                        MessageDatabaseObject = thisObject
                        // 数据库对象变化（首次就绪/切换账号）时丢弃旧快照
                        MessageFactory.invalidateChatRoomCache()
                    }
                }

                if (!sql.contains("parentRef is null")) return

                when {
                    /**
                     * 如果本次查询是查询全部回话时（包括群聊）
                     * 修改返回结果为全部联系人回话（不包括群聊）
                     */
                    isQueryOriginAllConversation(sql) -> {

                        if (LogUtils.isOpen()) {
                            LogUtils.log("MessageHandler, isQueryOriginAllConversation， sql = $sql")
                            LogUtils.log("MessageHandler, originConversationSize = ${(param.result as Cursor).count}")
                        }

                        /**
                         * 刷新群聊助手列表（新方案：群助手二级页面是独立的 ConvBox Activity）
                         */
                        io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.newversion.ChatRoomActivityHook.refreshIfActive()

                        /**
                         * 获取群聊的白名单
                         */
                        val list = AppSaveInfo.getWhiteList(AppSaveInfo.WHITE_LIST_CHAT_ROOM)

                        /**
                         * sqlForAllConversation 这个变量是新的sql查询语句，用来过滤主页的群聊
                         */
                        val sqlForAllConversation =

                                //没有白名单，直接全部拼起来就完事
                                if (list.isEmpty()) {
                                    SqlForNewAllContactConversation.joinToString("") { it }
                                }

                                //有白名单就需要将白名单列表也在 sql 中拼起来
                                else {
                                    val mutableList = SqlForNewAllContactConversation.toMutableList()

                                    val postfix = mutableList.last()//最后一个
                                    val prefix = mutableList.dropLast(1).joinToString("") { it }//除去最后一个拼接字符串

                                    //组合字符串
                                    prefix + list.joinToString("' or rconversation.username = '", "or ( rconversation.username = rcontact.username and ( rconversation.username = '", "' )) ") { it } + postfix
                                }

                        if (LogUtils.isOpen()) {
                            LogUtils.log("MessageHandler, sqlForAllConversation =  $sqlForAllConversation")
                        }

                        isHandlingConversationQuery.set(true)
                        val result: Cursor = try {
                            if (param.args.size > 4) {
                                XposedHelpers.callMethod(thisObject, WXObject.Message.M.QUERY, factory, sqlForAllConversation, selectionArgs, editTable, cancellation) as Cursor
                            } else {
                                XposedHelpers.callMethod(thisObject, WXObject.Message.M.QUERY, factory, sqlForAllConversation, selectionArgs, editTable) as Cursor
                            }
                        } catch (e: Throwable) {
                            e.printStackTrace()
                            return
                        } finally {
                            isHandlingConversationQuery.remove()
                        }

                        // 先替换返回值，再遍历游标计算入口位置；即使计算异常，微信也能拿到可用的列表
                        param.result = result
                        try {
                            updateEntryPositionAndUnread(result, thisObject, factory)
                        } catch (e: Throwable) {
                            e.printStackTrace()
                            result.moveToPosition(-1)
                        }
                    }
                }

            }
        }

        try {
            XposedHelpers.findAndHookMethod(database, WXObject.Message.M.QUERY, databaseFactory,
                    String::class.java, Array<Any>::class.java, String::class.java,
                    databaseCancellationSignal, queryHook)
            LogUtils.log("PluginEntry, MessageHandler hook query DataBase")

        } catch (e: NoSuchMethodError) {
            // 兼容没有 CancellationSignal 参数的旧版 rawQueryWithFactory
            XposedHelpers.findAndHookMethod(database, WXObject.Message.M.QUERY, databaseFactory,
                    String::class.java, Array<Any>::class.java, String::class.java,
                    queryHook)
            LogUtils.log("PluginEntry, MessageHandler  hook query DataBase NoSuchMethodError")
        }

        XposedHelpers.findAndHookMethod(database, WXObject.Message.M.UPDATE,
                String::class.java, ContentValues::class.java, String::class.java,
                Array<String>::class.java, Int::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {

                        val thisObject = param.thisObject

                        if (MessageDatabaseObject !== thisObject) {
                            val path = thisObject.toString()
                            if (path.endsWith(MessageDBName)) {
                                MessageDatabaseObject = thisObject
                                MessageFactory.invalidateChatRoomCache()
                            }
                        }
                    }
                })
        LogUtils.log("PluginEntry, MessageHandler  hook UPDATE DataBase ")

    }
}
