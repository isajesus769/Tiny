package com.example.core

import android.util.Base64
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

class WebSocketUpgradeException(
  val httpStatusCode: Int,
  val locationHeader: String?,
  message: String,
) : IOException(message)

class SinkholeDnsException(message: String) : IOException(message)

/**
 * Spec-compliant RFC 6455 binary WebSocket client supporting:
 * - TLS over SSLSocket with explicit SNI + optional TLS ClientHello fragmentation (DPI bypass)
 * - Plain HTTP Port 80 WebSocket fallback (MTProto E2EE remains intact)
 * - DoH resolution + ISP DNS sinkhole rejection
 * - Infinite stream read timeout after handshake + RFC 6455 Ping/Pong keepalive
 */
class RawWebSocketClient private constructor(
  private val transportSocket: Socket,
  private val input: BufferedInputStream,
  private val output: BufferedOutputStream,
  val endpoint: WsEndpoint,
  val connectedAtMillis: Long,
  val resolvedRemoteIp: String,
  val usedTlsFragment: Boolean,
) : AutoCloseable {

  private val closed = AtomicBoolean(false)
  private val writeLock = Any()
  private val maskRandom = SecureRandom()

  val isOpen: Boolean
    get() = !closed.get() && !transportSocket.isClosed && transportSocket.isConnected

  fun sendBinary(payload: ByteArray, offset: Int = 0, length: Int = payload.size) {
    sendFrame(OPCODE_BINARY, payload, offset, length)
  }

  fun sendPing(payload: ByteArray = ByteArray(0)) {
    sendFrame(OPCODE_PING, payload, 0, payload.size)
  }

  fun sendPong(payload: ByteArray) {
    sendFrame(OPCODE_PONG, payload, 0, payload.size)
  }

  fun sendClose() {
    runCatching {
      sendFrame(OPCODE_CLOSE, ByteArray(0), 0, 0)
    }
  }

  private fun sendFrame(opcode: Int, payload: ByteArray, offset: Int, length: Int) {
    if (closed.get()) throw IOException("WebSocket already closed")
    val mask = ByteArray(4)
    maskRandom.nextBytes(mask)

    synchronized(writeLock) {
      if (closed.get()) throw IOException("WebSocket already closed")
      output.write(0x80 or (opcode and 0x0F))

      when {
        length <= 125 -> {
          output.write(0x80 or length)
        }
        length <= 65535 -> {
          output.write(0x80 or 126)
          output.write((length ushr 8) and 0xFF)
          output.write(length and 0xFF)
        }
        else -> {
          output.write(0x80 or 127)
          val longLen = length.toLong()
          for (shift in 56 downTo 0 step 8) {
            output.write(((longLen ushr shift) and 0xFFL).toInt())
          }
        }
      }

      output.write(mask)
      if (length > 0) {
        val masked = ByteArray(length)
        for (i in 0 until length) {
          masked[i] = (payload[offset + i].toInt() xor mask[i and 3].toInt()).toByte()
        }
        output.write(masked)
      }
      output.flush()
    }
  }

  fun readMessage(): ByteArray? {
    var fragmentedBuffer: ByteArrayOutputStream? = null

    while (!closed.get()) {
      val b0 = input.read()
      if (b0 == -1) return null
      val b1 = input.read()
      if (b1 == -1) return null

      val fin = (b0 and 0x80) != 0
      val opcode = b0 and 0x0F
      val masked = (b1 and 0x80) != 0
      var payloadLen = (b1 and 0x7F).toLong()

      if (payloadLen == 126L) {
        val lenBytes = readExact(input, 2) ?: return null
        payloadLen = (((lenBytes[0].toInt() and 0xFF) shl 8) or (lenBytes[1].toInt() and 0xFF)).toLong()
      } else if (payloadLen == 127L) {
        val lenBytes = readExact(input, 8) ?: return null
        var acc = 0L
        for (i in 0 until 8) {
          acc = (acc shl 8) or (lenBytes[i].toLong() and 0xFFL)
        }
        payloadLen = acc
      }

      if (payloadLen < 0 || payloadLen > MAX_FRAME_SIZE_BYTES) {
        throw IOException("WebSocket frame too large: $payloadLen bytes")
      }

      val maskKey = if (masked) (readExact(input, 4) ?: return null) else null
      val payload = if (payloadLen > 0) {
        readExact(input, payloadLen.toInt()) ?: return null
      } else {
        ByteArray(0)
      }

      if (maskKey != null && payload.isNotEmpty()) {
        for (i in payload.indices) {
          payload[i] = (payload[i].toInt() xor maskKey[i and 3].toInt()).toByte()
        }
      }

      when (opcode) {
        OPCODE_CLOSE -> {
          sendClose()
          close()
          return null
        }
        OPCODE_PING -> {
          runCatching { sendPong(payload) }
        }
        OPCODE_PONG -> {
          // Heartbeat acknowledged
        }
        OPCODE_BINARY, OPCODE_TEXT -> {
          if (fin && fragmentedBuffer == null) {
            return payload
          }
          val buf = ByteArrayOutputStream(payload.size.coerceAtLeast(1024))
          buf.write(payload)
          if (fin) return buf.toByteArray()
          fragmentedBuffer = buf
        }
        OPCODE_CONTINUATION -> {
          val buf = fragmentedBuffer ?: throw IOException("Unexpected WebSocket continuation frame")
          buf.write(payload)
          if (fin) {
            val complete = buf.toByteArray()
            fragmentedBuffer = null
            return complete
          }
        }
        else -> Unit
      }
    }
    return null
  }

  override fun close() {
    if (closed.compareAndSet(false, true)) {
      runCatching { output.flush() }
      runCatching { transportSocket.close() }
    }
  }

  companion object {
    private const val OPCODE_CONTINUATION = 0x0
    private const val OPCODE_TEXT = 0x1
    private const val OPCODE_BINARY = 0x2
    private const val OPCODE_CLOSE = 0x8
    private const val OPCODE_PING = 0x9
    private const val OPCODE_PONG = 0xA
    private const val MAX_FRAME_SIZE_BYTES = 16 * 1024 * 1024L
    private const val WS_MAGIC_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
    private const val CHROME_UA =
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val keyRandom = SecureRandom()

    fun connect(
      endpoint: WsEndpoint,
      connectTimeoutMs: Int = 6000,
      streamReadTimeoutMs: Int = 0, // 0 = infinite for long-lived Telegram MTProto tunnels
      useDoh: Boolean = true,
      enableTlsFragment: Boolean = true,
      tlsFragmentSize: Int = 20,
    ): RawWebSocketClient {
      val dialIp = DohResolver.resolveCleanIp(endpoint.connectIp, useDoh = useDoh)
        ?: throw SinkholeDnsException("DNS poisoned or unresolved for ${endpoint.connectIp}")

      if (DohResolver.isSinkholeOrPrivateIp(dialIp)) {
        throw SinkholeDnsException("Rejected ISP sinkhole IP $dialIp for ${endpoint.host}")
      }

      val rawSocket = Socket()
      rawSocket.tcpNoDelay = true
      rawSocket.keepAlive = true
      rawSocket.connect(InetSocketAddress(dialIp, endpoint.port), connectTimeoutMs)
      rawSocket.soTimeout = connectTimeoutMs

      val resolvedIp = rawSocket.inetAddress?.hostAddress ?: dialIp
      val didFragment = endpoint.useTls && enableTlsFragment

      val activeSocket: Socket = if (endpoint.useTls) {
        val underlying = if (enableTlsFragment) {
          FragmentingSocket(rawSocket, chunkSize = tlsFragmentSize, delayMs = 6L)
        } else {
          rawSocket
        }
        val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val sslSocket = sslFactory.createSocket(
          underlying,
          endpoint.sniHost,
          endpoint.port,
          true,
        ) as SSLSocket

        try {
          sslSocket.tcpNoDelay = true
          sslSocket.soTimeout = connectTimeoutMs

          if (endpoint.sniHost.isNotBlank() && !TelegramDcCatalog.isValidIpLiteral(endpoint.sniHost)) {
            val params = sslSocket.sslParameters
            params.serverNames = listOf(SNIHostName(endpoint.sniHost))
            sslSocket.sslParameters = params
          }

          sslSocket.startHandshake()
          sslSocket
        } catch (t: Throwable) {
          runCatching { sslSocket.close() }
          runCatching { rawSocket.close() }
          throw t
        }
      } else {
        rawSocket
      }

      try {
        val input = BufferedInputStream(activeSocket.inputStream, 32 * 1024)
        val output = BufferedOutputStream(activeSocket.outputStream, 32 * 1024)

        val wsKeyBytes = ByteArray(16)
        keyRandom.nextBytes(wsKeyBytes)
        val wsKey = encodeBase64(wsKeyBytes)

        val defaultPort = if (endpoint.useTls) 443 else 80
        val hostHeader = if (endpoint.port == defaultPort) endpoint.host else "${endpoint.host}:${endpoint.port}"
        val request = buildString {
          append("GET ").append(endpoint.path).append(" HTTP/1.1\r\n")
          append("Host: ").append(hostHeader).append("\r\n")
          append("Upgrade: websocket\r\n")
          append("Connection: Upgrade\r\n")
          append("Sec-WebSocket-Key: ").append(wsKey).append("\r\n")
          append("Sec-WebSocket-Version: 13\r\n")
          append("Sec-WebSocket-Protocol: binary\r\n")
          append("Origin: https://web.telegram.org\r\n")
          append("User-Agent: ").append(CHROME_UA).append("\r\n")
          append("\r\n")
        }

        output.write(request.toByteArray(Charsets.US_ASCII))
        output.flush()

        val responseHeader = readHttpResponseHeader(input)
        val lines = responseHeader.split("\r\n")
        val statusLine = lines.firstOrNull().orEmpty()
        val statusCode = parseHttpStatusCode(statusLine)

        val headers = mutableMapOf<String, String>()
        for (i in 1 until lines.size) {
          val colon = lines[i].indexOf(':')
          if (colon > 0) {
            headers[lines[i].substring(0, colon).trim().lowercase()] =
              lines[i].substring(colon + 1).trim()
          }
        }

        if (statusCode != 101) {
          val location = headers["location"]
          throw WebSocketUpgradeException(
            httpStatusCode = statusCode,
            locationHeader = location,
            message = "HTTP $statusCode from ${endpoint.host}${if (location != null) " -> $location" else ""}",
          )
        }

        val acceptHeader = headers["sec-websocket-accept"]
        val expectedAccept = computeAcceptKey(wsKey)
        if (acceptHeader != null && acceptHeader != expectedAccept) {
          throw IOException("Invalid Sec-WebSocket-Accept header from ${endpoint.host}")
        }

        // Switch to infinite (or caller-specified) read timeout for steady-state MTProto streaming
        activeSocket.soTimeout = streamReadTimeoutMs

        return RawWebSocketClient(
          transportSocket = activeSocket,
          input = input,
          output = output,
          endpoint = endpoint,
          connectedAtMillis = System.currentTimeMillis(),
          resolvedRemoteIp = resolvedIp,
          usedTlsFragment = didFragment,
        )
      } catch (t: Throwable) {
        runCatching { activeSocket.close() }
        runCatching { rawSocket.close() }
        throw t
      }
    }

    internal fun computeAcceptKey(wsKey: String): String {
      val sha1 = MessageDigest.getInstance("SHA-1")
        .digest((wsKey + WS_MAGIC_GUID).toByteArray(Charsets.US_ASCII))
      return encodeBase64(sha1)
    }

    private fun encodeBase64(bytes: ByteArray): String {
      return try {
        Base64.encodeToString(bytes, Base64.NO_WRAP)
      } catch (_: Throwable) {
        java.util.Base64.getEncoder().encodeToString(bytes)
      }
    }

    private fun readHttpResponseHeader(input: InputStream): String {
      val out = ByteArrayOutputStream(512)
      var matchState = 0
      while (out.size() < 16_384) {
        val b = input.read()
        if (b == -1) throw EOFException("Unexpected EOF while reading WebSocket handshake response")
        out.write(b)
        matchState = when {
          matchState == 0 && b == '\r'.code -> 1
          matchState == 1 && b == '\n'.code -> 2
          matchState == 2 && b == '\r'.code -> 3
          matchState == 3 && b == '\n'.code -> return out.toString("ISO-8859-1")
          b == '\r'.code -> 1
          else -> 0
        }
      }
      throw IOException("HTTP upgrade response header too large")
    }

    private fun parseHttpStatusCode(statusLine: String): Int {
      val parts = statusLine.trim().split(' ')
      if (parts.size < 2) return -1
      return parts[1].toIntOrNull() ?: -1
    }

    private fun readExact(input: InputStream, count: Int): ByteArray? {
      val buf = ByteArray(count)
      var offset = 0
      while (offset < count) {
        val read = input.read(buf, offset, count - offset)
        if (read == -1) return null
        offset += read
      }
      return buf
    }
  }
}
