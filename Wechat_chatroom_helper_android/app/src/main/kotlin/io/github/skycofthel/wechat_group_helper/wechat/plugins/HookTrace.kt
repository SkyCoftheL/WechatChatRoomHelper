package io.github.skycofthel.wechat_group_helper.wechat.plugins

import android.os.Environment
import android.util.Log
import io.github.skycofthel.wechat_group_helper.BuildConfig
import de.robv.android.xposed.XposedBridge
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 模块在微信进程里的运行日志。
 *
 * 1. 打到 LSPosed 日志（XposedBridge.log，标签 WCRH）；
 * 2. 同时尽量追加到手机存储里的文本文件，方便直接用文件管理器 / MT 管理器查看：
 *    /storage/emulated/0/Documents/WechatChatroomHelper/hook.log
 *    /storage/emulated/0/Android/data/com.tencent.mm/files/wcrh_hook.log
 */
object HookTrace {

    private const val TAG = "WCRH"
    private const val MAX_LOG_SIZE = 256 * 1024L

    /**
     * release 构建只记录 Hook 失败/运行异常和崩溃日志；debug 构建保留完整日志。
     * 热路径上的普通日志统一走 debug { ... }，release 下连字符串都不会拼接。
     */
    @JvmField
    val isDebug: Boolean = BuildConfig.BUILD_TYPE == "debug"

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var fileResolved = false

    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    inline fun debug(message: () -> String) {
        if (!isDebug) return
        log(message())
    }

    /** 普通运行日志：仅 debug 构建输出。 */
    fun log(message: String) {
        if (!isDebug) return
        emit(message)
    }

    /** 异常/失败日志：release 与 debug 构建都输出。 */
    fun error(message: String) {
        emit(message)
    }

    private fun emit(message: String) {
        val line = "$TAG: $message"
        try {
            XposedBridge.log(line)
        } catch (_: Throwable) {
        }
        writeToFile(line)
    }

    private fun resolveLogFile(): File? {
        if (fileResolved) return logFile
        synchronized(this) {
            if (fileResolved) return logFile
            fileResolved = true
            val sdcard = try {
                Environment.getExternalStorageDirectory()?.absolutePath ?: ""
            } catch (t: Throwable) {
                ""
            }
            val candidates = listOf(
                    "$sdcard/Documents/WechatChatroomHelper/hook.log",
                    "$sdcard/Android/data/com.tencent.mm/files/wcrh_hook.log"
            )
            for (path in candidates) {
                try {
                    val file = File(path)
                    file.parentFile?.mkdirs()
                    if (!file.exists()) file.createNewFile()
                    if (file.canWrite()) {
                        logFile = file
                        break
                    }
                } catch (_: Throwable) {
                }
            }
            return logFile
        }
    }

    @Synchronized
    private fun writeToFile(line: String) {
        try {
            val file = resolveLogFile() ?: return
            if (file.length() > MAX_LOG_SIZE) {
                file.writeText("")
            }
            val time = try {
                timeFormat.format(Date())
            } catch (t: Throwable) {
                ""
            }
            file.appendText("$time $line\n")
        } catch (_: Throwable) {
        }
    }

    fun describeThrowable(t: Throwable): String {
        return try {
            val sb = StringBuilder(t.javaClass.name)
            if (t.message != null) sb.append(": ").append(t.message)
            val stack = t.stackTrace
            if (stack.isNotEmpty()) sb.append(" @ ").append(stack[0].toString())
            sb.toString()
        } catch (_: Throwable) {
            t.toString()
        }
    }

    /**
     * 安装未捕获异常记录器：微信进程崩溃时把完整堆栈写进 hook.log。
     * 已经装过就跳过；微信之后如果又换了自己的 handler，可以在关键时机再调用一次。
     */
    fun installCrashLogger() {
        try {
            val current = Thread.getDefaultUncaughtExceptionHandler()
            if (current is CrashUncaughtHandler) return
            Thread.setDefaultUncaughtExceptionHandler(CrashUncaughtHandler(current))
        } catch (_: Throwable) {
        }
    }

    private class CrashUncaughtHandler(
            private val previous: Thread.UncaughtExceptionHandler?
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            try {
                val stack = Log.getStackTraceString(e)
                HookTrace.error("CRASH uncaught thread=${t.name}:\n$stack")
            } catch (_: Throwable) {
            }
            try {
                if (previous != null) {
                    previous.uncaughtException(t, e)
                } else {
                    android.os.Process.killProcess(android.os.Process.myPid())
                }
            } catch (_: Throwable) {
            }
        }
    }
}