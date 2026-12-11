package com.forbidad4tieba.hook.feature.perf

import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.contract.AbTestOptContract
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

internal val AbTestOptFeature = FeatureDefinition.observed(
    id = "AbTestOptHook",
    phase = FeaturePhase.POST_ATTACH,
    process = FeatureProcess.MAIN,
    enabled = { it.isAbFlagsOptimized },
    deferAfterLaunch = false,
) { cl, _ ->
    val target = AbTestOptContract.resolve(cl, symbols) ?: return@observed
    val api = XposedCompat.module ?: return@observed
    AbTestOptHook.install(api, target) { ConfigManager.snapshot().isAbFlagsOptimized }
}

internal object AbTestOptHook {
    internal val FORCE_TRUE_SIDS: Set<String> = linkedSetOf(
        // Ad skip / anti-mistouch / ad task scheduling optimization
        "key_splash_no_bear_abtest",
        "12.63_bear_feed_forbidden_bidding_mode",
        "12.52_push_launch_without_splash_ad_a",
        "12.91_natural_first_cold_skip_test",
        "12.85_splash_vip_no_ad",
        "third_ad_download_block_switch",
        "12.90_clean_touch",
        "12.86_ad_task_optimize_test",
        "12.86_ad_close_task_optimize_test",
        // Log & telemetry reduction
        "22.7_ban_home_new_log",
        "22.7_disable_yalog",
        "12.81.5_ban_log_app_launch_test",
        "12.81.5_log_idle_task_test",
        "12_57_stat_strategy_test_a",
        "12.66_exclude_repeat_stat_test",
        // Cold start, scroll, memory, cache, cookie, transition optimizations
        "22_15_home_scroll_opt",
        "22.3_cold_tti_opt",
        "22.4_idle_task_opt",
        "22.6_idle_task_opt",
        "12.86_main_tab_schedule_strategy_test",
        "22.7_low_memory_opt",
        "22.3_limit_image_cache",
        "12.93_auto_clear_cache",
        "12.57_disk_auto_clean_a",
        "22.4_cookie_repeated_opt",
        "22.0_transition_opt",
        "22.5_short_transition_opt",
        // WebView / hybrid & write-page lazy load
        "22_15_preload_webview_pause",
        "22.13_webview_disable_autofill",
        "22_11_common_reuse_object",
        "22_11_close_common_preload_next",
        "22.15_write_lazy_panel",
        "22.15_write_album_paging_new",
        "12.58_write_no_preload",
        "12.58_write_not_load_all",
    )

    internal val FORCE_FALSE_SIDS: Set<String> = linkedSetOf(
        // Splash shake/twist/move interactive ads
        "12.81_splash_interact_twist_a",
        "12.81_splash_interact_twist_b",
        "12.81_splash_interact_move_a",
        "12.81_splash_interact_move_b",
        // Splash async / ADX / DSP / bidding preload
        "12.89_splash_api_async",
        "12.89_splash_api_pre_join_adx",
        "12.91_splash_api_async_use_height_cache",
        "12.93_splash_api_async_common_params",
        "12.81.5_dsp_splash_ad_pre_load_new",
        "12.68_android_splash_bidding_a",
        // Feed / FRS / PB / Home ad bidding & ZKKs
        "12.90_frs_all_join_adx",
        "12_62_bear_pb_bid_a",
        "12_63_bear_frs_bid_a",
        "12_63_bear_home_bid_a",
        "12_74_zkks_home",
        "12_74_zkks_frs",
        "12_74_zkks_pb",
        // Bear / CSJ ad SDK pre-init & cache
        "12_63_screen_init_bear_pre",
        "12_67_advance_init_bear",
        "12_66_key_splash_bear_ready",
        "12_68_key_splash_csj_cache",
        "12_68_csj_load_success_callback",
        "12_81_no_adx_use_bear",
        // Bear ad slots & video ad autoplay
        "12_2_frs_bear_a",
        "11_9_pb_bear_a",
        "12_8_0_pb_comment_bear_a",
        "12_2_picpage_bear_a",
        "12_11_picpage_ahead_bear_a",
        "12_5_personalize_bear_a",
        "12_14_ad_video_a",
        // Anti-experiment controls & diagnostic perf logs
        "12.80_main_tab_task_optimize_test_origin",
        "12.86_cold_optimize_test_origin",
        "12.79_main_tab_schedule_strategy_test_origin",
        "12.68_auto_degrade_tab_view_a",
        "12_89_image_perf_log",
        "22_15_nps_click_fps_log",
        "12.62_feed_difference_log",
        "22_14_report_log_at_feedback",
    )

    private val CONTROL_SUFFIXES = arrayOf("_origin", "_original", "_reverse")

    // Precomputed immutable map so the isExistSid hot-path performs a single lookup with zero allocation.
    internal val OVERRIDES: Map<String, Boolean> = HashMap<String, Boolean>(
        (FORCE_TRUE_SIDS.size * (CONTROL_SUFFIXES.size + 1) + FORCE_FALSE_SIDS.size) * 2,
    ).apply {
        for (sid in FORCE_TRUE_SIDS) {
            put(sid, true)
            for (suffix in CONTROL_SUFFIXES) {
                put(sid + suffix, false)
            }
        }
        for (sid in FORCE_FALSE_SIDS) {
            put(sid, false)
        }
    }

    internal fun overrideFor(sid: String?): Boolean? = if (sid == null) null else OVERRIDES[sid]

    fun install(api: XposedInterface, target: Method, enabled: () -> Boolean) {
        if (!enabled()) return
        RuntimeHooks.builder(api, target, "AbTestOptHook", "isExistSid").intercept { chain ->
            if (!enabled()) return@intercept chain.proceed()
            val sid = chain.args.getOrNull(0) as? String
            overrideFor(sid) ?: chain.proceed()
        }
    }
}
