package com.example.core

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class MtprotoTransportTag(val byteVal: Byte, val label: String) {
  ABRIDGED(0xEF.toByte(), "abridged"),
  INTERMEDIATE(0xEE.toByte(), "intermediate"),
  PADDED_INTERMEDIATE(0xDD.toByte(), "padded"),
}

data class MtprotoInitInfo(
  val dcId: Int,
  val rawSignedDcId: Int,
  val isMedia: Boolean,
  val isTestDc: Boolean,
  val transportTag: MtprotoTransportTag,
  val usedSecret: Boolean,
)

/**
 * Translates an MTProto secret-obfuscated client stream into a plain obfuscated2
 * stream accepted by Telegram's native WebSocket endpoint (/apiws), and translates
 * server responses back to the client's secret-obfuscated stream.
 */
class MtprotoStreamTranslator(
  val upstreamInitPacket: ByteArray,
  private val clientDecryptCipher: Cipher,
  private val clientEncryptCipher: Cipher,
  private val upstreamEncryptCipher: Cipher,
  private val upstreamDecryptCipher: Cipher,
) {
  fun clientToUpstream(input: ByteArray, offset: Int = 0, length: Int = input.size): ByteArray {
    val plain = clientDecryptCipher.update(input, offset, length) ?: ByteArray(0)
    if (plain.isEmpty()) return plain
    return upstreamEncryptCipher.update(plain) ?: ByteArray(0)
  }

  fun upstreamToClient(input: ByteArray, offset: Int = 0, length: Int = input.size): ByteArray {
    val plain = upstreamDecryptCipher.update(input, offset, length) ?: ByteArray(0)
    if (plain.isEmpty()) return plain
    return clientEncryptCipher.update(plain) ?: ByteArray(0)
  }
}

/**
 * Spec-compliant MTProto obfuscated2 64-byte handshake inspector, in-place AES-CTR
 * dc_id patcher, and secret stream translator.
 */
object MtprotoObfuscated2 {

  const val INIT_PACKET_SIZE = 64
  private val secureRandom = SecureRandom()

  fun inspect(initPacket: ByteArray, secretHex: String? = null): MtprotoInitInfo? {
    if (initPacket.size < INIT_PACKET_SIZE) return null

    inspectWithSecretBytes(initPacket, secretBytes = null)?.let { return it }

    if (!secretHex.isNullOrBlank()) {
      val cleanHex = secretHex.trim().lowercase().let {
        if (it.length == 34 && it.startsWith("dd")) it.substring(2) else it
      }
      val secretBytes = hexToBytes(cleanHex)
      if (secretBytes != null && secretBytes.size == 16) {
        inspectWithSecretBytes(initPacket, secretBytes)?.let { return it }
      }
    }
    return null
  }

  /**
   * Patches bytes 60..61 (signed 16-bit LE dc_id) of a plain obfuscated2 init packet
   * in-place using AES-256-CTR XOR malleability. Preserves the exact cipher state
   * for all subsequent bytes (offset 64+) without re-encrypting the stream.
   */
  fun patchInitDcId(
    initPacket: ByteArray,
    currentRawSignedDc: Int,
    newDcId: Int,
    isMedia: Boolean = false,
  ): ByteArray {
    val patched = initPacket.copyOf()
    val targetSigned = if (isMedia) -newDcId else newDcId
    val oldLow = currentRawSignedDc and 0xFF
    val oldHigh = (currentRawSignedDc ushr 8) and 0xFF
    val newLow = targetSigned and 0xFF
    val newHigh = (targetSigned ushr 8) and 0xFF

    patched[60] = (patched[60].toInt() xor oldLow xor newLow).toByte()
    patched[61] = (patched[61].toInt() xor oldHigh xor newHigh).toByte()
    return patched
  }

  fun createSecretTranslator(
    clientInit: ByteArray,
    secretHex: String,
    targetDcId: Int,
    isMedia: Boolean,
    tag: MtprotoTransportTag,
  ): MtprotoStreamTranslator? {
    val cleanHex = secretHex.trim().lowercase().let {
      if (it.length == 34 && it.startsWith("dd")) it.substring(2) else it
    }
    val secretBytes = hexToBytes(cleanHex) ?: return null
    if (secretBytes.size != 16 || clientInit.size < INIT_PACKET_SIZE) return null

    val clientDecRawKey = clientInit.copyOfRange(8, 40)
    val clientDecIv = clientInit.copyOfRange(40, 56)
    val clientDecKey = sha256(clientDecRawKey + secretBytes)
    val clientDecryptCipher = createAesCtrCipher(Cipher.DECRYPT_MODE, clientDecKey, clientDecIv)
    clientDecryptCipher.update(clientInit, 0, INIT_PACKET_SIZE)

    val clientReversed = clientInit.copyOfRange(8, 56).reversedArray()
    val clientEncKey = sha256(clientReversed.copyOfRange(0, 32) + secretBytes)
    val clientEncIv = clientReversed.copyOfRange(32, 48)
    val clientEncryptCipher = createAesCtrCipher(Cipher.ENCRYPT_MODE, clientEncKey, clientEncIv)

    val upstreamInit = generatePlainInitPacket(
      dcId = targetDcId,
      isMedia = isMedia,
      tag = tag,
    )
    val upEncKey = upstreamInit.copyOfRange(8, 40)
    val upEncIv = upstreamInit.copyOfRange(40, 56)
    val upstreamEncryptCipher = createAesCtrCipher(Cipher.ENCRYPT_MODE, upEncKey, upEncIv)
    upstreamEncryptCipher.update(upstreamInit, 0, INIT_PACKET_SIZE)

    val upReversed = upstreamInit.copyOfRange(8, 56).reversedArray()
    val upDecKey = upReversed.copyOfRange(0, 32)
    val upDecIv = upReversed.copyOfRange(32, 48)
    val upstreamDecryptCipher = createAesCtrCipher(Cipher.DECRYPT_MODE, upDecKey, upDecIv)

    return MtprotoStreamTranslator(
      upstreamInitPacket = upstreamInit,
      clientDecryptCipher = clientDecryptCipher,
      clientEncryptCipher = clientEncryptCipher,
      upstreamEncryptCipher = upstreamEncryptCipher,
      upstreamDecryptCipher = upstreamDecryptCipher,
    )
  }

