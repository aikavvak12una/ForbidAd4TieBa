package tbclient

class UserShowInfo(@JvmField val label: String) : java.io.Serializable
class BazhuSign(@JvmField val desc: String) : java.io.Serializable
class UserAttrIcon(
    @JvmField val type: String,
    @JvmField val sub_type: String,
    @JvmField val comment: String,
    @JvmField val text: String,
) : java.io.Serializable

class User(b: Builder) : com.squareup.wire.Message() {
    @JvmField val id: Long? = b.id
    @JvmField val name: String? = b.name
    @JvmField val name_show: String? = b.name_show
    @JvmField val portrait: String? = b.portrait
    @JvmField val portraith: String? = b.portraith
    @JvmField val avatar_url: String? = b.avatar_url
    @JvmField val level_id: Int? = b.level_id
    @JvmField val level_name: String? = b.level_name
    @JvmField val ip_address: String? = b.ip_address
    @JvmField val is_bawu: Int? = b.is_bawu
    @JvmField val bawu_type: String? = b.bawu_type
    @JvmField val bazhu_grade: BazhuSign? = b.bazhu_grade
    @JvmField val user_show_info: UserShowInfo? = b.user_show_info
    @JvmField val show_icon_list: List<UserAttrIcon>? = b.show_icon_list

    class Builder() {
        @JvmField var id: Long? = null
        @JvmField var name: String? = null
        @JvmField var name_show: String? = null
        @JvmField var portrait: String? = null
        @JvmField var portraith: String? = null
        @JvmField var avatar_url: String? = null
        @JvmField var level_id: Int? = null
        @JvmField var level_name: String? = null
        @JvmField var ip_address: String? = null
        @JvmField var is_bawu: Int? = null
        @JvmField var bawu_type: String? = null
        @JvmField var bazhu_grade: BazhuSign? = null
        @JvmField var user_show_info: UserShowInfo? = null
        @JvmField var show_icon_list: List<UserAttrIcon>? = null

        constructor(v: User) : this() {
            id = v.id
            name = v.name
            name_show = v.name_show
            portrait = v.portrait
            portraith = v.portraith
            avatar_url = v.avatar_url
            level_id = v.level_id
            level_name = v.level_name
            ip_address = v.ip_address
            is_bawu = v.is_bawu
            bawu_type = v.bawu_type
            bazhu_grade = v.bazhu_grade
            user_show_info = v.user_show_info
            show_icon_list = v.show_icon_list
        }

        @Suppress("UNUSED_PARAMETER")
        fun build(fillDefaults: Boolean): User = User(this)
    }
}
