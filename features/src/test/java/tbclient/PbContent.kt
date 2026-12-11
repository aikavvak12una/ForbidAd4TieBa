package tbclient

/** Minimal immutable protocol fixture for PbContent text segments. */
class PbContent(b: Builder) {
    @JvmField val text = b.text
    class Builder() {
        @JvmField var text: String? = null
        constructor(v: PbContent) : this() {
            text = v.text
        }
        @Suppress("UNUSED_PARAMETER")
        fun build(fillDefaults: Boolean): PbContent = PbContent(this)
    }
}
