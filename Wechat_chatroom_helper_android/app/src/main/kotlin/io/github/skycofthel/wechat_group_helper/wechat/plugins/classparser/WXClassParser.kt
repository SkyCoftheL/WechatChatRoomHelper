package io.github.skycofthel.wechat_group_helper.wechat.plugins.classparser

import android.app.Activity
import android.view.MenuItem
import android.view.View
import android.widget.AdapterView
import android.widget.ImageView
import io.github.skycofthel.wechat_group_helper.Constants
import io.github.skycofthel.wechat_group_helper.LogUtils
import io.github.skycofthel.wechat_group_helper.utils.DeviceUtils
import io.github.skycofthel.wechat_group_helper.helper.MyApplication
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType

object WXClassParser {

    object PlatformTool {

        fun getLogcat(classes: MutableList<Class<*>>): Class<*>? {

            return classes.filter { it.name.contains("${Constants.WECHAT_PACKAGE_NAME}.sdk.platformtools") }
                .filter { it.enclosingClass == null }
                .firstOrNull {
                    try {
                        return@firstOrNull it.getMethod("getLogLevel") != null
                    } catch (e: Throwable) {
                        return@firstOrNull false
                    }
                }
        }
    }

    object Adapter {

        /**
         * 8.0.5x 之后微信会话列表重写为 MvvmList 架构：
         * ListView 分支的适配器（zt5.a1）继承 BaseAdapter 且持有 MvvmList 字段，
         * RecyclerView 分支（eu5.x）继承 RecyclerView.Adapter 且同样持有 MvvmList 字段；
         * 旧版 ConversationWithCacheAdapter 那套类特征已经不存在了。
         */
        private const val MVVM_LIST_CLASS_NAME = "com.tencent.mm.plugin.mvvmlist.MvvmList"

        private fun findNewMvvmConversationAdapter(classes: List<Class<*>>): Class<*>? {
            val listViewAdapter = classes.firstOrNull { clazz ->
                try {
                    android.widget.ListAdapter::class.java.isAssignableFrom(clazz)
                            && clazz.declaredFields.any { it.type.name == MVVM_LIST_CLASS_NAME }
                } catch (t: Throwable) {
                    false
                }
            }
            if (listViewAdapter != null) return listViewAdapter

            return classes.firstOrNull { clazz ->
                try {
                    androidx.recyclerview.widget.RecyclerView.Adapter::class.java.isAssignableFrom(clazz)
                            && clazz.declaredFields.any { it.type.name == MVVM_LIST_CLASS_NAME }
                } catch (t: Throwable) {
                    false
                }
            }
        }

        fun getConversationWithCacheAdapter(classes: MutableList<Class<*>>): Class<*>? {
            val clazz = try {
                classes.filter { it.name.contains("${Constants.WECHAT_PACKAGE_NAME}.ui.conversation") }
                    .filter { it.interfaces.size == 1 }
                    .firstOrNull { clazz ->
                        try {
                            clazz.methods.count { method ->
                                method.parameterTypes.size == 2 && method.parameterTypes[0].name == ImageView::class.java.name
                            } == 2
                        } catch (t: Throwable) {
                            false
                        }
                    }
            } catch (t: Throwable) {
                null
            }
            if (clazz != null) return clazz

            // 新版 MvvmList 架构：按结构特征找会话列表适配器，找不到就返回 null 由调用方跳过
            return findNewMvvmConversationAdapter(classes)
        }


        fun getConversationClickListener(classes: MutableList<Class<*>>): Class<*>? {
            return try {
                classes.filter { it.name.contains("${Constants.WECHAT_PACKAGE_NAME}.ui.conversation") }
                    .filterNot { it.name.contains("$") }
                    .filter {
                        it.methods.any {
                            it.name == "onItemClick" &&
                                    it.parameterTypes.size == 4 &&
                                    it.parameterTypes[0] == AdapterView::class.java &&
                                    it.parameterTypes[1] == View::class.java &&
                                    it.parameterTypes[2] == Int::class.java &&
                                    it.parameterTypes[3] == Long::class.java
                        }
                    }
                    .filter {
                        it.constructors.any { constructor ->
                            constructor.parameterTypes.size == 3 &&
                                    constructor.parameterTypes[2] == Activity::class.java
                        }
                    }
                    .filter { it.interfaces.size == 1 }
                    .firstOrNull { it.enclosingClass == null }
            } catch (t: Throwable) {
                null
            }
        }

        fun getConversationLongClickListener(classes: MutableList<Class<*>>): Class<*>? {
            return try {
                classes.filter { it.name.contains("${Constants.WECHAT_PACKAGE_NAME}.ui.conversation") }
                    .filterNot { it.name.contains("$") }
                    .filter {
                        it.methods.any {
                            it.name == "onItemLongClick" && it.parameterTypes.size == 4 &&
                                    it.parameterTypes[0] == AdapterView::class.java &&
                                    it.parameterTypes[1] == View::class.java &&
                                    it.parameterTypes[2] == Int::class.java &&
                                    it.parameterTypes[3] == Long::class.java
                        }
                    }
                    .firstOrNull { it.constructors.any { it.parameterTypes.size == 4 } }
            } catch (t: Throwable) {
                null
            }
        }

