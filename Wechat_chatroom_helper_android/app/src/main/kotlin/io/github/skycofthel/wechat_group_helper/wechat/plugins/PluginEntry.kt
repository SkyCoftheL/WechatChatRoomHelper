package     io.github.skycofthel.wechat_group_helper.wechat.plugins

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import io.github.skycofthel.wechat_group_helper.BuildConfig
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.io.WechatJsonUtils
import io.github.skycofthel.wechat_group_helper.wechat.plugins.classparser.WXObject
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.adapter.MainAdapter
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.adapter.MainAdapterLongClick
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.main.MainLauncherUI
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.message.MessageHandler
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.newversion.ChatRoomActivityHook
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.newversion.VirtualConversationHook
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.play.PlayChatRoomActivityHook
import io.github.skycofthel.wechat_group_helper.wechat.plugins.hook.play.PlayVirtualConversationHook
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Created by Mr.Zdy on 2018/3/31.
 */

@SuppressLint("StaticFieldLeak")
class PluginEntry : IXposedHookLoadPackage {

    companion object {
        /** 只执行一次 hook 注册（Tinker 流程和兜底流程可能都会走到） */
        private val executed = AtomicBoolean(false)

        /** LSPosed 传进来的 classLoader，作为兜底用 */
        @Volatile
        private var loadPackageClassLoader: ClassLoader? = null

        /** 国内版微信里模块真正依赖的关键类 */
        private val CN_KEY_CLASSES = arrayOf(
                "zt5.e",
                "zt5.z",
                "zt5.o0",
                "zt5.n0",
                "zt5.a0",
                "com.tencent.mm.ui.LauncherUI",
                "com.tencent.mm.storage.m4"
        )

        /** Play 版微信里模块真正依赖的关键类 */
        private val PLAY_KEY_CLASSES = arrayOf(
                "iq5.e",
                "iq5.a1",
                "iq5.a0",
                "lh5.a1",
                "com.tencent.mm.storage.l4",
                "oq5.v",
                "com.tencent.mm.ui.LauncherUI"
        )

        private fun canLoadKeyClasses(classLoader: ClassLoader?, variant: WechatVariant): Boolean {
            if (classLoader == null) return false
            if (variant == WechatVariant.UNKNOWN) return false
            val names = if (variant == WechatVariant.PLAY) PLAY_KEY_CLASSES else CN_KEY_CLASSES
            return try {
                for (name in names) {
                    classLoader.loadClass(name)
                }
                if (variant == WechatVariant.CN) {
                    WechatVariantDetector.canLoadCn(classLoader)
                } else {
                    WechatVariantDetector.canLoadPlay(classLoader)
                }
            } catch (t: Throwable) {
                false
            }
        }

        private fun readCidFromConfig(): Int {
            return try {
                WechatJsonUtils.init(null)
                AppSaveInfo.getCidInfo()
            } catch (t: Throwable) {
                HookTrace.error("PluginEntry readCidFromConfig error: ${HookTrace.describeThrowable(t)}")
                -1
            }
        }
    }

    override fun handleLoadPackage(param: XC_LoadPackage.LoadPackageParam) {

        if (param.packageName != "com.tencent.mm") return

        val processName = try {
            param.processName
        } catch (t: Throwable) {
            ""
        }
        // 群助手只涉及主界面进程，appbrand/tools/push 等子进程不再加载 Hook。
        // 某些 ROM 上 processName 可能取不到，空值按主进程继续，避免误跳过。
        if (processName.isNotEmpty() && processName != param.packageName) return

        /**
         * 验证微信数据环境
         */
        val loadClassLoader = param.classLoader
        loadPackageClassLoader = loadClassLoader
        val configCid = readCidFromConfig()
        val detectedVariant = WechatVariantDetector.detectByClassLoader(loadClassLoader)
        HookTrace.debug {
            "handleLoadPackage process=$processName classLoader=$loadClassLoader " +
                    "configCid=$configCid detectedVariant=$detectedVariant"
        }

        // 路径一（原逻辑）：Tinker 会把 Application 的 classLoader 换成打完补丁的 loader，
        // 所以在 TinkerApplication.attachBaseContext 之后拿 application.classLoader 再注册 hook
        var tinkerHooked = false
        try {
            findHookTinkerClassLoader(loadClassLoader)
            tinkerHooked = true
            HookTrace.debug { "hook TinkerApplication.attachBaseContext success" }
        } catch (t: Throwable) {
            HookTrace.error("hook TinkerApplication failed: ${HookTrace.describeThrowable(t)}")
        }

        if (!tinkerHooked) {
            // 路径二：没有 Tinker（或者 hook 失败）时，直接用 LSPosed 给的 classLoader
            tryExecuteWithClassLoader("LoadPackageParam.classLoader", loadClassLoader)
        } else {
            // 兜底：万一 Tinker 的 attachBaseContext 回调没有来，3 秒后直接用 LSPosed 的 classLoader 注册
            Thread {
                try {
                    Thread.sleep(3000)
                    if (!executed.get()) {
                        HookTrace.debug { "Tinker attachBaseContext not fired in 3s, fallback to LoadPackageParam.classLoader" }
                        tryExecuteWithClassLoader("fallback.LoadPackageParam.classLoader", loadClassLoader)
                    }
                } catch (_: Throwable) {
                }
            }.start()
        }
    }

