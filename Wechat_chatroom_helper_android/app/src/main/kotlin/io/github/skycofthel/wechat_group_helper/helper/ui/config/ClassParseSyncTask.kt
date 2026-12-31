package io.github.skycofthel.wechat_group_helper.helper.ui.config

import android.app.Activity
import android.os.AsyncTask
import android.os.Build
import android.os.Message
import androidx.annotation.RequiresApi
import io.github.skycofthel.wechat_group_helper.R
import io.github.skycofthel.wechat_group_helper.helper.ui.config.SyncHandler.Companion.HANDLER_SHOW_NEXT_BUTTON
import io.github.skycofthel.wechat_group_helper.helper.ui.config.SyncHandler.Companion.HANDLER_TEXT_ADDITION
import io.github.skycofthel.wechat_group_helper.helper.ui.config.SyncHandler.Companion.HANDLER_TEXT_CHANGE_LINE
import io.github.skycofthel.wechat_group_helper.helper.ui.config.SyncHandler.Companion.TEXT_COLOR_ERROR
import io.github.skycofthel.wechat_group_helper.helper.ui.config.SyncHandler.Companion.TEXT_COLOR_NORMAL
import io.github.skycofthel.wechat_group_helper.helper.ui.config.SyncHandler.Companion.TEXT_COLOR_PASS
import io.github.skycofthel.wechat_group_helper.helper.ui.config.SyncHandler.Companion.getType
import io.github.skycofthel.wechat_group_helper.helper.ui.config.SyncHandler.Companion.makeTypeSpec
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.io.WechatJsonUtils
import io.github.skycofthel.wechat_group_helper.wechat.plugins.PlayClassConfig
import io.github.skycofthel.wechat_group_helper.wechat.plugins.WechatCidReader
import io.github.skycofthel.wechat_group_helper.wechat.plugins.WechatVariant
import io.github.skycofthel.wechat_group_helper.wechat.plugins.WechatVariantDetector
import io.github.skycofthel.wechat_group_helper.wechat.plugins.classparser.WXClassParser
import dalvik.system.DexClassLoader
import net.dongliu.apk.parser.ApkFile
import io.github.skycofthel.wechat_group_helper.helper.MyApplication
import java.io.File
import java.lang.ref.WeakReference
import java.lang.reflect.AnnotatedElement
import java.lang.reflect.Method
import java.util.*

class ClassParseSyncTask(syncHandler: SyncHandler, activity: Activity) : AsyncTask<String, Unit, Boolean>() {

    private val weakH = WeakReference<SyncHandler>(syncHandler)
    private val weakA = WeakReference<Activity>(activity)

    private val random = Random()

    private val RANDOM_CHANGE_CLASS_NUMBER = 1000
    private var CURRENT_RANDOM_CURSOR = 1

    private var configData = hashMapOf<String, String>()
    private var detectedWechatVersionCode: String = "-1"
    private var detectedWechatVersionName: String = ""

    companion object {
        private const val MIN_CN_WECHAT_VERSION_CODE = 3240L
        private const val MIN_PLAY_WECHAT_VERSION_CODE = 3204L
    }


