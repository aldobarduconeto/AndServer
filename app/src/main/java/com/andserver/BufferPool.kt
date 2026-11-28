package com.andserver

import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Pool de buffers reutilizáveis de alta performance para operações de I/O de rede e streaming.
 * Elimina alocações repetidas de 64 KB na heap, reduzindo substancialmente os ciclos de GC do Android.
 */
object BufferPool {
    const val BUFFER_SIZE = 64 * 1024 // 64 KB
    private const val MAX_POOL_CAPACITY = 16
    private val pool = ConcurrentLinkedQueue<ByteArray>()

    fun acquire(): ByteArray {
        return pool.poll() ?: ByteArray(BUFFER_SIZE)
    }

    fun release(buffer: ByteArray) {
        if (buffer.size == BUFFER_SIZE && pool.size < MAX_POOL_CAPACITY) {
            pool.offer(buffer)
        }
    }

    inline fun <T> use(block: (ByteArray) -> T): T {
        val buffer = acquire()
        return try {
            block(buffer)
        } finally {
            release(buffer)
        }
    }
}
