package app.remoteplayer.data

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** 密码只存加盐的 PBKDF2 哈希（纯函数，便于测试） */
object PinHasher {
    private const val ITER = 120_000

    fun newSalt(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }

    fun hash(pin: String, salt: ByteArray, iter: Int = ITER): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, iter, 256)).encoded

    fun matches(pin: String, salt: ByteArray, expected: ByteArray, iter: Int = ITER): Boolean =
        MessageDigest.isEqual(hash(pin, salt, iter), expected)

    /** 4–12 位数字 */
    fun valid(pin: String) = pin.length in 4..12 && pin.all { it.isDigit() }
}

/** 输错密码的冷却：连续错 5 次起，每次要等 30 秒（再错翻倍，最多 10 分钟）。纯函数。 */
object PinBackoff {
    const val FREE_TRIES = 5
    fun waitMs(failures: Int): Long {
        if (failures < FREE_TRIES) return 0
        val steps = (failures - FREE_TRIES).coerceAtMost(5)
        return (30_000L shl steps).coerceAtMost(600_000L)
    }

    /**
     * 还要等多久。用开机后经过的时间（[now]、[failedAt] 都是），不看系统时间：改一下时间就能跳过等待。
     * 中间重启过（[failedAt] 比 [now] 大）时，只算这次开机以来的时间。
     */
    fun leftMs(failures: Int, failedAt: Long, now: Long): Long {
        val passed = if (failedAt in 0..now) now - failedAt else now
        return (waitMs(failures) - passed).coerceAtLeast(0)
    }
}

sealed interface PinResult {
    data object Ok : PinResult
    data class Wrong(val triesLeft: Int) : PinResult
    data class Wait(val seconds: Int) : PinResult
}
