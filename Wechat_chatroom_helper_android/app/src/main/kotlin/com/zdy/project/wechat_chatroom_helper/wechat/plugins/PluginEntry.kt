package     com.zdy.project.wechat_chatroom_helper.wechat.plugins

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import com.zdy.project.wechat_chatroom_helper.BuildConfig
import com.zdy.project.wechat_chatroom_helper.io.AppSaveInfo
import com.zdy.project.wechat_chatroom_helper.io.WechatJsonUtils
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.classparser.WXObject
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.hook.adapter.MainAdapter
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.hook.adapter.MainAdapterLongClick
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.hook.main.MainLauncherUI
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.hook.message.MessageHandler
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.hook.newversion.ChatRoomActivityHook
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.hook.newversion.VirtualConversationHook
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

        /** 新版微信里模块真正依赖的关键类，能加载到这些类才算 classLoader 可用 */
        private val KEY_CLASSES = arrayOf(
                "zt5.e",
                "zt5.z",
                "zt5.o0",
                "zt5.n0",
                "zt5.a0",
                "com.tencent.mm.ui.LauncherUI",
                "com.tencent.mm.storage.m4"
        )

        private fun canLoadKeyClasses(classLoader: ClassLoader?): Boolean {
            if (classLoader == null) return false
            return try {
                for (name in KEY_CLASSES) {
                    classLoader.loadClass(name)
                }
                true
            } catch (t: Throwable) {
                false
            }
        }
    }

    override fun handleLoadPackage(param: XC_LoadPackage.LoadPackageParam) {

        if (param.packageName != "com.tencent.mm") return
        /**
         * 验证微信数据环境
         */
        val processName = try {
            param.processName
        } catch (t: Throwable) {
            ""
        }
        val loadClassLoader = param.classLoader
        loadPackageClassLoader = loadClassLoader
        HookTrace.log("handleLoadPackage process=$processName classLoader=$loadClassLoader " +
                "canLoadKeyClasses=${canLoadKeyClasses(loadClassLoader)}")

        // 路径一（原逻辑）：Tinker 会把 Application 的 classLoader 换成打完补丁的 loader，
        // 所以在 TinkerApplication.attachBaseContext 之后拿 application.classLoader 再注册 hook
        var tinkerHooked = false
        try {
            findHookTinkerClassLoader(loadClassLoader)
            tinkerHooked = true
            HookTrace.log("hook TinkerApplication.attachBaseContext success")
        } catch (t: Throwable) {
            HookTrace.log("hook TinkerApplication failed: ${HookTrace.describeThrowable(t)}")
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
                        HookTrace.log("Tinker attachBaseContext not fired in 3s, fallback to LoadPackageParam.classLoader")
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
                        HookTrace.log("PluginEntry, TinkerApplication.attachBaseContext, app=${param.thisObject}")
                        try {
                            val application = param.thisObject as Application
                            val tinkerClassLoader = application.classLoader
                            HookTrace.log("PluginEntry, tinkerClassLoader=$tinkerClassLoader " +
                                    "canLoadKeyClasses=${canLoadKeyClasses(tinkerClassLoader)}")
                            setClassloaderAndExecuteHook(tinkerClassLoader, "Tinker")
                        } catch (t: Throwable) {
                            HookTrace.log("Tinker attachBaseContext hook error: ${HookTrace.describeThrowable(t)}")
                        }
                    }
                })
    }

    private fun tryExecuteWithClassLoader(source: String, classLoader: ClassLoader): Boolean {
        if (executed.get()) return true
        if (!canLoadKeyClasses(classLoader)) {
            HookTrace.log("$source: classLoader 加载不到 zt5.e/LauncherUI 等关键类，跳过。loader=$classLoader")
            return false
        }
        setClassloaderAndExecuteHook(classLoader, source)
        return executed.get()
    }


    private fun setClassloaderAndExecuteHook(classLoader: ClassLoader, source: String) {
        if (!executed.compareAndSet(false, true)) return
        var target = classLoader
        if (!canLoadKeyClasses(classLoader)) {
            val backup = loadPackageClassLoader
            if (canLoadKeyClasses(backup)) {
                HookTrace.log("$source classLoader 不可用，回退到 LoadPackageParam.classLoader")
                target = backup!!
            }
        }
        HookTrace.log("PluginEntry, setClassloaderAndExecuteHook source=$source loader=$target " +
                "canLoadKeyClasses=${canLoadKeyClasses(target)}")
        RuntimeInfo.classloader = target
        // 配置文件缺失、为空或者格式不对都不能影响后续 hook 注册
        try {
            getConfigInfo()
        } catch (t: Throwable) {
            HookTrace.log("PluginEntry, getConfigInfo failed: ${HookTrace.describeThrowable(t)}")
            t.printStackTrace()
        }
        hookList()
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
    private fun hookList() {
        // 先装未捕获异常记录器，让微信崩溃时能把堆栈写进 hook.log
        HookTrace.installCrashLogger()
        executeHookSafely("VirtualConversationHook") { VirtualConversationHook.executeHook() }
        executeHookSafely("ChatRoomActivityHook") { ChatRoomActivityHook.executeHook() }
        executeHookSafely("MessageHandler") { MessageHandler.executeHook() }
        executeHookSafely("MainAdapter") { MainAdapter.executeHook() }
        executeHookSafely("MainAdapterLongClick") { MainAdapterLongClick.executeHook() }
        executeHookSafely("MainLauncherUI") { MainLauncherUI.executeHook() }
        HookTrace.installCrashLogger()
        if (BuildConfig.BUILD_TYPE == "debug") {
//                LogRecord.executeHook()
        }
    }

    private inline fun executeHookSafely(name: String, block: () -> Unit) {
        try {
            block()
            HookTrace.log("PluginEntry, $name hook success")
        } catch (t: Throwable) {
            XposedBridge.log("PluginEntry, $name hook failed: $t")
            HookTrace.log("PluginEntry, $name hook failed: ${HookTrace.describeThrowable(t)}")
            t.printStackTrace()
        }
    }

    private fun findHookTinkerClassLoader2(classLoader: ClassLoader) {
        val tinkerClassLoaderClass = classLoader.loadClass("com.tencent.tinker.loader.TinkerClassLoader")
        XposedBridge.hookAllConstructors(tinkerClassLoaderClass,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        HookTrace.log("PluginEntry, `findHookTinkerClassLoader`, constructor = ${param.thisObject}")
                        setClassloaderAndExecuteHook(param.thisObject::class.java.classLoader, "TinkerClassLoader")
                    }
                })
    }
}