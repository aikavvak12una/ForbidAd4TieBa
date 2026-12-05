package com.squareup.wire

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.Serializable

open class Message : Serializable {
    fun toByteArray(): ByteArray = ByteArrayOutputStream().use { bytes ->
        ObjectOutputStream(bytes).use { it.writeObject(this) }
        bytes.toByteArray()
    }
}

class Wire(@Suppress("UNUSED_PARAMETER") extensions: Array<Class<*>>) {
    fun parseFrom(bytes: ByteArray, type: Class<*>): Message =
        ObjectInputStream(ByteArrayInputStream(bytes)).use { type.cast(it.readObject()) as Message }
}
