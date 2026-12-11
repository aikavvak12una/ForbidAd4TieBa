package com.forbidad4tieba.hook.contracts

interface DiagnosticSink {
    fun info(message: String)
    fun debug(message: String)
    fun warning(message: String)
    fun error(failure: Throwable)
}

/** The composition root injects the sink before any host or configuration work. */
object Diagnostics {
    @Volatile private var sink: DiagnosticSink? = null

    fun initialize(sink: DiagnosticSink) { this.sink = sink }
    fun log(message: String) { sink?.info(message) }
    fun log(failure: Throwable) { sink?.error(failure) }
    fun logD(message: String) { sink?.debug(message) }
    inline fun logD(message: () -> String) = Unit
    fun logW(message: String) { sink?.warning(message) }
}
