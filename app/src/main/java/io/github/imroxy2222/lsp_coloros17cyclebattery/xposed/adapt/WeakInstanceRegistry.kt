package io.github.imroxy2222.lsp_coloros17cyclebattery.xposed.adapt

import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/** 按实例身份去重的弱引用集合，并在访问时清理已被回收的实例。 */
internal class WeakInstanceRegistry {

    private val references = CopyOnWriteArrayList<WeakReference<Any>>()

    fun add(instance: Any) {
        if (references.none { it.get() === instance }) {
            references.add(WeakReference(instance))
        }
    }

    /** 返回第一个产生非空结果的实例；遍历时顺带清理已失效的弱引用。 */
    fun <T> firstLive(transform: (Any) -> T?): T? {
        val iterator = references.iterator()
        while (iterator.hasNext()) {
            val reference = iterator.next()
            val instance = reference.get()
            if (instance == null) {
                // CopyOnWriteArrayList 的迭代器是快照，不支持 remove。
                references.remove(reference)
                continue
            }
            transform(instance)?.let { return it }
        }
        return null
    }

    fun anyLive(predicate: (Any) -> Boolean): Boolean =
        firstLive { if (predicate(it)) true else null } == true
}
