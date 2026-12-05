package com.forbidad4tieba.hook.symbol.model

import java.lang.reflect.Method

enum class LzlStyleExperiment(val methodName: String, val sid: String) {
    A("isCommentSectionRenovationA", "22.13_comment_section_renovation_a"),
    B("isCommentSectionRenovationB", "22.13_comment_section_renovation_b"),
    C("isCommentSectionRenovationC", "22.13_comment_section_renovation_c"),
    D("isCommentSectionRenovationD", "22.13_comment_section_renovation_d"),
}

class LzlStyleTargets(val methods: Map<LzlStyleExperiment, Method>) {
    init {
        require(methods.keys == LzlStyleExperiment.entries.toSet()) { "Incomplete comment style group" }
        require(methods.values.distinct().size == methods.size) { "Duplicate comment style targets" }
    }
}
