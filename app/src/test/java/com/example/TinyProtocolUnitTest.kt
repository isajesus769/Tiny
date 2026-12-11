package com.example

import com.example.core.DohResolver
import com.example.core.FragmentingOutputStream
import com.example.core.MtprotoObfuscated2
import com.example.core.MtprotoTransportTag
import com.example.core.RawWebSocketClient
import com.example.core.TelegramDcCatalog
import com.example.data.ProxyConfig
import com.example.data.RoutingMode
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TinyProtocolUnitTest {

  @Test
  fun testMtprotoPlainInitPacketRoundTripMainDc() {
    val packet = MtprotoObfuscated2.generatePlainInitPacket(
      dcId = 2,
      isMedia = false,
      tag = MtprotoTransportTag.PADDED_INTERMEDIATE,
    )
    assertEquals(MtprotoObfuscated2.INIT_PACKET_SIZE, packet.size)

    val info = MtprotoObfuscated2.inspect(packet)
    assertNotNull(info)
    assertEquals(2, info!!.dcId)
    assertFalse(info.isMedia)
    assertFalse(info.isTestDc)
    assertEquals(MtprotoTransportTag.PADDED_INTERMEDIATE, info.transportTag)
    assertFalse(info.usedSecret)
  }

  @Test
  fun testMtprotoPlainInitPacketMediaDcNegativeId() {
    val packet = MtprotoObfuscated2.generatePlainInitPacket(
      dcId = 4,
      isMedia = true,
      tag = MtprotoTransportTag.ABRIDGED,
    )
    val info = MtprotoObfuscated2.inspect(packet)
    assertNotNull(info)
    assertEquals(4, info!!.dcId)
    assertTrue(info.isMedia)
    assertEquals(MtprotoTransportTag.ABRIDGED, info.transportTag)
  }

  @Test
  fun testMtprotoInPlaceDcIdPatchingPreservesAesCtrStream() {
    // Simulate Telegram Android SOCKS5 init packet where dc_id = 0
    val packetDc0 = MtprotoObfuscated2.generatePlainInitPacket(
      dcId = 0,
      isMedia = false,
      tag = MtprotoTransportTag.INTERMEDIATE,
    )
    val before = MtprotoObfuscated2.inspect(packetDc0)!!
    assertEquals(0, before.dcId)
    assertEquals(0, before.rawSignedDcId)

    // Patch dc_id 0 -> 4 in place
    val patched = MtprotoObfuscated2.patchInitDcId(
      initPacket = packetDc0,
      currentRawSignedDc = before.rawSignedDcId,
      newDcId = 4,
      isMedia = false,
    )
    val after = MtprotoObfuscated2.inspect(patched)!!
    assertEquals(4, after.dcId)
    assertEquals(MtprotoTransportTag.INTERMEDIATE, after.transportTag)

    // Confirm subsequent encrypted payload bytes still decrypt identically!
    val key = packetDc0.copyOfRange(8, 40)
    val iv = packetDc0.copyOfRange(40, 56)
    val clientEnc = Cipher.getInstance("AES/CTR/NoPadding").apply {
      init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    }
    clientEnc.update(packetDc0) // advance 64 bytes
    val payload = "TELEGRAM_PAYLOAD_AFTER_PATCH".toByteArray()
    val ciphertext = clientEnc.update(payload)!!

    val serverDec = Cipher.getInstance("AES/CTR/NoPadding").apply {
      init(Cipher.DECRYPT_MODE, SecretKeySpec(patched.copyOfRange(8, 40), "AES"), IvParameterSpec(patched.copyOfRange(40, 56)))
    }
    serverDec.update(patched) // advance 64 bytes
    val recovered = serverDec.update(ciphertext)!!
    assertArrayEquals(payload, recovered)
  }

  @Test
  fun testMtprotoSecretHandshakeAndStreamTranslation() {
    val secretHex = "0123456789abcdef0123456789abcdef"
    val secretBytes = MtprotoObfuscated2.hexToBytes(secretHex)!!

    val clientInit = ByteArray(64) { (it + 17).toByte() }
    val rawKey = clientInit.copyOfRange(8, 40)
    val iv = clientInit.copyOfRange(40, 56)
    val derivedKey = MessageDigest.getInstance("SHA-256").digest(rawKey + secretBytes)

    val clientEncCipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
      init(Cipher.ENCRYPT_MODE, SecretKeySpec(derivedKey, "AES"), IvParameterSpec(iv))
    }
    val plainHeader = clientInit.copyOf()
    plainHeader[56] = 0xDD.toByte()
    plainHeader[57] = 0xDD.toByte()
    plainHeader[58] = 0xDD.toByte()
    plainHeader[59] = 0xDD.toByte()
    plainHeader[60] = 5
    plainHeader[61] = 0
    val encHeader = clientEncCipher.update(plainHeader)!!
    System.arraycopy(encHeader, 56, clientInit, 56, 8)

    val info = MtprotoObfuscated2.inspect(clientInit, secretHex = "dd$secretHex")
    assertNotNull(info)
    assertEquals(5, info!!.dcId)
    assertTrue(info.usedSecret)

    val translator = MtprotoObfuscated2.createSecretTranslator(
      clientInit = clientInit,
      secretHex = secretHex,
      targetDcId = 5,
      isMedia = false,
      tag = MtprotoTransportTag.PADDED_INTERMEDIATE,
    )!!

    val upInfo = MtprotoObfuscated2.inspect(translator.upstreamInitPacket)
    assertNotNull(upInfo)
    assertEquals(5, upInfo!!.dcId)
    assertFalse(upInfo.usedSecret)

    val samplePayload = "HELLO_MTPROTO_STREAM".toByteArray()
    val clientCiphertext = clientEncCipher.update(samplePayload)!!
    val upstreamCiphertext = translator.clientToUpstream(clientCiphertext)

    val upKey = translator.upstreamInitPacket.copyOfRange(8, 40)
    val upIv = translator.upstreamInitPacket.copyOfRange(40, 56)
    val upServerDec = Cipher.getInstance("AES/CTR/NoPadding").apply {
      init(Cipher.DECRYPT_MODE, SecretKeySpec(upKey, "AES"), IvParameterSpec(upIv))
    }
    upServerDec.update(translator.upstreamInitPacket)
    val recovered = upServerDec.update(upstreamCiphertext)!!
    assertArrayEquals(samplePayload, recovered)
  }

  @Test
  fun testDohSinkholeDetectionAndJsonParsing() {
    assertTrue(DohResolver.isSinkholeOrPrivateIp("10.10.34.35"))
    assertTrue(DohResolver.isSinkholeOrPrivateIp("127.0.0.1"))
    assertTrue(DohResolver.isSinkholeOrPrivateIp("192.168.1.1"))
    assertTrue(DohResolver.isSinkholeOrPrivateIp("0.0.0.0"))
    assertFalse(DohResolver.isSinkholeOrPrivateIp("149.154.167.220"))
    assertFalse(DohResolver.isSinkholeOrPrivateIp("104.16.132.229"))

    val sampleJson = """{"Status":0,"Answer":[{"name":"kws2.web.telegram.org","type":1,"data":"10.10.34.35"},{"name":"kws2.web.telegram.org","type":1,"data":"149.154.167.220"}]}"""
    val parsed = DohResolver.parseIpsFromDnsJson(sampleJson)
    assertEquals(listOf("149.154.167.220"), parsed)
  }

  @Test
  fun testTlsClientHelloFragmentationPreservesExactBytes() {
    val recordedWrites = mutableListOf<ByteArray>()
    val sink = object : OutputStream() {
      val all = ByteArrayOutputStream()
      override fun write(b: Int) { all.write(b) }
      override fun write(b: ByteArray, off: Int, len: Int) {
        recordedWrites.add(b.copyOfRange(off, off + len))
        all.write(b, off, len)
      }
    }

    val fragOut = FragmentingOutputStream(sink, chunkSize = 20, delayMs = 0L)
    val fakeClientHello = ByteArray(95) { i ->
      when (i) {
        0 -> 0x16.toByte()
        1 -> 0x03.toByte()
        2 -> 0x01.toByte()
        else -> (i and 0xFF).toByte()
      }
    }
    fragOut.write(fakeClientHello)

    // 95 bytes split into 20, 20, 20, 20, 15 = 5 chunks
    assertEquals(5, recordedWrites.size)
    assertEquals(20, recordedWrites[0].size)
    assertEquals(15, recordedWrites[4].size)
    assertArrayEquals(fakeClientHello, sink.all.toByteArray())

    // Subsequent application data passes through unfragmented in 1 write
    val appData = ByteArray(100) { i -> if (i == 0) 0x17.toByte() else 0x42.toByte() }
    fragOut.write(appData)
    assertEquals(6, recordedWrites.size)
    assertEquals(100, recordedWrites[5].size)
  }

  @Test
  fun testCloudflareWorkerAndOfficialEndpointResolution() {
    val workerConfig = ProxyConfig(
      routingMode = RoutingMode.CLOUDFLARE_WORKER,
      cloudflareWorkerDomain = "my-tiny.example.workers.dev",
      cloudflareCleanIp = "104.16.132.229",
      enablePlainWs80Fallback = true,
    )
    val workerEndpoints = TelegramDcCatalog.resolveEndpoints(dcId = 2, isMedia = false, config = workerConfig)
    assertEquals("my-tiny.example.workers.dev", workerEndpoints.first().host)
    assertEquals("104.16.132.229", workerEndpoints.first().connectIp)
    assertEquals("/kws2.web.telegram.org/apiws", workerEndpoints.first().path)
    assertTrue(workerEndpoints.first().useTls)
    assertTrue(workerEndpoints.any { !it.useTls && it.port == 80 })

    val officialConfig = ProxyConfig(
      routingMode = RoutingMode.OFFICIAL_WSS,
      enablePlainWs80Fallback = true,
    )
    val officialEndpoints = TelegramDcCatalog.resolveEndpoints(dcId = 4, isMedia = false, config = officialConfig)
    assertTrue(officialEndpoints.any { it.host == "kws4.web.telegram.org" && it.useTls })
    assertTrue(officialEndpoints.any { it.host == "vesta.web.telegram.org" && it.useTls })
    assertTrue(officialEndpoints.any { !it.useTls && it.port == 80 })
  }

  @Test
  fun testRfc6455WebSocketAcceptKeyVector() {
    val accept = RawWebSocketClient.computeAcceptKey("dGhlIHNhbXBsZSBub25jZQ==")
    assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", accept)
  }
}
