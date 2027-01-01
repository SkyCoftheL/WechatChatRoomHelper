package io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.skycofthel.wechat_group_helper.wechat.plugins.RuntimeInfo
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 左右滑动容器公用反射/资源工具；不包含任何版本分支逻辑。 */
internal object SwipeMenuReflectionUtils {

    fun loadClass(name: String): Class<*> {
        return Class.forName(name, false, RuntimeInfo.classloader)
    }

    fun findConstructor(cls: Class<*>, vararg parameterTypes: Class<*>): java.lang.reflect.Constructor<*>? {
        return cls.declaredConstructors.firstOrNull { ctor ->
            ctor.parameterTypes.size == parameterTypes.size &&
                    parameterTypes.indices.all { index ->
                        val expected = parameterTypes[index]
                        expected.isAssignableFrom(ctor.parameterTypes[index]) ||
                                ctor.parameterTypes[index].isAssignableFrom(expected)
                    }
        }?.apply { isAccessible = true }
    }

    fun findMethod(cls: Class<*>, name: String, vararg parameterTypes: Class<*>): Method? {
        return cls.methods.firstOrNull { method ->
            method.name == name &&
                    method.parameterTypes.size == parameterTypes.size &&
                    parameterTypes.indices.all { index ->
                        val expected = parameterTypes[index]
                        expected.isAssignableFrom(method.parameterTypes[index]) ||
                                method.parameterTypes[index].isAssignableFrom(expected)
                    }
        }?.apply { isAccessible = true }
    }

    fun findMethodByArgs(obj: Any, name: String?, vararg args: Any?): Method? {
        return obj.javaClass.methods.firstOrNull { method ->
            if (name != null && method.name != name) return@firstOrNull false
            if (method.parameterCount != args.size) return@firstOrNull false
            args.indices.all { index ->
                val arg = args[index] ?: return@all !method.parameterTypes[index].isPrimitive
                boxedType(method.parameterTypes[index]).isAssignableFrom(arg.javaClass)
            }
        }?.apply { isAccessible = true }
    }

    fun invokeByName(obj: Any, name: String, vararg args: Any?): Any? {
        val method = findMethodByArgs(obj, name, *args)
                ?: throw NoSuchMethodException("${obj.javaClass.name}.$name(${args.joinToString { it?.javaClass?.name ?: "null" }})")
        return method.invoke(obj, *args)
    }

    fun invokeBySignature(obj: Any, name: String?, vararg args: Any?): Any? {
        val method = findMethodByArgs(obj, name, *args)
                ?: throw NoSuchMethodException("${obj.javaClass.name}.$name(${args.joinToString { it?.javaClass?.name ?: "null" }})")
        return method.invoke(obj, *args)
    }

    fun setField(target: Any, name: String, value: Any?) {
        val field = target.javaClass.getDeclaredField(name).apply { isAccessible = true }
        field.set(target, value)
    }

    fun setFieldSilently(target: Any, name: String, value: Any?) {
        try {
            setField(target, name, value)
        } catch (_: Throwable) {
        }
    }

    fun getFieldSilently(target: Any, name: String): Any? {
        return try {
            val field = target.javaClass.getDeclaredField(name).apply { isAccessible = true }
            field.get(target)
        } catch (_: Throwable) {
            null
        }
    }

    fun boxedType(type: Class<*>): Class<*> {
        return when (type) {
            Int::class.javaPrimitiveType -> Int::class.javaObjectType
            Boolean::class.javaPrimitiveType -> Boolean::class.javaObjectType
            Float::class.javaPrimitiveType -> Float::class.javaObjectType
            Long::class.javaPrimitiveType -> Long::class.javaObjectType
            else -> type
        }
    }

    fun resolveId(context: Context, type: String, vararg names: String): Int {
        for (name in names) {
            try {
                val id = context.resources.getIdentifier(name, type, context.packageName)
                if (id != 0) return id
            } catch (_: Throwable) {
            }
        }
        return 0
    }

    fun callOfficialDimenPx(context: Context, className: String, resId: Int): Int? {
        if (resId == 0) return null
        return try {
            val cls = loadClass(className)
            val method = findMethod(cls, "f", Context::class.java, Integer.TYPE)
            (method?.invoke(null, context, resId) as? Number)?.toInt()
        } catch (_: Throwable) {
            null
        }
    }

    fun resolveDimenPx(context: Context, vararg names: String): Int {
        val id = resolveId(context, "dimen", *names)
        if (id != 0) {
            return try {
                context.resources.getDimensionPixelSize(id)
            } catch (_: Throwable) {
                0
            }
        }
        return 0
    }

    fun resolveColor(context: Context, fallback: Int, vararg names: String): Int {
        val id = resolveId(context, "color", *names)
        if (id != 0) {
            return try {
                context.getColor(id)
            } catch (_: Throwable) {
                fallback
            }
        }
        return fallback
    }

    fun resolveString(context: Context, fallback: String, vararg names: String): String {
        val id = resolveId(context, "string", *names)
        if (id != 0) {
            return try {
                context.getString(id)
            } catch (_: Throwable) {
                fallback
            }
        }
        return fallback
    }

    fun loadOfficialDrawable(context: Context, vararg candidates: Pair<String, String>): Drawable? {
        for ((type, name) in candidates) {
            val id = resolveId(context, type, name)
            if (id == 0) continue
            val drawable = loadOfficialDrawableByRes(context, id)
            if (drawable != null) return drawable
        }
        return null
    }

    private fun loadOfficialDrawableByRes(context: Context, resId: Int): Drawable? {
        // 官方 d0/e0 使用 com.tencent.mm.ui.ol.e(Context, int, int) 加载并按主题着色
        try {
            val olClass = loadClass("com.tencent.mm.ui.ol")
            val method = olClass.getDeclaredMethod("e", Context::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            method.isAccessible = true
            val drawable = method.invoke(null, context, resId, -1) as? Drawable
            if (drawable != null) return drawable
        } catch (_: Throwable) {
        }
        return try {
            context.getDrawable(resId)
        } catch (_: Throwable) {
            null
        }
    }

    fun findFirstImageView(view: View): ImageView? {
        if (view is ImageView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                val found = findFirstImageView(child)
                if (found != null) return found
            }
        }
        return null
    }

    fun findFirstTextView(view: View): TextView? {
        if (view is TextView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                val found = findFirstTextView(child)
                if (found != null) return found
            }
        }
        return null
    }
}
