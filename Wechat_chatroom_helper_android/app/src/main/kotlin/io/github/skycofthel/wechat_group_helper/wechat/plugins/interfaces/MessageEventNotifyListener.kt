package io.github.skycofthel.wechat_group_helper.wechat.plugins.interfaces

import io.github.skycofthel.wechat_group_helper.LogUtils

interface MessageEventNotifyListener {

    fun onEntryPositionChanged(chatroomPosition: Int) {
        if (!LogUtils.isOpen()) return
        LogUtils.log("MessageEventNotifyListener, onEntryPositionChanged, chatroomPosition = $chatroomPosition")
    }
}
