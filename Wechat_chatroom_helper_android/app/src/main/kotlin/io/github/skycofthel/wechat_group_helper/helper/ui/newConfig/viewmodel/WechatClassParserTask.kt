package io.github.skycofthel.wechat_group_helper.helper.ui.newConfig.viewmodel

import android.app.Application
import io.github.skycofthel.wechat_group_helper.Constants
import io.github.skycofthel.wechat_group_helper.R
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.wechat.plugins.PlayClassConfig
import io.github.skycofthel.wechat_group_helper.wechat.plugins.WechatCidReader
import io.github.skycofthel.wechat_group_helper.wechat.plugins.WechatVariant
import io.github.skycofthel.wechat_group_helper.wechat.plugins.WechatVariantDetector
import io.github.skycofthel.wechat_group_helper.wechat.plugins.classparser.WXClassParser
import dalvik.system.DexClassLoader
import net.dongliu.apk.parser.ApkFile
import java.io.File
import java.lang.reflect.AnnotatedElement
import java.lang.reflect.Method
import java.util.Locale
import kotlin.random.Random

class WechatClassParserTask(private val application: Application) {
    suspend fun parseClasses(messageCallback: suspend (ConfigMessage) -> Unit): Result<WechatClasses> {
        messageCallback(ConfigMessage(Type.Normal, "开始"))

        val srcPath = application.packageManager.getApplicationInfo(Constants.WECHAT_PACKAGE_NAME, 0).publicSourceDir
        val optimizedDirectory = application.getDir("dex", 0).absolutePath

        val wechatClasses = WechatClasses()

        try {
            val classes = mutableListOf<Class<*>>()

            val apkFile = ApkFile(File(srcPath))
            val dexClasses = apkFile.dexClasses
            val classLoader = DexClassLoader(srcPath, optimizedDirectory, null, application.classLoader)

            // 先按微信 APK 的真实渠道号 cid 识别版本（0=国内版，1=Play 版），
            // 再决定写入哪套类名配置；不再让 Play 版继续按国内版规则扫描出错误/空的类名。
            val cid = WechatCidReader.readCid(srcPath, classLoader)
            val variant = when (WechatVariantDetector.variantFromCid(cid)) {
                WechatVariant.UNKNOWN -> WechatVariantDetector.detectByClassLoader(classLoader)
                else -> WechatVariantDetector.variantFromCid(cid)
            }
            AppSaveInfo.setCidInfo(cid)
            AppSaveInfo.setPlayVersionInfo(variant == WechatVariant.PLAY)
            messageCallback(ConfigMessage(
                Type.Normal,
                "识别微信版本：cid=$cid，variant=$variant"
            ))

            val message = String.format(
                Locale.getDefault(),
                application.getString(R.string.config_step3_text1),
                srcPath, apkFile.apkMeta.versionName, apkFile.apkMeta.versionCode.toString()
            )
            messageCallback(ConfigMessage(Type.Normal, message))

            val randomChangeClassesNumber = 1000
            var currentCursor = 1

            dexClasses
                .map {
                    it.classType
                        .substring(1, it.classType.length - 1)
                        .replace("/", ".")
                }.forEachIndexed { index, className ->
                    try {
                        val clazz = classLoader.loadClass(className)
                        classes.add(clazz)
                    } catch (e: Throwable) {
                        e.printStackTrace()
                        messageCallback(ConfigMessage(Type.Normal, "解析类时出现错误，类名$className"))
                    }

                    if (index == currentCursor) {
                        currentCursor += Random.nextInt(randomChangeClassesNumber)

                        val message = String.format(
                            Locale.getDefault(), application.getString(R.string.config_step3_text6), index + 1, classes.size
                        )
                        messageCallback(ConfigMessage(Type.Top, message))
                    }
                }

            if (variant == WechatVariant.PLAY) {
                val playConfig = PlayClassConfig.build(classLoader)
                wechatClasses.conversationWithCacheAdapter = playConfig["conversationWithCacheAdapter"]
                wechatClasses.conversationLongClickListener = playConfig["conversationLongClickListener"]
                wechatClasses.conversationClickListener = playConfig["conversationClickListener"]
                wechatClasses.conversationMenuItemSelectedListener = playConfig["conversationMenuItemSelectedListener"]
                wechatClasses.conversationStickyHeaderHandler = playConfig["conversationStickyHeaderHandler"]
                wechatClasses.conversationAvatar = playConfig["conversationAvatar"]
                messageCallback(ConfigMessage(Type.Normal, "Play 版配置：$playConfig"))
            } else {
                wechatClasses.conversationWithCacheAdapter = parseClassOrEmpty {
                    WXClassParser.Adapter.getConversationWithCacheAdapter(classes)
                }
                wechatClasses.conversationLongClickListener = parseClassOrEmpty {
                    WXClassParser.Adapter.getConversationLongClickListener(classes)
                }
                wechatClasses.conversationClickListener = parseClassOrEmpty {
                    WXClassParser.Adapter.getConversationClickListener(classes)
                }
                wechatClasses.conversationMenuItemSelectedListener = parseClassOrEmpty {
                    WXClassParser.Adapter.getConversationMenuItemSelectedListener(classes)
                }
                wechatClasses.conversationStickyHeaderHandler = parseClassOrEmpty {
                    WXClassParser.Adapter.getConversationStickyHeaderHandler(classes)
                }
                wechatClasses.conversationAvatar = parseClassOrEmpty {
                    WXClassParser.Adapter.getConversationAvatar(classes)
                }
            }

//            toMap(wechatClasses).forEach { entry ->
//                val key = entry.key
//                val value = entry.value.toString()
//                messageCallback(ConfigMessage(Type.Normal, "配置-> $key, 位置-> $value"))
//            }

            messageCallback(ConfigMessage(Type.Normal, "成功"))
            return Result.success(wechatClasses)
        } catch (e: Throwable) {
            messageCallback(ConfigMessage(Type.Normal, e.stackTrace.joinToString("\n") { it.toString() }))
            e.printStackTrace()
            return Result.failure(e)
        }
    }

    /**
     * 新版微信（8.0.5x MvvmList 架构）已没有旧版那些类，找不到时返回空字符串跳过，不再抛异常。
     */
    private fun parseClassOrEmpty(lookup: () -> Class<*>?): String {
        val element = try {
            lookup()
        } catch (t: Throwable) {
            null
        } ?: return ""
        return parseAnnotatedElementToName(element)
    }

    @Throws(Exception::class)
    private fun parseAnnotatedElementToName(element: AnnotatedElement?): String {
        return if (element == null) throw ClassNotFoundException()
        else {
            when (element) {
                is Method -> element.name
                is Class<*> -> element.name
                else -> ""
            }
        }
    }
}