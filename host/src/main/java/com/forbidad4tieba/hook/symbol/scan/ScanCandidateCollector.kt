package com.forbidad4tieba.hook.symbol.scan

/** Owned package scope for targeted DexKit queries. Class spelling never determines eligibility. */
internal object ScanCandidateCollector {
    internal val searchPackages = arrayOf(
        "com.baidu.tieba", "com.baidu.tbadk", "com.baidu.adp.widget.ListView",
        "com.baidu.searchbox.task.view.mainactivity",
    )

    internal fun isCandidateClassName(name: String): Boolean {
        val packageName = name.substringBeforeLast('.', missingDelimiterValue = "")
        if (searchPackages.none { packageName == it || packageName.startsWith("$it.") }) return false
        val simple = name.substringAfterLast('.')
        return simple != "R" && !simple.startsWith("R\$") && simple != "BuildConfig"
    }
}