    @RequiresApi(Build.VERSION_CODES.P)
    override fun doInBackground(vararg params: String): Boolean {
        val srcPath = params[0]
        val optimizedDirectory = params[1]

        try {
            val classes = mutableListOf<Class<*>>()


            val apkFile = ApkFile(File(srcPath))
            val dexClasses = apkFile.dexClasses
            val classLoader = DexClassLoader(srcPath, optimizedDirectory, null, weakA.get()?.classLoader)

            val cid = WechatCidReader.readCid(srcPath, classLoader)
            val variant = when (WechatVariantDetector.variantFromCid(cid)) {
                WechatVariant.UNKNOWN -> WechatVariantDetector.detectByClassLoader(classLoader)
                else -> WechatVariantDetector.variantFromCid(cid)
            }

            val wechatVersionCode = apkFile.apkMeta.versionCode.toLong()
            val wechatVersionName = apkFile.apkMeta.versionName ?: ""
            detectedWechatVersionCode = wechatVersionCode.toString()
            detectedWechatVersionName = wechatVersionName

            sendMessageToHandler(makeTypeSpec(HANDLER_TEXT_ADDITION, TEXT_COLOR_NORMAL),
                    weakA.get()!!.getString(R.string.config_step3_text1),
                    srcPath, wechatVersionName, wechatVersionCode.toString())

            val minVersionCode = when (variant) {
                WechatVariant.CN -> MIN_CN_WECHAT_VERSION_CODE
                WechatVariant.PLAY -> MIN_PLAY_WECHAT_VERSION_CODE
                WechatVariant.UNKNOWN -> -1L
            }
            if (minVersionCode <= 0L) {
                sendMessageToHandler(makeTypeSpec(HANDLER_TEXT_ADDITION, TEXT_COLOR_ERROR),
                        "无法识别当前微信版本类型（cid=$cid），需要国内版微信版本号 >= $MIN_CN_WECHAT_VERSION_CODE 或 Play 版微信版本号 >= $MIN_PLAY_WECHAT_VERSION_CODE，请安装受支持的微信版本后重试。")
                return false
            }
            if (wechatVersionCode < minVersionCode) {
                val variantName = if (variant == WechatVariant.PLAY) "Play 版" else "国内版"
                sendMessageToHandler(makeTypeSpec(HANDLER_TEXT_ADDITION, TEXT_COLOR_ERROR),
                        "当前微信版本过低：$variantName $wechatVersionName ($wechatVersionCode)，需要微信版本号 >= $minVersionCode，请升级微信后重试。")
                return false
            }

            AppSaveInfo.setCidInfo(cid)
            AppSaveInfo.setPlayVersionInfo(variant == WechatVariant.PLAY)
            AppSaveInfo.setSuitWechatDataInfo(false)
            WechatJsonUtils.putFileString()


            dexClasses.map { it.classType.substring(1, it.classType.length - 1).replace("/", ".") }
                    /**
                     * 8031混淆到包名，所以暂时注释掉包名筛选
                     */
//                    .filter { it.contains(Constants.WECHAT_PACKAGE_NAME) }
                    .forEachIndexed { index, className ->
                        try {
                            val clazz = classLoader.loadClass(className)
                            classes.add(clazz)
                        } catch (e: Throwable) {
                        }

                        if (index == CURRENT_RANDOM_CURSOR) {
                            CURRENT_RANDOM_CURSOR += random.nextInt(RANDOM_CHANGE_CLASS_NUMBER)
                            sendMessageToHandler(makeTypeSpec(HANDLER_TEXT_CHANGE_LINE, TEXT_COLOR_NORMAL),
                                    weakA.get()!!.getString(R.string.config_step3_text6), index + 1, classes.size)
                        }
                    }

            if (variant == WechatVariant.PLAY) {
                configData.putAll(PlayClassConfig.build(classLoader))
                sendMessageToHandler(makeTypeSpec(HANDLER_TEXT_ADDITION, TEXT_COLOR_NORMAL),
                        "识别微信版本：cid=$cid，Play 版配置")
            } else {
                configData["conversationWithCacheAdapter"] = parseAdapterName("conversationWithCacheAdapter") {
                    WXClassParser.Adapter.getConversationWithCacheAdapter(classes)
                }
                configData["conversationLongClickListener"] = parseAdapterName("conversationLongClickListener") {
                    WXClassParser.Adapter.getConversationLongClickListener(classes)
                }
                configData["conversationClickListener"] = parseAdapterName("conversationClickListener") {
                    WXClassParser.Adapter.getConversationClickListener(classes)
                }
                configData["conversationMenuItemSelectedListener"] = parseAdapterName("conversationMenuItemSelectedListener") {
                    WXClassParser.Adapter.getConversationMenuItemSelectedListener(classes)
                }
                configData["conversationStickyHeaderHandler"] = parseAdapterName("conversationStickyHeaderHandler") {
                    WXClassParser.Adapter.getConversationStickyHeaderHandler(classes)
                }
              //  configData["logcat"] = parseAnnotatedElementToName(WXClassParser.PlatformTool.getLogcat(classes))
                configData["conversationAvatar"] = parseAdapterName("conversationAvatar") {
                    WXClassParser.Adapter.getConversationAvatar(classes)
                }
                sendMessageToHandler(makeTypeSpec(HANDLER_TEXT_ADDITION, TEXT_COLOR_NORMAL),
                        "识别微信版本：cid=$cid，国内版配置")
            }


            writeNewConfig()

            sendMessageToHandler(makeTypeSpec(HANDLER_TEXT_ADDITION, TEXT_COLOR_PASS),
                    weakA.get()!!.getString(R.string.config_step3_text3),
                    WechatJsonUtils.configPath, detectedWechatVersionName,
                    detectedWechatVersionCode)

            return true
        } catch (e: Throwable) {
            sendMessageToHandler(makeTypeSpec(HANDLER_TEXT_ADDITION, TEXT_COLOR_ERROR),
                    e.toString() + "\n" + e.stackTrace.joinToString("\n") { it.toString() })
            e.printStackTrace()
            return false
        }

    }

