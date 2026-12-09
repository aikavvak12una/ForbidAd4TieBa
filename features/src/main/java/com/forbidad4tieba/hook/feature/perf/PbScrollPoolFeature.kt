package com.forbidad4tieba.hook.feature.perf

import android.view.ViewGroup
import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.contract.PbFloorPoolApi
import com.forbidad4tieba.hook.symbol.contract.PbScrollPoolContract
import com.forbidad4tieba.hook.symbol.contract.PbScrollPoolTargets
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import io.github.libxposed.api.XposedInterface
import java.util.WeakHashMap

internal val PbScrollPoolFeature = FeatureDefinition.observed(
    id = "PbScrollPoolHook",
    phase = FeaturePhase.SYMBOL,
    process = FeatureProcess.MAIN,
    enabled = { settings ->
        settings.isPbScrollPoolOptimized && available(HookFeatureKey.OPTIMIZE_PB_SCROLL_POOL)
    },
    deferAfterLaunch = true,
) { cl, _ ->
    val targets = PbScrollPoolContract.resolve(cl, symbols) ?: return@observed
    val api = XposedCompat.module ?: return@observed
    PbScrollPoolHook.install(api, targets) { ConfigManager.snapshot().isPbScrollPoolOptimized }
}

internal object PbScrollPoolHook {
    private const val OWNER = "PbScrollPoolHook"

    internal val FLOOR_POOL_CAPS: List<Pair<String, Int>> = listOf(
        "floor_user" to 20,
        "floor_content" to 20,
        "floor_info" to 20,
        "comment_floor_sub" to 16,
        "floor_sub" to 28,
        "floor_sub_more" to 16,
    )

    fun install(api: XposedInterface, targets: PbScrollPoolTargets, enabled: () -> Boolean) {
        if (!enabled() || !targets.hasAnyTarget) return
        var installed = 0

        targets.tbListTextViewSetText?.let { setText ->
            try {
                RuntimeHooks.builder(api, setText, OWNER, "tbListTextPoolNullFix").intercept { chain ->
                    if (enabled() && chain.args.getOrNull(0) == null) {
                        chain.proceed(arrayOf("", chain.args.getOrNull(1)))
                    } else {
                        chain.proceed()
                    }
                }
                installed++
            } catch (t: Throwable) {
                XposedCompat.logW("[$OWNER] tbListTextPoolNullFix hook failed: ${t.message}")
            }
        }

        targets.floorPool?.let { floorPool ->
            if (installFloorPoolCaps(api, floorPool, enabled)) installed++
        }

        if (installed > 0) {
            XposedCompat.log("[$OWNER] hooks INSTALLED: count=$installed")
        }
    }

    private fun installFloorPoolCaps(
        api: XposedInterface,
        floorPool: PbFloorPoolApi,
        enabled: () -> Boolean,
    ): Boolean {
        val appliedCaps = WeakHashMap<Any, Int>()
        return try {
            RuntimeHooks.builder(api, floorPool.commentFloorCtor, OWNER, "floorRecycledPoolCaps").intercept { chain ->
                val result = chain.proceed()
                if (enabled()) {
                    applyFloorPoolCaps(chain.thisObject, floorPool, appliedCaps)
                }
                result
            }
            true
        } catch (t: Throwable) {
            XposedCompat.logW("[$OWNER] floorRecycledPoolCaps hook failed: ${t.message}")
            false
        }
    }

    internal fun applyFloorPoolCaps(
        receiver: Any?,
        floorPool: PbFloorPoolApi,
        appliedCaps: MutableMap<Any, Int>,
    ): Int {
        val container = receiver as? ViewGroup ?: return 0
        if (container.childCount <= 0) return 0
        val child = container.getChildAt(0) ?: return 0
        if (!floorPool.recyclerViewClass.isInstance(child)) return 0
        var appliedCount = 0
        try {
            val pool = floorPool.getRecycledViewPool.invoke(child) ?: return 0
            synchronized(appliedCaps) {
                var mask = appliedCaps[pool] ?: 0
                if (mask == (1 shl FLOOR_POOL_CAPS.size) - 1) return 0
                val adapter = floorPool.getAdapter.invoke(child) ?: return 0
                if (!floorPool.templateAdapterClass.isInstance(adapter)) return 0
                for (index in FLOOR_POOL_CAPS.indices) {
                    val bit = 1 shl index
                    if (mask and bit != 0) continue
                    val (name, cap) = FLOOR_POOL_CAPS[index]
                    val viewType = floorPool.resolveViewType.invoke(adapter, name) as? Int ?: continue
                    if (viewType < 0) continue
                    floorPool.setMaxRecycledViews.invoke(pool, viewType, cap)
                    mask = mask or bit
                    appliedCaps[pool] = mask
                    appliedCount++
                }
            }
            if (appliedCount > 0) {
                XposedCompat.logD("[$OWNER] raised floor RecycledViewPool caps: types=$appliedCount")
            }
        } catch (t: Throwable) {
            XposedCompat.logW("[$OWNER] floor pool cap update failed: ${t.message}")
        }
        return appliedCount
    }
}
