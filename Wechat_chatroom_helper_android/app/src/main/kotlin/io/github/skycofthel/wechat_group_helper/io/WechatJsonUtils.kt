package io.github.skycofthel.wechat_group_helper.io

import android.app.Activity
import android.content.Intent
import android.os.Environment
import android.text.TextUtils
import android.util.Log
import com.blankj.utilcode.util.FileIOUtils
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.github.skycofthel.wechat_group_helper.helper.ui.main.MainActivity
import java.io.File


/**
 *
 *此类是 io 底层类，用于存储和读取配置文件，
 *
 * Created by Mr.Zdy on 2017/11/2.
 */
object WechatJsonUtils {

    private val folderPath = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).toString() + "/WechatChatroomHelper"
    val configPath = "$folderPath/config.json"
    val parser = JsonParser()

    /**
     * 这里原来是 lateinit，init() 里任何一步抛异常（比如 Android 13 上没权限创建文件、
     * 文件内容是坏 JSON）都会让 currentJson 一直没初始化，之后所有 getJsonValue/putJsonValue
     * 都会抛 UninitializedPropertyAccessException，进而把 hook 回调整条链路带崩。
     * 现在改成按需加载：没初始化过、或者内容解析失败时都回落成空 JsonObject。
     */
    private var currentJson: JsonObject? = null

    @Synchronized
    private fun json(): JsonObject {
        currentJson?.let { return it }
        val obj = try {
            val res = FileIOUtils.readFile2String(configPath, "UTF-8")
            if (TextUtils.isEmpty(res)) JsonObject() else parser.parse(res).asJsonObject
        } catch (t: Throwable) {
            JsonObject()
        }
        currentJson = obj
        return obj
    }

    fun init(activity: Activity?) {
        try {
            val folder = File(folderPath)
            val config = File(configPath)

            if (!folder.exists())
                folder.mkdirs()

            if (!config.exists()) {
                config.createNewFile()
                config.setWritable(true)
                config.setReadable(true)
                FileIOUtils.writeFileFromString(config, "{}")
            }
        } catch (t: Throwable) {
            Log.w("WechatJsonUtils", "init file error: $t")
        }

        try {
            activity?.sendBroadcast(Intent(MainActivity.FILE_INIT_SUCCESS))
        } catch (t: Throwable) {
            Log.w("WechatJsonUtils", "init broadcast error: $t")
        }

        try {
            getFileString()
        } catch (t: Throwable) {
            Log.w("WechatJsonUtils", "init read error: $t")
            currentJson = JsonObject()
        }
    }

    fun getJsonValue(key: String, defaultValue: String): String {
        return try {
            val obj = json()
            if (obj.has(key)) {
                obj.get(key).asString
            } else {
                obj.addProperty(key, defaultValue)
                defaultValue
            }
        } catch (t: Throwable) {
            defaultValue
        }
    }

    fun getJsonValue(key: String, defaultValue: Boolean): Boolean {
        return try {
            val obj = json()
            if (obj.has(key)) {
                obj.get(key).asBoolean
            } else {
                obj.addProperty(key, defaultValue)
                defaultValue
            }
        } catch (t: Throwable) {
            defaultValue
        }
    }

    fun getJsonValue(key: String, defaultValue: Int): Int {
        return try {
            val obj = json()
            if (obj.has(key)) {
                obj.get(key).asInt
            } else {
                obj.addProperty(key, defaultValue)
                defaultValue
            }
        } catch (t: Throwable) {
            defaultValue
        }
    }

    fun putJsonValue(key: String, value: Boolean) {
        try {
            json().addProperty(key, value)
        } catch (t: Throwable) {
        }
    }

    fun putJsonValue(key: String, value: Int) {
        try {
            json().addProperty(key, value)
        } catch (t: Throwable) {
        }
    }

    fun putJsonValue(key: String, value: String) {
        try {
            json().addProperty(key, value)
        } catch (t: Throwable) {
        }
    }


    private fun getFileString(): String {
        val res = FileIOUtils.readFile2String(configPath, "UTF-8")
        Log.v("WechatJsonUtils", "getFileString = $res")
        if (TextUtils.isEmpty(res)) {
            currentJson = JsonObject()
            return "{}"
        } else {
            currentJson = try {
                parser.parse(res).asJsonObject
            } catch (t: Throwable) {
                JsonObject()
            }
            return res
        }
    }

    fun putFileString() {
        try {
            val obj = json()
            Log.v("WechatJsonUtils", "putFileString = $obj")
            FileIOUtils.writeFileFromString(File(configPath), obj.toString())
            val res = FileIOUtils.readFile2String(configPath, "UTF-8")
            currentJson = if (TextUtils.isEmpty(res)) JsonObject() else try {
                parser.parse(res).asJsonObject
            } catch (t: Throwable) {
                obj
            }
        } catch (t: Throwable) {
            Log.w("WechatJsonUtils", "putFileString error: $t")
        }
    }
}