    override fun onPreExecute() {
        sendMessageToHandler(makeTypeSpec(HANDLER_TEXT_ADDITION, TEXT_COLOR_NORMAL),
                weakA.get()!!.getString(R.string.config_step3_text0))
        sendMessageToHandler(makeTypeSpec(HANDLER_TEXT_ADDITION, TEXT_COLOR_NORMAL),
                weakA.get()!!.getString(R.string.config_step3_text2))
    }

    override fun onPostExecute(result: Boolean) {
        sendMessageToHandler(makeTypeSpec(HANDLER_SHOW_NEXT_BUTTON, TEXT_COLOR_NORMAL), String())
        if (result) {
            AppSaveInfo.setSuitWechatDataInfo(true)
            AppSaveInfo.setWechatVersionInfo(detectedWechatVersionCode)
            AppSaveInfo.setWechatVersionName(detectedWechatVersionName)
            AppSaveInfo.setHelpVersionCodeInfo(MyApplication.get().getHelperVersionCode().toString())
            WechatJsonUtils.putFileString()
        }
    }

    /**
     * 解析某一项旧版配置对应的类名。
     * 新版微信（8.0.5x 之后的 MvvmList 会话架构）里旧类大多已经不存在，
     * 找不到时不再抛异常，写空字符串跳过，保证向导能走完。
     */
    private fun parseAdapterName(key: String, lookup: () -> Class<*>?): String {
        val element = try {
            lookup()
        } catch (t: Throwable) {
            null
        }
        if (element == null) {
            sendMessageToHandler(
                makeTypeSpec(HANDLER_TEXT_ADDITION, TEXT_COLOR_NORMAL),
                "旧版配置项 $key 在当前微信版本中不存在，已跳过（新版虚拟会话归拢无需该项）。"
            )
            return ""
        }
        return parseAnnotatedElementToName(element)
    }

    @Throws(Exception::class)
    private fun parseAnnotatedElementToName(element: AnnotatedElement?): String {
        return if (element == null) throw ClassNotFoundException()
        else {
            sendMessageToHandler(makeTypeSpec(HANDLER_TEXT_ADDITION, TEXT_COLOR_NORMAL), weakA.get()!!.getString(R.string.config_step3_text4), element)
            when (element) {
                is Method -> element.name
                is Class<*> -> element.name
                else -> ""
            }
        }
    }

    @Throws(Exception::class)
    private fun parseAnnotatedElementToName(element: Int?): String {
        sendMessageToHandler(makeTypeSpec(HANDLER_TEXT_ADDITION, TEXT_COLOR_NORMAL), weakA.get()!!.getString(R.string.config_step3_text4), element.toString())
        return element.toString()
    }

    private fun writeNewConfig() {
        configData.entries.forEach {
            val key = it.key
            val value = it.value

            AppSaveInfo.addConfigItem(key, value)
            sendMessageToHandler(makeTypeSpec(HANDLER_TEXT_ADDITION, TEXT_COLOR_NORMAL), weakA.get()!!.getString(R.string.config_step3_text5), key, value)
        }
    }

    private fun sendMessageToHandler(type: Int, text: String, vararg args: Any) {
        val syncHandler = weakH.get()!!
        when (getType(type)) {
            HANDLER_TEXT_ADDITION,
            HANDLER_TEXT_CHANGE_LINE -> {
                syncHandler.sendMessage(Message.obtain(syncHandler, type,
                        String.format(Locale.CHINESE, text, *args)))
            }
            HANDLER_SHOW_NEXT_BUTTON -> {
                syncHandler.sendMessage(Message.obtain(syncHandler, type))
            }
        }
    }

}
