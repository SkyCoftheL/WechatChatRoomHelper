package io.github.skycofthel.wechat_group_helper.wechat.plugins

/**
 * Play 版配置向导写入的类名配置。
 *
 * 新 Hook 策略本身不依赖这些旧配置项做分发，但仍按原有 config.json 结构写入，
 * 避免旧配置反射代码拿到空字符串或错误的国内版类名（例如空 conversationStickyHeaderHandler 会触发 findClass("")）。
 */
object PlayClassConfig {

    private const val PLAY_LIST_ADAPTER_RECYCLER = "oq5.v"
    private const val PLAY_LIST_ADAPTER_LEGACY = "iq5.a1"
    private const val PLAY_CLICK_LISTENER = "com.tencent.mm.ui.conversation.z2"
    private const val PLAY_LONG_CLICK_LISTENER = "com.tencent.mm.ui.conversation.x3"
    private const val PLAY_MENU_LISTENER = "com.tencent.mm.ui.conversation.r0"
    private const val PLAY_STICKY_HEADER = "nq3.b"
    private const val PLAY_AVATAR = "com.tencent.mm.pluginsdk.ui.u"

    fun build(classLoader: ClassLoader?): Map<String, String> {
        val recyclerOk = WechatCidReader.classExists(classLoader, PLAY_LIST_ADAPTER_RECYCLER)
        val legacyOk = WechatCidReader.classExists(classLoader, PLAY_LIST_ADAPTER_LEGACY)
        return linkedMapOf(
            "conversationWithCacheAdapter" to when {
                recyclerOk -> PLAY_LIST_ADAPTER_RECYCLER
                legacyOk -> PLAY_LIST_ADAPTER_LEGACY
                else -> ""
            },
            "conversationLongClickListener" to if (WechatCidReader.classExists(classLoader, PLAY_LONG_CLICK_LISTENER)) PLAY_LONG_CLICK_LISTENER else "",
            "conversationClickListener" to if (WechatCidReader.classExists(classLoader, PLAY_CLICK_LISTENER)) PLAY_CLICK_LISTENER else "",
            "conversationMenuItemSelectedListener" to if (WechatCidReader.classExists(classLoader, PLAY_MENU_LISTENER)) PLAY_MENU_LISTENER else "",
            "conversationStickyHeaderHandler" to if (WechatCidReader.classExists(classLoader, PLAY_STICKY_HEADER)) PLAY_STICKY_HEADER else "",
            "conversationAvatar" to if (WechatCidReader.classExists(classLoader, PLAY_AVATAR)) PLAY_AVATAR else ""
        )
    }
}