    private fun findHookTinkerClassLoader(classLoader: ClassLoader) {
        val tinkerApplicationClass = classLoader.loadClass("com.tencent.tinker.loader.app.TinkerApplication")
        XposedHelpers.findAndHookMethod(tinkerApplicationClass, "attachBaseContext", Context::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        HookTrace.debug { "PluginEntry, TinkerApplication.attachBaseContext, app=${param.thisObject}" }
                        try {
                            val application = param.thisObject as Application
                            val tinkerClassLoader = application.classLoader
                            val tinkerCid = readCidFromConfig()
                            val tinkerVariant = WechatVariantDetector.resolve(tinkerClassLoader, tinkerCid)
                            HookTrace.debug {
                                "PluginEntry, tinkerClassLoader=$tinkerClassLoader " +
                                        "cid=$tinkerCid variant=$tinkerVariant " +
                                        "canLoadKeyClasses=${canLoadKeyClasses(tinkerClassLoader, tinkerVariant)}"
                            }
                            setClassloaderAndExecuteHook(tinkerClassLoader, "Tinker")
                        } catch (t: Throwable) {
                            HookTrace.error("Tinker attachBaseContext hook error: ${HookTrace.describeThrowable(t)}")
                        }
                    }
                })
    }

    private fun tryExecuteWithClassLoader(source: String, classLoader: ClassLoader): Boolean {
        if (executed.get()) return true
        setClassloaderAndExecuteHook(classLoader, source)
        return executed.get()
    }

    private fun setClassloaderAndExecuteHook(classLoader: ClassLoader, source: String) {
        if (executed.get()) return
        val cid = readCidFromConfig()
        var target = classLoader
        var variant = WechatVariantDetector.resolve(target, cid)
        var canLoad = canLoadKeyClasses(target, variant)

        if (!canLoad) {
            val backup = loadPackageClassLoader
            if (backup != null && backup !== target) {
                val backupVariant = WechatVariantDetector.resolve(backup, cid)
                if (backupVariant != WechatVariant.UNKNOWN && canLoadKeyClasses(backup, backupVariant)) {
                    HookTrace.debug { "$source classLoader 不可用，回退到 LoadPackageParam.classLoader variant=$backupVariant" }
                    target = backup
                    variant = backupVariant
                    canLoad = true
                }
            }
        }

        if (variant == WechatVariant.UNKNOWN || !canLoad) {
            HookTrace.error("PluginEntry, setClassloaderAndExecuteHook skip source=$source " +
                    "cid=$cid variant=$variant loader=$target " +
                    "cn=${WechatVariantDetector.canLoadCn(target)} play=${WechatVariantDetector.canLoadPlay(target)}")
            return
        }
        if (!executed.compareAndSet(false, true)) return

        HookTrace.debug {
            "PluginEntry, setClassloaderAndExecuteHook source=$source loader=$target " +
                    "cid=$cid variant=$variant"
        }
        RuntimeInfo.classloader = target
        RuntimeInfo.variant = variant
        // 配置文件缺失、为空或者格式不对都不能影响后续 hook 注册
        try {
            getConfigInfo()
        } catch (t: Throwable) {
            HookTrace.error("PluginEntry, getConfigInfo failed: ${HookTrace.describeThrowable(t)}")
            t.printStackTrace()
        }
        hookList(variant)
    }

    /**
     * 初始化配置项和数据
     */
    private fun getConfigInfo() {
        WechatJsonUtils.init(null)
        val configJson = AppSaveInfo.getConfigJson()

        WXObject.Adapter.C.ConversationWithCacheAdapter = optString(configJson, "conversationWithCacheAdapter")
        WXObject.Adapter.C.ConversationAvatar = optString(configJson, "conversationAvatar")
        WXObject.Adapter.C.ConversationClickListener = optString(configJson, "conversationClickListener")
        WXObject.Adapter.C.ConversationLongClickListener = optString(configJson, "conversationLongClickListener")
        WXObject.Adapter.C.ConversationMenuItemSelectedListener = optString(configJson, "conversationMenuItemSelectedListener")
        WXObject.Adapter.C.ConversationStickyHeaderHandler = optString(configJson, "conversationStickyHeaderHandler")
//        WXObject.Tool.C.Logcat = configJson.get("logcat").asString
    }

    /**
     * 安全读取配置项：键不存在、值为 null 或类型不是字符串时统一返回空字符串
     */
    private fun optString(configJson: com.google.gson.JsonObject, key: String): String {
        return try {
            val element = configJson.get(key)
            if (element == null || element.isJsonNull) "" else element.asString
        } catch (t: Throwable) {
            ""
        }
    }

    /**
     * 注入Hook
     * 每个 hook 单独 try/catch：新版微信里旧版本的类名/方法名可能已经变了，
     * 旧 hook 注册失败不能影响新版的虚拟会话归拢（以及主界面容器注入）注册。
     */
    private fun hookList(variant: WechatVariant) {
        // 先装未捕获异常记录器，让微信崩溃时能把堆栈写进 hook.log
        HookTrace.installCrashLogger()
        when (variant) {
            WechatVariant.CN -> {
                executeHookSafely("VirtualConversationHook") { VirtualConversationHook.executeHook() }
                executeHookSafely("ChatRoomActivityHook") { ChatRoomActivityHook.executeHook() }
                executeHookSafely("MessageHandler") { MessageHandler.executeHook() }
                executeHookSafely("MainAdapter") { MainAdapter.executeHook() }
                executeHookSafely("MainAdapterLongClick") { MainAdapterLongClick.executeHook() }
                executeHookSafely("MainLauncherUI") { MainLauncherUI.executeHook() }
            }
            WechatVariant.PLAY -> {
                // Play 版使用独立双策略，不注册任何依赖国内版 zt5/o61 类名的旧 Hook，
                // 避免 ConversationReflectFunction 等静态初始化在 Play 进程里崩溃。
                executeHookSafely("PlayVirtualConversationHook") { PlayVirtualConversationHook.executeHook() }
                executeHookSafely("PlayChatRoomActivityHook") { PlayChatRoomActivityHook.executeHook() }
            }
            WechatVariant.UNKNOWN -> {
                HookTrace.error("PluginEntry, hookList skipped: variant UNKNOWN")
            }
        }
        HookTrace.installCrashLogger()
        if (BuildConfig.BUILD_TYPE == "debug") {
//                LogRecord.executeHook()
        }
    }

    private inline fun executeHookSafely(name: String, block: () -> Unit) {
        try {
            block()
            HookTrace.debug { "PluginEntry, $name hook success" }
        } catch (t: Throwable) {
            XposedBridge.log("PluginEntry, $name hook failed: $t")
            HookTrace.error("PluginEntry, $name hook failed: ${HookTrace.describeThrowable(t)}")
            t.printStackTrace()
        }
    }

    private fun findHookTinkerClassLoader2(classLoader: ClassLoader) {
        val tinkerClassLoaderClass = classLoader.loadClass("com.tencent.tinker.loader.TinkerClassLoader")
        XposedBridge.hookAllConstructors(tinkerClassLoaderClass,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        HookTrace.debug { "PluginEntry, `findHookTinkerClassLoader`, constructor = ${param.thisObject}" }
                        setClassloaderAndExecuteHook(param.thisObject::class.java.classLoader, "TinkerClassLoader")
                    }
                })
    }
}