        fun getConversationMenuItemSelectedListener(classes: MutableList<Class<*>>): Class<*>? {
            return try {
                classes.filter { it.name.contains("${Constants.WECHAT_PACKAGE_NAME}.ui.conversation") }
//                    .filter { it.name.split("$").size == 2 }
                    .filter { it.name.split(".").none { it.contains("UI") } }
                    .filter {
                        it.methods.any {
                            it.name == "onMMMenuItemSelected" &&
                                    it.parameterTypes.size == 2 &&
                                    it.parameterTypes[0] == MenuItem::class.java &&
                                    it.parameterTypes[1] == Int::class.java
                        }
                    }
                    .filter { it.declaredFields.size == 1 }
                    .firstOrNull {
                        try {
                            it.declaredConstructors.size == 1 && it.declaredConstructors.any { it.parameterTypes.size == 1 }
                        } catch (t: Throwable) {
                            false
                        }
                    }
            } catch (t: Throwable) {
                null
            }
        }

        /**
         * 这个地方8031改的很离谱，方法所在的类不在com.tencent.mm包内
         *
         * 特征：该类有两个方法的参数是两个 且第一个都是ImageView
         * 有四个参数的方法 第一个参数是ImageView
         */
        fun getConversationAvatar(classes: MutableList<Class<*>>): Class<*>? {
            return try {
                classes
                    .filter { it.simpleName.length < 2 }
                    .filter {
                        try {
                            it.methods.any { method ->
                                val parameterTypes =
                                    method.parameterTypes

                                parameterTypes.size == 2 &&
                                        parameterTypes[0].name == ImageView::class.java.name
                            }
                        } catch (t: Throwable) {
                            false
                        }
                    }
                    .firstOrNull {
                        try {
                            it.methods.any { method ->
                                Modifier.isStatic(method.modifiers) &&
                                        method.parameterTypes.size == 4 &&
                                        method.parameterTypes[0].name == ImageView::class.java.name
                            }
                        } catch (t: Throwable) {
                            false
                        }
                    }
            } catch (t: Throwable) {
                null
            }
        }


        /**
         * 获取置顶的标记方法
         * 这个地方8031改的很离谱，方法所在的类不在com.tencent.mm包内
         */
        fun getConversationStickyHeaderHandler(classes: MutableList<Class<*>>): Class<*>? {
            return try {
                val conversationWithCacheAdapter = getConversationWithCacheAdapter(classes) ?: return null
                val beanClass: Class<*> = conversationWithCacheAdapter.methods
                    .firstOrNull { method ->
                        method.parameterTypes.size == 2
                                && method.parameterTypes[0].name == ImageView::class.java.name
                    }?.parameterTypes?.getOrNull(1) ?: return null

                classes.firstOrNull {
                    try {
                        it.methods.any { method ->
                            method.parameterTypes.size == 3 &&
                                    Modifier.isStatic(method.modifiers) &&
                                    method.parameterTypes[0] == beanClass &&
                                    method.parameterTypes[1] == Int::class.java &&
                                    method.parameterTypes[2] == Long::class.java &&
                                    method.returnType == Long::class.java
                        }
                    } catch (t: Throwable) {
                        false
                    }
                }
            } catch (t: Throwable) {
                null
            }
        }


        /**
         * 下面两个方法开了混淆就失效了，暂时弃用
         */
        fun getConversationItemHighLightSelectorBackGroundInt(classes: MutableList<Class<*>>): Int {
            val backgroundClass = classes
                // .filter { it.name.contains("${Constants.WECHAT_PACKAGE_NAME}.plugin") }
                .first {
                    try {
                        it.fields.any { field ->
                            field.name == "comm_item_highlight_selector" &&
                                    Modifier.isFinal(field.modifiers) &&
                                    Modifier.isStatic(field.modifiers) &&
                                    Modifier.isPublic(field.modifiers) &&
                                    field.type == Int::class.java
                        }
                    } catch (t: Throwable) {
                        t.printStackTrace()
                        false
                    }
                }

            val field = backgroundClass.getField("comm_item_highlight_selector")
            return field.getInt(null)
        }

        fun getConversationItemSelectorBackGroundInt(classes: MutableList<Class<*>>): Int {
            val backgroundClass = classes
                // .filter { it.name.contains("${Constants.WECHAT_PACKAGE_NAME}.plugin") }
                .first {
                    try {
                        it.fields.any { field ->
                            field.name == "comm_list_item_selector" &&
                                    Modifier.isFinal(field.modifiers) &&
                                    Modifier.isStatic(field.modifiers) &&
                                    Modifier.isPublic(field.modifiers) &&
                                    field.type == Int::class.java
                        }
                    } catch (t: Throwable) {
                        t.printStackTrace()
                        false
                    }
                }


            val field =
                if (DeviceUtils.isWechatUpdate7(MyApplication.get()))
                    backgroundClass.getField("white_list_item_selector")
                else backgroundClass.getField("comm_list_item_selector")
            return field.getInt(null)
        }
    }
}