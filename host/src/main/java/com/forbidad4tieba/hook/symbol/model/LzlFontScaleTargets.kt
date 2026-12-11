package com.forbidad4tieba.hook.symbol.model

import java.lang.reflect.Constructor
import java.lang.reflect.Method

class LzlFontScaleTargets(
    val sharedConfigGetters: List<Method>,
    val lzlConfigGetters: List<Method>,
    val lzlContextMethods: List<Method>,
    val lzlViewConstructors: List<Constructor<*>>,
    val subPbItemHolderConstructor: Constructor<*>?,
    val richTextViewClass: Class<*>,
) {
    init {
        require(sharedConfigGetters.isNotEmpty()) { "Missing shared TbConfig getters" }
        require(lzlConfigGetters.isNotEmpty()) { "Missing LZL TbConfig getters" }
        require(lzlContextMethods.isNotEmpty()) { "Missing LZL context methods" }
        require(lzlViewConstructors.isNotEmpty()) { "Missing LZL view constructors" }
    }
}
