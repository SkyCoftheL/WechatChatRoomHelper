package io.github.skycofthel.wechat_group_helper.wechat.plugins

import android.annotation.SuppressLint
import io.github.skycofthel.wechat_group_helper.PageType
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.ChatRoomViewPresenter

object RuntimeInfo {

    var currentPage = PageType.MAIN

    lateinit var classloader: ClassLoader

    /** 当前微信变体：CN=国内版，PLAY=Google Play 版，UNKNOWN=尚未识别 */
    @Volatile
    var variant: WechatVariant = WechatVariant.UNKNOWN

    @SuppressLint("StaticFieldLeak")
    var chatRoomViewPresenter: ChatRoomViewPresenter? = null
}