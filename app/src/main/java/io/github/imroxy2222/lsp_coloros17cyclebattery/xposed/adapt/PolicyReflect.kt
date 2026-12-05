package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import android.util.Log
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/**
 * 机型策略共用的反射 / Hook 工具。
 *
 * 机型策略优先以「事件驱动」方式工作：Hook 宿主的状态变更方法，方法执行后立即重算。
 * 只有无法安装事件 Hook 的机型才回退到 200~250ms 轮询。
 *
 * 由于事件回调和兜底轮询都会频繁读取宿主成员，这里按「运行时类名 + 成员名」
 * 缓存 [Field] / [Method]，避免每次读取都重新做一次成员查找（查找是反射里最贵的部分）。
 * 未找到的成员用哨兵值标记，避免反复在不存在的方法上查找。
 */
internal object PolicyReflect {

    /** 标记"该成员不存在"，避免重复查找 */
    private val ABSENT = Any()

    private val fieldCache = ConcurrentHashMap<String, Any>()
    private val methodCache = ConcurrentHashMap<String, Any>()

    fun readField(target: Any, name: String): Any? {
        val key = "${target.javaClass.name}#$name"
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

    fun invokeBoolean(target: Any, name: String): Boolean? =
        invokeMethod(target, name) as? Boolean

    fun invokeFloat(target: Any, name: String): Float? =
        (invokeMethod(target, name) as? Number)?.toFloat()

    /** 反射调用无参方法（任意返回类型），供状态流等通用场景使用 */
    fun invoke(target: Any, name: String): Any? = invokeMethod(target, name)

    private fun invokeMethod(target: Any, name: String): Any? {
        val key = "${target.javaClass.name}#$name"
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

    /** 解析宿主类；类不存在（非该 ROM / 版本差异）时返回 null */
    fun findClass(hostClassLoader: ClassLoader, className: String): Class<*>? =
        runCatching { Class.forName(className, false, hostClassLoader) }.getOrNull()

    /**
     * Hook 目标类（及其父类）中名称匹配的事件方法，方法执行后调用 [onAfter]。
     * 名称匹配支持精确集合与正则两种方式，二者为「或」关系。
     *
     * 遍历父类是为了让厂商子类（如 HyperOS 的 MiuiNotificationPanelViewController）
     * 也能命中 AOSP 父类里声明的展开 / 可见性方法。
     *
     * @return 成功 Hook 的方法数量；类不存在或没有匹配方法时返回 0。
     */
    fun hookMethods(
        xposed: XposedInterface,
        cls: Class<*>,
        names: Set<String> = emptySet(),
        pattern: Regex? = null,
        tag: String,
        onAfter: () -> Unit,
    ): Int {
        if (names.isEmpty() && pattern == null) return 0

        val methods = LinkedHashSet<Method>()
        var current: Class<*>? = cls
        while (current != null && isHostClass(current)) {
            current.declaredMethods.filterTo(methods) { method ->
                !Modifier.isAbstract(method.modifiers) &&
                    !Modifier.isNative(method.modifiers) &&
                    (method.name in names || pattern?.containsMatchIn(method.name) == true)
            }
            current = current.superclass
        }

        var hooked = 0
        for (method in methods) {
            if (hookMethod(xposed, method, tag, onAfter)) hooked++
        }
        log(tag, Log.INFO, "hooked $hooked event method(s) on ${cls.name}")
        return hooked
    }

    /**
     * 只遍历宿主自身的类层级，避免向上走到 `android.view.View` 等框架类后
     * 误 Hook `View#setVisibility` 这类全局高频方法。
     */
    private fun isHostClass(cls: Class<*>): Boolean {
        val name = cls.name
        return name.startsWith("com.android.systemui") ||
            name.startsWith("com.oplus") ||
            name.startsWith("com.miui")
    }

    private fun hookMethod(
        xposed: XposedInterface,
        method: Method,
        tag: String,
        onAfter: () -> Unit,
    ): Boolean = runCatching {
        xposed.hook(method)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(object : XposedInterface.Hooker {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    val result = chain.proceed()
                    try {
                        onAfter()
                    } catch (_: Throwable) {
                    }
                    return result
                }
            })
    }
        .onFailure { log(tag, Log.WARN, "hook method failed: ${method.toGenericString()}", it) }
        .isSuccess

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
