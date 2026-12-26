package com.zdy.project.wechat_chatroom_helper.wechat.plugins.interfaces

import com.zdy.project.wechat_chatroom_helper.LogUtils

interface MessageEventNotifyListener {

    fun onEntryPositionChanged(chatroomPosition: Int) {
        if (!LogUtils.isOpen()) return
        LogUtils.log("MessageEventNotifyListener, onEntryPositionChanged, chatroomPosition = $chatroomPosition")
    }
}
