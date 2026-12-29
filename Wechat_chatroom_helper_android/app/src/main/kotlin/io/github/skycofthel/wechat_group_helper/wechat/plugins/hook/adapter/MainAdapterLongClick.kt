package io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.adapter

import android.app.Activity
import android.view.ContextMenu
import android.view.MenuItem
import android.view.View
import android.widget.AdapterView
import android.widget.ListView
import io.github.skycofthel.wechat_group_helper.LogUtils
import io.github.skycofthel.wechat_group_helper.PageType
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.io.WechatJsonUtils
import io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel
import io.github.skycofthel.wechat_group_helper.wechat.plugins.RuntimeInfo
import io.github.skycofthel.wechat_group_helper.wechat.plugins.classparser.WXObject
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.main.MainLauncherUI
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.message.MessageFactory
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Constructor

object MainAdapterLongClick {


    var currentLongClickUsername = ""
    var onItemLongClickMethodInvokeGetItemFlagNickName = ""
    var onCreateContextMenuMethodInvokeGetChatRoomFlag = false

    const val MENU_ITEM_CLEAR_UNREAD_CHATROOM = 1024

    const val MENU_ITEM_REMOVE_CHATROOM = 1054

    const val MENU_ITEM_ADD_CHATROOM = 1064

    val CoordinateField = XposedHelpers.findClass(WXObject.Adapter.C.ConversationLongClickListener, RuntimeInfo.classloader).declaredFields.firstOrNull { it.type == IntArray::class.java }!!

    fun getConversationLongClickClassConstructor(): Constructor<*> {
        val longClickClass = XposedHelpers.findClass(WXObject.Adapter.C.ConversationLongClickListener, RuntimeInfo.classloader)
        return longClickClass.getConstructor(MainAdapter.originAdapter::class.java, ListView::class.java, Activity::class.java, IntArray::class.java)
    }


