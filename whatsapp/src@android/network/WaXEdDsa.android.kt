package com.mrboomdev.scrollix.data.whatsapp.network

import java.math.BigInteger
import java.security.MessageDigest

/**
 * XEdDSA over Curve25519 with affine Edwards arithmetic on [BigInteger].
 * Profiling is irrelevant here: a pairing signs two messages once.
 *
 * Points are `(x, y)` on `-x^2 + y^2 = 1 + d x^2 y^2`; scalars are little
 * endian; encodings are the Ed25519 encoding (y with the x parity in bit 255).
 */
internal actual object WaXEdDsa {
    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val L: BigInteger = BigInteger.ONE.shiftLeft(252)
        .add(BigInteger("27742317777372353535851937790883648493"))
    private val D: BigInteger = BigInteger.valueOf(-121665).mod(P)
        .multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P)
    private val SQRT_M1: BigInteger = BigInteger.valueOf(2)
        .modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)
    private val BASE_Y: BigInteger = BigInteger.valueOf(4)
        .multiply(BigInteger.valueOf(5).modInverse(P)).mod(P)
    private val BASE: EdPoint = EdPoint(recoverX(BASE_Y, 0), BASE_Y)
    private val IDENTITY: EdPoint = EdPoint(BigInteger.ZERO, BigInteger.ONE)

    actual fun publicKey(privateKey: ByteArray): ByteArray {
        val scalar = clamp(privateKey).toBigIntegerLittle()
        return edwardsToMontgomery(multiply(scalar, BASE).y)
    }

    actual fun sign(privateKey: ByteArray, message: ByteArray, random: ByteArray): ByteArray {
        require(random.size == 32) { "XEdDSA needs 32 random bytes" }

        val scalarBytes = clamp(privateKey)
        val scalar = scalarBytes.toBigIntegerLittle()
        val publicKey = encode(multiply(scalar, BASE))
        val signBit = publicKey[31].toInt() and 0x80

        val nonce = reduce(sha512(random, scalarBytes, message))
        val r = encode(multiply(nonce, BASE))
        val challenge = reduce(sha512(r, publicKey, message))
        val s = nonce.add(challenge.multiply(scalar)).mod(L)

        val signature = r + s.toLittleEndian(32)
        signature[63] = ((signature[63].toInt() and 0x7f) or signBit).toByte()
        return signature
    }

    actual fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
        if (publicKey.size != 32 || signature.size != 64) return false

        val sBytes = signature.copyOfRange(32, 64)
        sBytes[31] = (sBytes[31].toInt() and 0x7f).toByte()
        val s = sBytes.toBigIntegerLittle()
        if (s >= L) return false

        val rBytes = signature.copyOfRange(0, 32)
        val r = runCatching { decode(rBytes) }.getOrNull() ?: return false
        val y = montgomeryToEdwardsY(publicKey)
        val sB = multiply(s, BASE)

        // The sign bit of the Edwards key is not derivable from the
        // Montgomery key, so both candidates are tried.
        for (candidate in 0..1) {
            val a = runCatching { EdPoint(recoverX(y, candidate), y) }.getOrNull() ?: continue
            val aBytes = encode(a)
            val challenge = reduce(sha512(rBytes, aBytes, message))
            if (sB == add(r, multiply(challenge, a))) return true
        }

        return false
    }

    private data class EdPoint(val x: BigInteger, val y: BigInteger)

    private fun add(first: EdPoint, second: EdPoint): EdPoint {
        val product = first.x.multiply(second.x).mod(P)
            .multiply(first.y).mod(P)
            .multiply(second.y).mod(P)
            .multiply(D).mod(P)

        val x = first.x.multiply(second.y).add(second.x.multiply(first.y)).mod(P)
            .multiply(BigInteger.ONE.add(product).mod(P).modInverse(P)).mod(P)
        val y = first.y.multiply(second.y).add(first.x.multiply(second.x)).mod(P)
            .multiply(BigInteger.ONE.subtract(product).mod(P).modInverse(P)).mod(P)
        return EdPoint(x, y)
    }

    private fun multiply(scalar: BigInteger, point: EdPoint): EdPoint {
        var remaining = scalar
        var result = IDENTITY
        var addend = point

        while (remaining.signum() > 0) {
            if (remaining.testBit(0)) result = add(result, addend)
            addend = add(addend, addend)
            remaining = remaining.shiftRight(1)
        }

        return result
    }

    private fun recoverX(y: BigInteger, sign: Int): BigInteger {
        val ySquared = y.multiply(y).mod(P)
        val xSquared = ySquared.subtract(BigInteger.ONE).mod(P)
            .multiply(D.multiply(ySquared).add(BigInteger.ONE).mod(P).modInverse(P)).mod(P)

        var x = xSquared.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P)
        if (x.multiply(x).subtract(xSquared).mod(P).signum() != 0) {
            x = x.multiply(SQRT_M1).mod(P)
        }
        require(x.multiply(x).subtract(xSquared).mod(P).signum() == 0) { "Not a curve point" }

        if ((if (x.testBit(0)) 1 else 0) != sign) x = P.subtract(x)
        return x
    }

    private fun encode(point: EdPoint): ByteArray {
        val bytes = point.y.toLittleEndian(32)
        if (point.x.testBit(0)) {
            bytes[31] = (bytes[31].toInt() or 0x80).toByte()
        }
        return bytes
    }

    private fun decode(bytes: ByteArray): EdPoint {
        require(bytes.size == 32) { "An encoded point is 32 bytes" }
        val sign = (bytes[31].toInt() and 0x80) ushr 7
        val yBytes = bytes.copyOf().also { it[31] = (it[31].toInt() and 0x7f).toByte() }
        val y = yBytes.toBigIntegerLittle()
        require(y < P) { "Point is not canonical" }
        return EdPoint(recoverX(y, sign), y)
    }

    private fun montgomeryToEdwardsY(publicKey: ByteArray): BigInteger {
        val u = publicKey.toBigIntegerLittle().mod(P)
        return u.subtract(BigInteger.ONE).mod(P)
            .multiply(u.add(BigInteger.ONE).mod(P).modInverse(P)).mod(P)
    }

    private fun edwardsToMontgomery(y: BigInteger): ByteArray {
        val u = BigInteger.ONE.add(y).mod(P)
            .multiply(BigInteger.ONE.subtract(y).mod(P).modInverse(P)).mod(P)
        return u.toLittleEndian(32)
    }

    private fun clamp(privateKey: ByteArray): ByteArray {
        require(privateKey.size == 32) { "An X25519 private key is 32 bytes" }
        val clamped = privateKey.copyOf()
        clamped[0] = (clamped[0].toInt() and 248).toByte()
        clamped[31] = ((clamped[31].toInt() and 127) or 64).toByte()
        return clamped
    }

    private fun sha512(vararg parts: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-512")
        parts.forEach { digest.update(it) }
        return digest.digest()
    }

    private fun reduce(hash: ByteArray): BigInteger = hash.toBigIntegerLittle().mod(L)

    private fun ByteArray.toBigIntegerLittle(): BigInteger = BigInteger(1, reversedArray())

    private fun BigInteger.toLittleEndian(size: Int): ByteArray {
        val magnitude = toByteArray().let { if (it.size > 1 && it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }
        require(magnitude.size <= size) { "Value does not fit into $size bytes" }
        val little = magnitude.reversedArray()
        return ByteArray(size).also { little.copyInto(it) }
    }
}
