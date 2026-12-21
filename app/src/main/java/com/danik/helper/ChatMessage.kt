package com.danik.helper

import java.util.concurrent.atomic.AtomicLong

data class ChatMessage(
    val id: Long = nextId(),
    var text: String,
    val isUser: Boolean,
    val time: String = LocalBrain.nowTime()
) {
    companion object {
        private val counter = AtomicLong(System.currentTimeMillis())
        fun nextId(): Long = counter.incrementAndGet()
    }
}
