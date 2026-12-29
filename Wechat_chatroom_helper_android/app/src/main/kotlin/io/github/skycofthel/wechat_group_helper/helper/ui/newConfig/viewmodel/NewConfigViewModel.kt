package io.github.skycofthel.wechat_group_helper.helper.ui.newConfig.viewmodel

import android.graphics.Matrix
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.skycofthel.wechat_group_helper.R
import io.github.skycofthel.wechat_group_helper.helper.ui.config.SyncHandler
import io.github.skycofthel.wechat_group_helper.helper.ui.newConfig.ClassParserRepository
import io.github.skycofthel.wechat_group_helper.helper.ui.newConfig.ConfigPageState
import io.github.skycofthel.wechat_group_helper.helper.ui.newConfig.PermissionResult
import io.github.skycofthel.wechat_group_helper.helper.ui.newConfig.WriteConfigState
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.io.WechatJsonUtils
import io.github.skycofthel.wechat_group_helper.utils.DeviceUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import io.github.skycofthel.wechat_group_helper.helper.MyApplication

class NewConfigViewModel(
    private val classParserRepository: ClassParserRepository
) : ViewModel() {

    private val _stateFlow: MutableStateFlow<ConfigPageState> = MutableStateFlow(ConfigPageState.WelcomePage)
    val stateFlow: StateFlow<ConfigPageState> = _stateFlow.asStateFlow()

    val messageListFlow: MutableSharedFlow<ConfigMessage> = MutableSharedFlow()
    val parseResultFlow: MutableSharedFlow<Result<WechatClasses>> = MutableSharedFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun handleWriteConfig(
//        messageListFlow: MutableSharedFlow<ConfigMessage>,
//        parseResultFlow: MutableSharedFlow<Result<WechatClasses>>
    ) {
        messageListFlow.resetReplayCache()
        parseResultFlow.resetReplayCache()

        viewModelScope.launch(Dispatchers.IO) {
            classParserRepository.getParserMessageAndResult(messageListFlow, parseResultFlow)
        }

        parseResultFlow.collect {
            if (it.isSuccess) {
                val wechatClasses: WechatClasses = it.getOrThrow()

                toMap(wechatClasses).forEach { entry ->
                    val key = entry.key
                    val value = entry.value.toString()
                    AppSaveInfo.addConfigItem(key, value)
                }
                AppSaveInfo.setSuitWechatDataInfo(true)
                AppSaveInfo.setWechatVersionInfo(DeviceUtils.getWechatVersionCode(MyApplication.get()).toString())
                AppSaveInfo.setWechatVersionName(DeviceUtils.getWechatVersionName(MyApplication.get()))
                AppSaveInfo.setHelpVersionCodeInfo(MyApplication.get().getHelperVersionCode().toString())
                WechatJsonUtils.putFileString()
            }
        }
    }



    fun handleNextButton() {
        when (val value = _stateFlow.value) {
            is ConfigPageState.WelcomePage -> {
                viewModelScope.launch {
                    // Android 11+（含 Android 13）往公共目录写配置文件需要「所有文件访问权限」，
                    // 不再能跳过权限页，统一先进权限检查页，由权限页根据实际授权状态决定能否下一步
                    _stateFlow.emit(ConfigPageState.CheckPermissionPage(PermissionResult.Wait))
                }
            }

            is ConfigPageState.CheckPermissionPage -> {
                if (value.result is PermissionResult.Pass) {
                    viewModelScope.launch {
                        _stateFlow.emit(ConfigPageState.WriteFilePage(state = WriteConfigState.Wait))
                    }
                }
            }

            else -> {}
        }
    }

    fun handlePreviousButton() {
        when (_stateFlow.value) {
            is ConfigPageState.CheckPermissionPage -> {
                viewModelScope.launch {
                    _stateFlow.emit(ConfigPageState.WelcomePage)
                }
            }

            is ConfigPageState.WriteFilePage -> {
                viewModelScope.launch {
                    _stateFlow.emit(ConfigPageState.CheckPermissionPage(PermissionResult.Wait))
                }
            }

            else -> {}
        }
    }

    fun handlePermissionResult(checkResult: PermissionResult) {
        viewModelScope.launch {
            val configState = _stateFlow.value
            if (configState is ConfigPageState.CheckPermissionPage) {
                _stateFlow.emit(ConfigPageState.CheckPermissionPage(checkResult))
            }
        }
    }

    fun isNextButtonEnable(): Boolean {
        return when (val state = _stateFlow.value) {
            is ConfigPageState.CheckPermissionPage -> {
                state.result is PermissionResult.Pass
            }

            ConfigPageState.WelcomePage -> {
                true
            }

            is ConfigPageState.WriteFilePage -> {
                true
            }

            else -> false
        }
    }

    fun isPreviousButtonEnable(): Boolean {
        return when (val state = _stateFlow.value) {
            is ConfigPageState.CheckPermissionPage -> {
                true
            }

            ConfigPageState.WelcomePage -> {
                true
            }

            is ConfigPageState.WriteFilePage -> {
                true
            }

            else -> false
        }
    }
}