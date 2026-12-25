package com.forbidad4tieba.hook

import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

/** APK entry point. Build identity and platform lifecycle are composed here. */
class MainHook : XposedModule() {
    private val lifecycle by lazy { createHookLifecycle { detach() } }

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        super.onModuleLoaded(param)
        ModuleComposition.initialize(this)
        if (HookProcess.isImageViewerProcess(param.processName)) {
            HookSymbolResolver.prepareNativeRuntime()
        }
        lifecycle.onModuleLoaded(param.processName)
    }

    override fun onPackageReady(param: PackageReadyParam) {
        super.onPackageReady(param)
        lifecycle.onPackageReady(param.packageName, param.classLoader)
    }
}
