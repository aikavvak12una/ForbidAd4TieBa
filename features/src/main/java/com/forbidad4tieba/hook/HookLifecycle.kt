package com.forbidad4tieba.hook

interface HookLifecycle {
    fun onModuleLoaded(processName: String)
    fun onPackageReady(packageName: String, classLoader: ClassLoader)
}

fun createHookLifecycle(detach: () -> Unit): HookLifecycle = FeatureLifecycle(detach)
