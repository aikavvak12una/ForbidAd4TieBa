package com.forbidad4tieba.hook.symbol.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import tbclient.BazhuSign
import tbclient.UserAttrIcon
import tbclient.User
import tbclient.UserShowInfo

class NativeOfflineTrialUserMergeTest {
    private val userCodec = NativeOfflineTrialUser(User::class.java.classLoader!!)

    @Test
    fun richUserReplacesSkeletonAndPreservesUserShowInfo() {
        val skeleton = userCodec.build(
            NativeOfflineTrialAuthor(
                id = 42L,
                fields = listOf("raw_account", "raw_account", "p_skel", null, "https://himg.bdimg.com/sys/portraitn/item/p_skel"),
            ),
        ) as User
        val rich = User.Builder().apply {
            id = 42L
            name = "raw_account"
            name_show = "RealNickname"
            portrait = "p_rich"
            level_id = 12
            ip_address = "广东"
            user_show_info = UserShowInfo("RealNickname")
            show_icon_list = listOf(UserAttrIcon("badge", "", "徽标", ""))
        }.build(false)

        val merged = userCodec.merge(skeleton, rich) as User
        assertEquals("RealNickname", merged.name_show)
        assertEquals(12, merged.level_id)
        assertEquals("广东", merged.ip_address)
        assertSame(rich.user_show_info, merged.user_show_info)
        assertEquals(rich.show_icon_list, merged.show_icon_list)
        assertEquals("https://himg.bdimg.com/sys/portraitn/item/p_skel", merged.avatar_url)
    }

    @Test
    fun skeletonArrivingLaterCannotOverwriteRichUser() {
        val rich = User.Builder().apply {
            id = 42L
            name_show = "RealNickname"
            user_show_info = UserShowInfo("RealNickname")
            level_id = 10
        }.build(false)
        val skeleton = userCodec.build(
            NativeOfflineTrialAuthor(
                id = 42L,
                fields = listOf("fallback_name", "fallback_name", "p_skel", null, null),
            ),
        ) as User

        val merged = userCodec.merge(rich, skeleton) as User
        assertEquals("RealNickname", merged.name_show)
        assertEquals("fallback_name", merged.name)
        assertEquals("p_skel", merged.portrait)
        assertSame(rich.user_show_info, merged.user_show_info)
        assertEquals(10, merged.level_id)
    }

    @Test
    fun newerRichUserUpdatesDisplayWhileCarryingOverMissingRichFields() {
        val olderRich = User.Builder().apply {
            id = 42L
            name_show = "OldNick"
            user_show_info = UserShowInfo("OldNick")
            ip_address = "上海"
            show_icon_list = listOf(UserAttrIcon("vip", "", "会员", ""))
        }.build(false)
        val newerRich = User.Builder().apply {
            id = 42L
            name_show = "NewNick"
            user_show_info = UserShowInfo("NewNick")
            level_id = 15
        }.build(false)

        val merged = userCodec.merge(olderRich, newerRich) as User
        assertEquals("NewNick", merged.name_show)
        assertSame(newerRich.user_show_info, merged.user_show_info)
        assertEquals(15, merged.level_id)
        assertEquals("上海", merged.ip_address)
        assertEquals(olderRich.show_icon_list, merged.show_icon_list)
    }

    @Test
    fun readingAuthorKeepsPublicDetailsAndTheServerBadgeOrder() {
        val author = User.Builder().apply {
            id = 42L
            name_show = "昵称"
            ip_address = "浙江"
            level_id = 15
            level_name = "如雷贯耳"
            is_bawu = 1
            bawu_type = "manager"
            bazhu_grade = BazhuSign("测试吧吧主")
            show_icon_list = listOf(
                UserAttrIcon("name_show", "", "展示用户名", "昵称"),
                UserAttrIcon("user_growth_level", "", "用户成长等级", "10"),
                UserAttrIcon("forum_level", "", "吧等级", ""),
            )
        }.build(false)
        assertEquals(
            NativeOfflineTrialAuthorDetails("浙江", 15, "如雷贯耳", "manager", "测试吧吧主", listOf(
                NativeOfflineTrialAuthorBadge("user_growth_level", "用户成长等级", "10"),
                NativeOfflineTrialAuthorBadge("forum_level", "吧等级", null),
            )),
            userCodec.exportAuthor(author, 42L)?.details,
        )
    }
}
