package com.andserver

/**
 * Limitador de taxa de transferência (Bandwidth Limiter / Throttling) para uploads e downloads.
 * Suporta taxas configuráveis em megabytes por segundo (ex: 2, 5, 10, 25 MB/s ou 0 para ilimitado).
 */
class SpeedLimiter(var maxBytesPerSecond: Long = 0) {

    private var windowStart = System.currentTimeMillis()
    private var bytesAccumulated = 0L

    @Synchronized
    fun throttle(bytesCount: Int) {
        if (maxBytesPerSecond <= 0 || bytesCount <= 0) return
        val now = System.currentTimeMillis()
        val elapsed = now - windowStart

        if (elapsed >= 1000) {
            windowStart = now
            bytesAccumulated = bytesCount.toLong()
        } else {
            bytesAccumulated += bytesCount
            if (bytesAccumulated >= maxBytesPerSecond) {
                val sleepTime = 1000 - elapsed
                if (sleepTime > 0) {
                    try {
                        Thread.sleep(sleepTime)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                }
                windowStart = System.currentTimeMillis()
                bytesAccumulated = 0
            }
        }
    }
}