    fun executeHook() {

        val conversationLongClickListener = XposedHelpers.findClass(WXObject.Adapter.C.ConversationLongClickListener, RuntimeInfo.classloader)
        val conversationMenuItemSelectedListener = XposedHelpers.findClass(WXObject.Adapter.C.ConversationMenuItemSelectedListener, RuntimeInfo.classloader)

        XposedHelpers.findAndHookMethod(conversationLongClickListener, WXObject.Adapter.M.OnItemLongClick,
                AdapterView::class.java, View::class.java, Int::class.java, Long::class.java, object : XC_MethodHook() {

            override fun beforeHookedMethod(param: MethodHookParam) {

                val longClickListener = param.thisObject

                currentLongClickUsername = XposedHelpers.getObjectField(longClickListener, "talker") as String

                LogUtils.log("MainAdapterLongClick, OnItemLongClick = $currentLongClickUsername")


                if (RuntimeInfo.currentPage != PageType.MAIN) {
                    return
                }

                val index = param.args[2]

                if (MainAdapter.firstChatRoomPosition != -1 && (MainAdapter.firstChatRoomPosition + MainAdapter.listView.headerViewsCount) == index) {
                    onCreateContextMenuMethodInvokeGetChatRoomFlag = true
                }
            }

        })


        XposedHelpers.findAndHookMethod(conversationLongClickListener, WXObject.Adapter.M.OnCreateContextMenu,
                ContextMenu::class.java, View::class.java, ContextMenu.ContextMenuInfo::class.java, object : XC_MethodHook() {

            override fun afterHookedMethod(param: MethodHookParam) {

                val contextMenu = param.args[0]
                val view = param.args[1]
                val contextMenuInfo = param.args[2]

                val longClickListener = param.thisObject

                currentLongClickUsername = XposedHelpers.getObjectField(longClickListener, "talker") as String

                LogUtils.log("MainAdapterLongClick, OnCreateContextMenu = $currentLongClickUsername")
                LogUtils.log("OnCreateContextMenu, contextMenu = $contextMenu, view = $view, contextMenuInfo = $contextMenuInfo")

                val position = XposedHelpers.getIntField(contextMenuInfo, "position")

                if (onCreateContextMenuMethodInvokeGetChatRoomFlag) {
                    onCreateContextMenuMethodInvokeGetChatRoomFlag = false
                    XposedHelpers.callMethod(contextMenu, "clear")
                    XposedHelpers.callMethod(contextMenu, "add", position, MENU_ITEM_CLEAR_UNREAD_CHATROOM, 0, "所有群聊标为已读")
//                    if (chatRoomStickyValue > 0)
//                        XposedHelpers.callMethod(contextMenu, "add", position, MENU_ITEM_STICK_HEADER_CHATROOM_DISABLE, 0, "取消群聊助手置顶")
//                    else
//                        XposedHelpers.callMethod(contextMenu, "add", position, MENU_ITEM_STICK_HEADER_CHATROOM_ENABLE, 0, "群聊助手置顶")
                }

                val presenter = RuntimeInfo.chatRoomViewPresenter
                val currentChatRoomData = if (presenter != null && presenter.isStarted()) {
                    presenter.getCurrentData()
                } else {
                    arrayListOf<ChatInfoModel>()
                }
                if (currentChatRoomData.any { it.field_username == currentLongClickUsername }) {
                    XposedHelpers.callMethod(contextMenu, "add", position, MENU_ITEM_REMOVE_CHATROOM, 0, "移出群助手")
                }

                if (AppSaveInfo.getWhiteList(AppSaveInfo.WHITE_LIST_CHAT_ROOM).contains(currentLongClickUsername)) {
                    XposedHelpers.callMethod(contextMenu, "add", position, MENU_ITEM_ADD_CHATROOM, 0, "添加到群助手")
                }
            }

        })


        XposedHelpers.findAndHookMethod(conversationMenuItemSelectedListener, WXObject.Adapter.M.OnMMMenuItemSelected,
                MenuItem::class.java, Int::class.java, object : XC_MethodHook() {

            override fun beforeHookedMethod(param: MethodHookParam) {

                val menuItem = param.args[0] as MenuItem

                LogUtils.log("MainAdapterLongClick, OnMMMenuItemSelected = $currentLongClickUsername, id = ${menuItem.itemId}")

                when (menuItem.itemId) {

                    MENU_ITEM_CLEAR_UNREAD_CHATROOM -> {
                        MessageFactory.clearSpecChatRoomUnRead()
                        RuntimeInfo.chatRoomViewPresenter?.refreshList(false, Any())
                    }

                    MENU_ITEM_REMOVE_CHATROOM -> {
                        AppSaveInfo.setWhiteList(AppSaveInfo.WHITE_LIST_CHAT_ROOM, currentLongClickUsername)
                        WechatJsonUtils.putFileString()
                        MessageFactory.invalidateChatRoomCache()
                    }

                    MENU_ITEM_ADD_CHATROOM -> {
                        AppSaveInfo.removeWhitList(AppSaveInfo.WHITE_LIST_CHAT_ROOM, currentLongClickUsername)
                        WechatJsonUtils.putFileString()
                        MessageFactory.invalidateChatRoomCache()
                    }
                }

                if (menuItem.itemId in MENU_ITEM_CLEAR_UNREAD_CHATROOM..MENU_ITEM_ADD_CHATROOM) {
                    MainLauncherUI.refreshListMainUI()
                    param.result = null
                }
            }

            override fun afterHookedMethod(param: MethodHookParam?) {

                val presenter = RuntimeInfo.chatRoomViewPresenter ?: return
                if (!presenter.isStarted()) return

                if (presenter.getCurrentData().none { it.field_username == currentLongClickUsername }) return

                /**
                 * 如果当前的点击项是助手里面的某项,刷新助手的数据
                 *
                 * ps:点击了删除此会话时，需要更新adapter
                 */
                presenter.refreshList(false, Any())

            }


        })
    }
}
