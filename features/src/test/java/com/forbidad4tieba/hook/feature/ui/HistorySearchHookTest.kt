package com.forbidad4tieba.hook.feature.ui

import android.app.Activity
import com.forbidad4tieba.hook.core.OwnedHookSet
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.HistorySearchSymbols
import com.forbidad4tieba.hook.testing.FakeHookApi
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test
import sun.misc.Unsafe

class HistorySearchHookTest {
    @Test fun republishingTheSameHistoryObjectRefreshesActiveSearchText() = withPage { page, publish, search ->
        val item = Item("thread", "first author")
        publish(listOf(item))
        search("first author")
        assertEquals(listOf(item), page.adapter.items)
        item.author = "second author"
        publish(listOf(item))
        assertTrue(page.adapter.items.isEmpty())
        search("second author")
        assertEquals(listOf(item), page.adapter.items)
    }

    @Test fun equalHistoryObjectsKeepTheirOwnSearchTextAndRepeatedQueriesReuseIt() = withPage { page, publish, search ->
        val first = Item("thread", "first author")
        val second = Item("thread", "second author")
        publish(listOf(first, second))
        search("first author")
        assertEquals(listOf(first), page.adapter.items)
        search("second author")
        assertEquals(1, page.adapter.items.size)
        assertSame(second, page.adapter.items.single())
        assertEquals(1, first.reads)
        assertEquals(1, second.reads)
    }

    private fun withPage(test: (Page, (List<Item>) -> Unit, (String) -> Unit) -> Unit) {
        val module = XposedCompat::class.java.getDeclaredField("module").apply { isAccessible = true }
        val targets = HistorySearchHook::class.java.getDeclaredField("sRuntimeTargets").apply { isAccessible = true }
        val previousModule = module.get(null)
        val previousTargets = targets.get(null)
        val api = FakeHookApi(allowLog = true)
        val unsafe = Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as Unsafe
        val page = (unsafe.allocateInstance(Page::class.java) as Page).apply { adapter = Adapter(); items = emptyList() }
        val publish = Page::class.java.getMethod("publish", List::class.java)
        val destroy = Page::class.java.getMethod("destroyPage")
        val search = HistorySearchHook::class.java.getDeclaredMethod("applyFilter", Activity::class.java, String::class.java, Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }
        fun invoke(method: java.lang.reflect.Method, args: List<Any?>, proceed: () -> Unit) {
            val chain = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(XposedInterface.Chain::class.java)) { _, call, _ ->
                when (call.name) {
                    "getThisObject" -> page
                    "getArgs" -> args
                    "proceed" -> { proceed(); null }
                    else -> error("Unexpected history call: ${call.name}")
                }
            } as XposedInterface.Chain
            checkNotNull(api.callbacks[method]).intercept(chain)
        }
        try {
            XposedCompat.attachModule(object : XposedModule() {}.apply { attachFramework(api.value) {} })
            val author = Item::class.java.getMethod("getAuthor")
            val empty = Item::class.java.getMethod("empty")
            HistorySearchHook.hook(HistorySearchSymbols(
                Page::class.java, null, null, destroy, publish,
                Page::class.java.getField("adapter"), Adapter::class.java.getMethod("setItems", ArrayList::class.java),
                Page::class.java.getField("items"), Page::class.java.getField("nav"),
                empty, empty, author, empty, empty, empty, empty,
            ))
            test(page, { items -> invoke(publish, listOf(items)) { page.items = items } }, { query -> search.invoke(HistorySearchHook, page, query, false) })
        } finally {
            try {
                if (api.callbacks[destroy] != null) invoke(destroy, emptyList()) {}
                val hooks = RuntimeHooks::class.java.getDeclaredField("hooks").apply { isAccessible = true }.get(null) as OwnedHookSet<*, *>
                assertTrue(hooks.rollback().isEmpty())
            } finally { targets.set(null, previousTargets); module.set(null, previousModule) }
        }
    }

    class Page : Activity() {
        @JvmField var adapter: Adapter = Adapter()
        @JvmField var items: List<Item> = emptyList()
        @JvmField var nav: Any? = null
        fun publish(items: List<Item>) { this.items = items }
        fun destroyPage() = Unit
    }
    class Adapter {
        var items: List<Any> = emptyList()
            private set
        fun setItems(value: ArrayList<Any>) { items = value }
    }
    class Item(private val thread: String, @JvmField var author: String) {
        var reads = 0
        fun getAuthor(): String { reads++; return author }
        fun empty(): String = ""
        override fun equals(other: Any?): Boolean = other is Item && other.thread == thread
        override fun hashCode(): Int = thread.hashCode()
    }
}
