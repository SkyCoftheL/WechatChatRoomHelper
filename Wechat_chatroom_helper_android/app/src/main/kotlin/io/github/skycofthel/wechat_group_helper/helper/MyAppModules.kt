package io.github.skycofthel.wechat_group_helper.helper

import io.github.skycofthel.wechat_group_helper.helper.ui.newConfig.ClassParserRepository
import io.github.skycofthel.wechat_group_helper.helper.ui.newConfig.viewmodel.NewConfigViewModel
import io.github.skycofthel.wechat_group_helper.helper.ui.newConfig.viewmodel.WechatClassParserTask
import org.koin.android.ext.koin.androidApplication
import org.koin.dsl.module

val myAppModules = module {

    factory { NewConfigViewModel(get()) }

    factory { ClassParserRepository() }

    factory {
        WechatClassParserTask(androidApplication())
    }
}