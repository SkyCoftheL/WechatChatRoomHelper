package io.github.skycofthel.wechat_group_helper.helper.ui.newConfig

import io.github.skycofthel.wechat_group_helper.helper.ui.newConfig.viewmodel.ConfigMessage
import io.github.skycofthel.wechat_group_helper.helper.ui.newConfig.viewmodel.WechatClassParserTask
import io.github.skycofthel.wechat_group_helper.helper.ui.newConfig.viewmodel.WechatClasses
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.io.WechatJsonUtils
import kotlinx.coroutines.flow.MutableSharedFlow
import org.koin.java.KoinJavaComponent.inject

class ClassParserRepository {
    suspend fun getParserMessageAndResult(
        messageListFlow: MutableSharedFlow<ConfigMessage>,
        parseResultFlow: MutableSharedFlow<Result<WechatClasses>>
    ) {

        val wechatClassParserTask: WechatClassParserTask by inject(WechatClassParserTask::class.java)
        val wechatClassesResult = wechatClassParserTask.parseClasses {
            messageListFlow.emit(it)
        }
        parseResultFlow.emit(wechatClassesResult)
    }
}