package com.forbidad4tieba.hook.feature.ad

import java.util.RandomAccess

/** Retains the input when unchanged and traverses sequential lists in linear time. */
internal inline fun <T> filterBlockedItems(list: List<T>, blocked: (Int, T) -> Boolean): List<T> {
    val size = list.size
    var output: ArrayList<T>? = null
    // Select once: ordinary host lists keep their original loop without a strategy branch per item.
    if (list is RandomAccess) {
        for (index in 0 until size) {
            val item = list[index]
            if (blocked(index, item)) {
                if (output == null) {
                    output = ArrayList<T>(size - 1).also { prefix ->
                        for (previous in 0 until index) prefix.add(list[previous])
                    }
                }
            } else {
                output?.add(item)
            }
        }
        return output ?: list
    }
    var index = 0
    for (item in list) {
        if (blocked(index, item)) {
            if (output == null) {
                output = ArrayList<T>(size - 1).also { prefix ->
                    val previous = list.iterator()
                    repeat(index) { prefix.add(previous.next()) }
                }
            }
        } else {
            output?.add(item)
        }
        index++
    }
    return output ?: list
}