  fun generatePlainInitPacket(
    dcId: Int,
    isMedia: Boolean,
    tag: MtprotoTransportTag = MtprotoTransportTag.PADDED_INTERMEDIATE,
  ): ByteArray {
    val packet = ByteArray(INIT_PACKET_SIZE)
    while (true) {
      secureRandom.nextBytes(packet)
      if (!isForbiddenInitPrefix(packet)) break
    }
    val key = packet.copyOfRange(8, 40)
    val iv = packet.copyOfRange(40, 56)
    val cipher = createAesCtrCipher(Cipher.ENCRYPT_MODE, key, iv)

    val plain = packet.copyOf()
    plain[56] = tag.byteVal
    plain[57] = tag.byteVal
    plain[58] = tag.byteVal
    plain[59] = tag.byteVal

    val signedDc = if (isMedia) -dcId else dcId
    plain[60] = (signedDc and 0xFF).toByte()
    plain[61] = ((signedDc shr 8) and 0xFF).toByte()

    val encrypted = cipher.update(plain) ?: ByteArray(INIT_PACKET_SIZE)
    System.arraycopy(encrypted, 56, packet, 56, 8)
    return packet
  }

  private fun inspectWithSecretBytes(
    initPacket: ByteArray,
    secretBytes: ByteArray?,
  ): MtprotoInitInfo? {
    val rawKey = initPacket.copyOfRange(8, 40)
    val iv = initPacket.copyOfRange(40, 56)
    val key = if (secretBytes != null) sha256(rawKey + secretBytes) else rawKey

    val cipher = createAesCtrCipher(Cipher.DECRYPT_MODE, key, iv)
    val decrypted = cipher.update(initPacket, 0, INIT_PACKET_SIZE) ?: return null
    if (decrypted.size < INIT_PACKET_SIZE) return null

    val b56 = decrypted[56]
    val b57 = decrypted[57]
    val b58 = decrypted[58]
    val b59 = decrypted[59]

    val tag = when {
      b56 == 0xEF.toByte() && b57 == 0xEF.toByte() && b58 == 0xEF.toByte() && b59 == 0xEF.toByte() ->
        MtprotoTransportTag.ABRIDGED
      b56 == 0xEE.toByte() && b57 == 0xEE.toByte() && b58 == 0xEE.toByte() && b59 == 0xEE.toByte() ->
        MtprotoTransportTag.INTERMEDIATE
      b56 == 0xDD.toByte() && b57 == 0xDD.toByte() && b58 == 0xDD.toByte() && b59 == 0xDD.toByte() ->
        MtprotoTransportTag.PADDED_INTERMEDIATE
      else -> return null
    }

    val low = decrypted[60].toInt() and 0xFF
    val high = decrypted[61].toInt() and 0xFF
    val rawSigned = ((high shl 8) or low).toShort().toInt()

    val isMedia = rawSigned < 0
    var absDc = if (rawSigned < 0) -rawSigned else rawSigned
    var isTestDc = false
    if (absDc > 10000) {
      absDc -= 10000
      isTestDc = true
    }

    return MtprotoInitInfo(
      dcId = absDc,
      rawSignedDcId = rawSigned,
      isMedia = isMedia,
      isTestDc = isTestDc,
      transportTag = tag,
      usedSecret = secretBytes != null,
    )
  }

  private fun isForbiddenInitPrefix(packet: ByteArray): Boolean {
    if (packet[0] == 0xEF.toByte()) return true
    if (packet[4] == 0.toByte() && packet[5] == 0.toByte() && packet[6] == 0.toByte() && packet[7] == 0.toByte()) {
      return true
    }
    val prefix4 = ((packet[0].toInt() and 0xFF) shl 24) or
      ((packet[1].toInt() and 0xFF) shl 16) or
      ((packet[2].toInt() and 0xFF) shl 8) or
      (packet[3].toInt() and 0xFF)
    return prefix4 == 0x48454144 ||
      prefix4 == 0x504F5354 ||
      prefix4 == 0x47455420 ||
      prefix4 == 0x4F505449 ||
      prefix4 == 0xEEEEEEEE.toInt() ||
      prefix4 == 0xDDDDDDDD.toInt() ||
      prefix4 == 0x02010316
  }

  private fun createAesCtrCipher(mode: Int, key: ByteArray, iv: ByteArray): Cipher {
    val cipher = Cipher.getInstance("AES/CTR/NoPadding")
    cipher.init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    return cipher
  }

  private fun sha256(data: ByteArray): ByteArray =
    MessageDigest.getInstance("SHA-256").digest(data)

  fun hexToBytes(hex: String): ByteArray? {
    if (hex.length % 2 != 0) return null
    val out = ByteArray(hex.length / 2)
    for (i in out.indices) {
      val hi = Character.digit(hex[i * 2], 16)
      val lo = Character.digit(hex[i * 2 + 1], 16)
      if (hi == -1 || lo == -1) return null
      out[i] = ((hi shl 4) or lo).toByte()
    }
    return out
  }
}
