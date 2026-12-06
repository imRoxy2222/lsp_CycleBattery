package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.util.Log
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * 机型策略共用的反射 / Hook 工具。
 *
 * 策略以 200~250ms 的间隔轮询宿主对象，因此这里按「运行时类名 + 成员名」
 * 缓存 [Field] / [Method]，避免每次轮询都重新做一次成员查找（查找是反射里最贵的部分）。
 * 未找到的成员用哨兵值标记，避免反复在不存在的方法上查找。
 */
internal object PolicyReflect {

    /** 标记"该成员不存在"，避免重复查找 */
    private val ABSENT = Any()

    private val fieldCache = ConcurrentHashMap<MemberKey, Any>()
    private val methodCache = ConcurrentHashMap<MemberKey, Any>()

    private data class MemberKey(val className: String, val memberName: String)

    fun readField(target: Any, name: String): Any? {
        val key = MemberKey(target.javaClass.name, name)
        val field = when (val cached = fieldCache[key]) {
            ABSENT -> null
            is Field -> cached
            else -> findField(target.javaClass, name)
                ?.also { fieldCache[key] = it }
                ?: run {
                    fieldCache[key] = ABSENT
                    null
                }
        } ?: return null
        return runCatching { field.get(target) }.getOrNull()
    }

    fun readBoolean(target: Any, name: String): Boolean? = readField(target, name) as? Boolean

    fun invokeBoolean(target: Any, name: String): Boolean? =
        invokeMethod(target, name) as? Boolean

    fun invokeFloat(target: Any, name: String): Float? =
        (invokeMethod(target, name) as? Number)?.toFloat()

    private fun invokeMethod(target: Any, name: String): Any? {
        val key = MemberKey(target.javaClass.name, name)
        val method = when (val cached = methodCache[key]) {
            ABSENT -> null
            is Method -> cached
            else -> runCatching {
                target.javaClass.getMethod(name).apply { isAccessible = true }
            }.getOrNull()
                ?.also { methodCache[key] = it }
                ?: run {
                    methodCache[key] = ABSENT
                    null
                }
        } ?: return null
        return runCatching { method.invoke(target) }.getOrNull()
    }

    /** 优先取声明字段，找不到再回退到 public 字段 */
    private fun findField(cls: Class<*>, name: String): Field? {
        val field = runCatching { cls.getDeclaredField(name) }.getOrNull()
            ?: runCatching { cls.getField(name) }.getOrNull()
            ?: return null
        return field.apply { isAccessible = true }
    }

    /**
     * Hook 目标类的全部构造函数，把每个新实例交给 [onInstance]。
     * 类不存在（非该 ROM / 版本差异）时仅返回 0，不影响宿主。
     */
    fun hookConstructors(
        xposed: XposedInterface,
        hostClassLoader: ClassLoader,
        className: String,
        tag: String,
        onInstance: (Any) -> Unit,
    ): Int {
        val cls = runCatching { Class.forName(className, false, hostClassLoader) }.getOrNull()
        if (cls == null) {
            log(tag, Log.WARN, "class not found, skip: $className")
            return 0
        }

        var hooked = 0
        for (ctor in cls.declaredConstructors) {
            runCatching {
                xposed.hook(ctor)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(object : XposedInterface.Hooker {
                        override fun intercept(chain: XposedInterface.Chain): Any? {
                            val result = chain.proceed()
                            try {
                                chain.getThisObject()?.let(onInstance)
                            } catch (_: Throwable) {
                            }
                            return result
                        }
                    })
            }
                .onSuccess { hooked++ }
                .onFailure { log(tag, Log.WARN, "hook constructor failed: ${ctor.toGenericString()}", it) }
        }
        log(tag, Log.INFO, "hooked $hooked constructor(s) of $className")
        return hooked
    }

    fun log(tag: String, priority: Int, message: String, t: Throwable? = null) {
        try {
            if (t == null) Log.println(priority, tag, message)
            else Log.println(priority, tag, "$message: $t")
        } catch (_: Throwable) {
        }
    }
}
