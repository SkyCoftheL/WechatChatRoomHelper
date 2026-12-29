package io.github.skycofthel.wechat_group_helper.wechat.plugins

import java.io.File
import java.lang.reflect.Modifier
import java.util.zip.ZipFile

/**
 * 微信变体：国内版 / Google Play 版。
 *
 * 配置文件里的 cid 是主标识：0=国内版，1=Play 版。
 * 运行时再用关键类探测做一次校验，避免配置文件复制、微信换装但未重新生成配置时误走错策略。
 */
enum class WechatVariant(val cid: Int) {
    CN(0),
    PLAY(1),
    UNKNOWN(-1)
}

object WechatVariantDetector {

    private val CN_CLASSES = arrayOf(
        "zt5.e",
        "zt5.z",
        "zt5.o0",
        "zt5.n0",
        "zt5.a0",
        "com.tencent.mm.ui.LauncherUI",
        "com.tencent.mm.storage.m4"
    )

    private val PLAY_CLASSES = arrayOf(
        "iq5.e",
        "iq5.a1",
        "iq5.a0",
        "lh5.a1",
        "com.tencent.mm.storage.l4",
        "oq5.v",
        "com.tencent.mm.ui.LauncherUI"
    )

    fun variantFromCid(cid: Int): WechatVariant {
        return when (cid) {
            0 -> WechatVariant.CN
            1 -> WechatVariant.PLAY
            else -> WechatVariant.UNKNOWN
        }
    }

    /**
     * 仅看当前 classLoader 里实际存在的关键类，并检查方法签名，避免 Play APK 里恰好有同名但无关的 zt5.e。
     */
    fun detectByClassLoader(classLoader: ClassLoader?): WechatVariant {
        if (classLoader == null) return WechatVariant.UNKNOWN
        val cn = canLoadCn(classLoader)
        val play = canLoadPlay(classLoader)
        return when {
            cn && !play -> WechatVariant.CN
            play && !cn -> WechatVariant.PLAY
            // 两个关键类集合都存在时，以国内版 zt5.e#g(zt5.n0) 和 Play iq5.e#g(iq5.n0) 的组合判断：
            // 现代 Play 包同时可能包含无关的 zt5 包，因此这里优先 Play。
            play -> WechatVariant.PLAY
            else -> WechatVariant.UNKNOWN
        }
    }

    fun canLoadCn(classLoader: ClassLoader?): Boolean {
        if (classLoader == null) return false
        return try {
            for (name in CN_CLASSES) classLoader.loadClass(name)
            hasMethod(classLoader, "zt5.e", "g", "zt5.n0")
        } catch (_: Throwable) {
            false
        }
    }

    fun canLoadPlay(classLoader: ClassLoader?): Boolean {
        if (classLoader == null) return false
        return try {
            for (name in PLAY_CLASSES) classLoader.loadClass(name)
            hasMethod(classLoader, "iq5.e", "g", "iq5.n0") &&
                    hasMethod(classLoader, "iq5.e", "d", "com.tencent.mm.storage.l4")
        } catch (_: Throwable) {
            false
        }
    }

    private fun hasMethod(classLoader: ClassLoader, className: String, methodName: String, paramTypeName: String): Boolean {
        return try {
            val clazz = classLoader.loadClass(className)
            clazz.declaredMethods.any { method ->
                method.name == methodName &&
                        method.parameterTypes.any { it.name == paramTypeName }
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * cid 为主，关键类探测为校验/兜底。
     * - cid 能读到且与类探测一致：使用 cid 对应策略
     * - cid 能读到但类探测明确是另一个版本：说明配置过期，按实际类探测执行并记录，避免误 Hook
     * - cid 未知：按类探测执行
     */
    fun resolve(classLoader: ClassLoader?, cid: Int): WechatVariant {
        val byCid = variantFromCid(cid)
        val detected = detectByClassLoader(classLoader)
        if (byCid != WechatVariant.UNKNOWN) {
            if (detected == WechatVariant.UNKNOWN || detected == byCid) {
                return byCid
            }
            HookTrace.debug { "WechatVariantDetector: cid=$cid 指向 $byCid，但当前 classLoader 关键类匹配 $detected，按实际类探测执行" }
            return detected
        }
        return detected
    }
}

/**
 * 配置生成阶段读取微信 APK 的 cid。
 *
 * 读取顺序与微信自身 ChannelUtil 保持一致：
 * 1. com.tencent.mm.boot.BuildConfig.CHANNEL_ID_OVERRIDE（不是 -1 时优先）
 * 2. 微信 APK 内 assets/channel.ini 的 CHANNEL 值
 * 3. 如果都没有，尝试读 BuildConfig 里直接叫 CID 的静态常量（兼容后续字段名变化）
 *
 * 注意：不能直接反射 com.tencent.mm.sdk.platformtools.a0#b，因为模块 App 进程里微信类没有初始化，
 * 该字段会一直是默认值 0，无法区分“国内版 0”和“未初始化 0”。
 */
object WechatCidReader {

    const val CID_UNKNOWN = -1

    fun readCid(apkPath: String?, classLoader: ClassLoader?): Int {
        // 1. BuildConfig.CHANNEL_ID_OVERRIDE
        if (classLoader != null) {
            val override = readStaticIntField(classLoader, "com.tencent.mm.boot.BuildConfig", "CHANNEL_ID_OVERRIDE")
            if (override != null && override != -1) {
                return override
            }
        }

        // 2. assets/channel.ini
        val channel = readChannelIni(apkPath)
        if (channel != null) {
            return channel
        }

        // 3. BuildConfig.CID（兼容字段）
        if (classLoader != null) {
            val direct = readStaticIntField(classLoader, "com.tencent.mm.boot.BuildConfig", "CID")
            if (direct != null) {
                return direct
            }
        }

        return CID_UNKNOWN
    }

    private fun readStaticIntField(classLoader: ClassLoader, className: String, fieldName: String): Int? {
        return try {
            val clazz = Class.forName(className, false, classLoader)
            val field = clazz.getDeclaredField(fieldName)
            field.isAccessible = true
            if (!Modifier.isStatic(field.modifiers)) return null
            if (field.type == Int::class.javaPrimitiveType || field.type == Integer::class.java) {
                field.getInt(null)
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun readChannelIni(apkPath: String?): Int? {
        if (apkPath.isNullOrEmpty()) return null
        return try {
            ZipFile(File(apkPath)).use { zip ->
                val entry = zip.getEntry("assets/channel.ini") ?: return null
                val text = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                parseChannel(text)
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun parseChannel(text: String): Int? {
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim().trimStart('\uFEFF')
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            val idx = line.indexOf('=')
            if (idx <= 0) continue
            val key = line.substring(0, idx).trim()
            if (!key.equals("CHANNEL", ignoreCase = true)) continue
            val value = line.substring(idx + 1).trim().trim('"', '\'')
            val number = value.toIntOrNull()
            if (number != null) return number
        }
        return null
    }

    fun classExists(classLoader: ClassLoader?, className: String): Boolean {
        if (classLoader == null) return false
        return try {
            classLoader.loadClass(className)
            true
        } catch (_: Throwable) {
            false
        }
    }
}