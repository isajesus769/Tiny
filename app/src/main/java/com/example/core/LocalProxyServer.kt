package com.example.core

import com.example.data.LogLevel
import com.example.data.ProxyConfig
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/**
 * Real local SOCKS5 + Direct MTProto proxy server.
 *
 * Fixes bidirectional teardown (closing either end immediately closes both peers so
 * Telegram never hangs on "Connecting..."), patches SOCKS5 obfuscated2 dc_id=0 in-place
 * via AES-CTR XOR, runs 25s RFC 6455 Ping keepalives, and routes through DoH,
 * TLS-Fragmentation, WS:80 fallback, or Cloudflare Workers.
 */
class LocalProxyServer(
  private val config: ProxyConfig,
) {
  private val running = AtomicBoolean(false)
  private var serverSocket: ServerSocket? = null
  private var serverScope: CoroutineScope? = null
  private var wsPool: WsConnectionPool? = null
  private var acceptJob: Job? = null

  fun start() {
    if (!running.compareAndSet(false, true)) return

    ProxyRuntimeRegistry.markStarting(config)

    try {
      val bindAddress = InetAddress.getByName(config.bindHost)
      val socket = ServerSocket()
      socket.reuseAddress = true
      socket.bind(InetSocketAddress(bindAddress, config.port), 128)
      serverSocket = socket

      val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
      serverScope = scope
      val pool = WsConnectionPool(config, scope)
      wsPool = pool

      ProxyRuntimeRegistry.markRunning(config, scope)
      val bypassFlags = buildList {
        if (config.enableDoh) add("DoH")
        if (config.enableTlsFragment) add("TLS-Frag(${config.tlsFragmentSize}B)")
        if (config.enablePlainWs80Fallback) add("WS:80")
      }.joinToString("+")

      ProxyRuntimeRegistry.log(
        level = LogLevel.INFO,
        dcTag = null,
        message = "Listening ${config.bindHost}:${config.port} | ${config.routingMode.name} [$bypassFlags]",
      )

      pool.prewarmDefaultDcs()

      acceptJob = scope.launch {
        while (isActive && running.get()) {
          val client = try {
            socket.accept()
          } catch (e: IOException) {
            if (running.get()) {
              ProxyRuntimeRegistry.log(LogLevel.WARN, null, "Accept interrupted: ${e.message}")
            }
            break
          }
          launch {
            handleClient(client, pool)
          }
        }
      }
    } catch (t: Throwable) {
      running.set(false)
      runCatching { serverSocket?.close() }
      serverSocket = null
      ProxyRuntimeRegistry.markError("Bind failed on ${config.bindHost}:${config.port}: ${t.message}")
      throw t
    }
  }

  fun stop() {
    if (!running.compareAndSet(false, false) && !running.compareAndSet(true, false)) {
      ProxyRuntimeRegistry.markStopped()
      return
    }
    running.set(false)

    ProxyRuntimeRegistry.log(LogLevel.INFO, null, "Stopping Tiny proxy server...")
    runCatching { serverSocket?.close() }
    serverSocket = null
    runCatching { wsPool?.closeAll() }
    wsPool = null
    runCatching { acceptJob?.cancel() }
    acceptJob = null
    runCatching { serverScope?.cancel() }
    serverScope = null
    ProxyRuntimeRegistry.markStopped()
  }

  private suspend fun handleClient(client: Socket, pool: WsConnectionPool) {
    ProxyRuntimeRegistry.onConnectionOpened()
    try {
      client.tcpNoDelay = true
      client.soTimeout = 20_000

      val input = BufferedInputStream(client.getInputStream(), 32 * 1024)
      val output = client.getOutputStream()

      // Peek 2 bytes to accurately distinguish SOCKS5 (0x05 + valid method count) from MTProto
      input.mark(4)
      val b0 = input.read()
      if (b0 == -1) return
      val b1 = input.read()
      input.reset()

      val looksLikeSocks5 = b0 == SOCKS5_VERSION && b1 in 1..16
      if (looksLikeSocks5) {
        handleSocks5Client(client, input, output, pool)
      } else {
        handleDirectMtprotoClient(client, input, output, pool)
      }
    } catch (_: IOException) {
      // Normal client disconnect
    } catch (t: Throwable) {
      ProxyRuntimeRegistry.log(
        LogLevel.WARN,
        null,
        "Client handler error: ${t.message ?: t.javaClass.simpleName}",
      )
    } finally {
      runCatching { client.close() }
      ProxyRuntimeRegistry.onConnectionClosed()
    }
  }

  private suspend fun handleSocks5Client(
    client: Socket,
    input: BufferedInputStream,
    output: OutputStream,
    pool: WsConnectionPool,
  ) {
    val target = performSocks5Handshake(input, output) ?: return
    val isTelegramTarget = TelegramDcCatalog.isTelegramIp(target.host)

    if (!isTelegramTarget) {
      if (config.enableTcpFallback) {
        ProxyRuntimeRegistry.log(
          LogLevel.INFO,
          "TCP",
          "Direct passthrough -> ${target.host}:${target.port}",
        )
        bridgeDirectTcp(client, input, output, target.host, target.port, initialPacket = null)
      } else {
        ProxyRuntimeRegistry.log(
          LogLevel.WARN,
          "BLOCK",
          "Non-Telegram target ${target.host}:${target.port} dropped",
        )
      }
      return
    }

    val initBuf = ByteArray(MtprotoObfuscated2.INIT_PACKET_SIZE)
    val initRead = readUpTo(input, initBuf, MtprotoObfuscated2.INIT_PACKET_SIZE)
    if (initRead <= 0) return

    val inspected = if (initRead == MtprotoObfuscated2.INIT_PACKET_SIZE) {
      MtprotoObfuscated2.inspect(initBuf, secretHex = null)
    } else {
      null
    }

    val ipDc = TelegramDcCatalog.inferDcFromIp(target.host)
    val resolvedDc = when {
      inspected != null && inspected.dcId in 1..5 -> inspected.dcId
      ipDc != null -> ipDc
      else -> 2
    }
    val isMedia = inspected?.isMedia ?: false
    val dcTag = if (isMedia) "DC${resolvedDc}m" else "DC$resolvedDc"

    if (inspected == null) {
      if (config.enableTcpFallback) {
        ProxyRuntimeRegistry.log(
          LogLevel.WARN,
          dcTag,
          "Non-obfuscated2 stream to ${target.host}:${target.port} -> TCP fallback",
        )
        bridgeDirectTcp(
          client = client,
          clientInput = input,
          clientOutput = output,
          host = target.host,
          port = target.port,
          initialPacket = initBuf.copyOf(initRead),
        )
      }
      return
    }

    // Patch bytes 60..61 in-place if Telegram Android sent dc_id = 0 in SOCKS5 mode
    val outboundInit = if (inspected.rawSignedDcId == 0) {
      ProxyRuntimeRegistry.log(
        LogLevel.INFO,
        dcTag,
        "SOCKS5 -> ${target.host}:${target.port} (${inspected.transportTag.label}, DC-Patched 0->$resolvedDc)",
      )
      MtprotoObfuscated2.patchInitDcId(
        initPacket = initBuf,
        currentRawSignedDc = 0,
        newDcId = resolvedDc,
        isMedia = isMedia,
      )
    } else {
      ProxyRuntimeRegistry.log(
        LogLevel.INFO,
        dcTag,
        "SOCKS5 -> ${target.host}:${target.port} (${inspected.transportTag.label})",
      )
      initBuf
    }

    val wsClient = try {
      pool.acquire(resolvedDc, isMedia)
    } catch (t: Throwable) {
      if (config.enableTcpFallback) {
        ProxyRuntimeRegistry.log(
          LogLevel.WARN,
          dcTag,
          "WSS unavailable (${t.message}), trying TCP fallback ${target.host}:${target.port}",
        )
        bridgeDirectTcp(
          client = client,
          clientInput = input,
          clientOutput = output,
          host = target.host,
          port = target.port,
          initialPacket = initBuf,
        )
      } else {
        ProxyRuntimeRegistry.log(LogLevel.ERROR, dcTag, "Tunnel failed: ${t.message}")
      }
      return
    }

    ProxyRuntimeRegistry.onWsTunnelEstablished()
    client.soTimeout = 0
    wsClient.use { ws ->
      ws.sendBinary(outboundInit, 0, initRead)
      ProxyRuntimeRegistry.addBytesUp(initRead.toLong())
      bridgeSocketAndWebSocket(client, input, output, ws, translator = null)
    }
  }

  private suspend fun handleDirectMtprotoClient(
    client: Socket,
    input: BufferedInputStream,
    output: OutputStream,
    pool: WsConnectionPool,
  ) {
    val initBuf = readExactBytes(input, MtprotoObfuscated2.INIT_PACKET_SIZE) ?: return
    val inspected = MtprotoObfuscated2.inspect(initBuf, secretHex = config.mtprotoSecret)
    if (inspected == null) {
      ProxyRuntimeRegistry.log(
        LogLevel.WARN,
        "MTProto",
        "Rejected invalid MTProto handshake or mismatched secret",
      )
      return
    }

    val resolvedDc = if (inspected.dcId in 1..5) inspected.dcId else 2
    val isMedia = inspected.isMedia
    val dcTag = if (isMedia) "DC${resolvedDc}m" else "DC$resolvedDc"

    ProxyRuntimeRegistry.log(
      LogLevel.INFO,
      dcTag,
      "MTProto Direct (${inspected.transportTag.label}, secret=${inspected.usedSecret})",
    )

    val translator = if (inspected.usedSecret) {
      MtprotoObfuscated2.createSecretTranslator(
        clientInit = initBuf,
        secretHex = config.mtprotoSecret,
        targetDcId = resolvedDc,
        isMedia = isMedia,
        tag = inspected.transportTag,
      )
    } else {
      null
    }

    val wsClient = try {
      pool.acquire(resolvedDc, isMedia)
    } catch (t: Throwable) {
      ProxyRuntimeRegistry.log(LogLevel.ERROR, dcTag, "MTProto WSS tunnel failed: ${t.message}")
      return
    }

    ProxyRuntimeRegistry.onWsTunnelEstablished()
    client.soTimeout = 0
    wsClient.use { ws ->
      val firstFrame = translator?.upstreamInitPacket ?: initBuf
      ws.sendBinary(firstFrame, 0, firstFrame.size)
      ProxyRuntimeRegistry.addBytesUp(firstFrame.size.toLong())
      bridgeSocketAndWebSocket(client, input, output, ws, translator = translator)
    }
  }

  private suspend fun bridgeSocketAndWebSocket(
    client: Socket,
    clientInput: InputStream,
    clientOutput: OutputStream,
    ws: RawWebSocketClient,
    translator: MtprotoStreamTranslator?,
  ) {
    val scope = serverScope ?: return

    // Keep idle WebSocket tunnels alive through mobile NATs & DPI boxes
    val keepAliveJob = scope.launch(Dispatchers.IO) {
      while (isActive && ws.isOpen && !client.isClosed) {
        delay(WS_PING_INTERVAL_MS)
        if (!ws.isOpen || client.isClosed) break
        runCatching { ws.sendPing() }.onFailure { break }
      }
    }

    val upstreamJob = scope.launch(Dispatchers.IO) {
      val buffer = ByteArray(16 * 1024)
      try {
        while (isActive && ws.isOpen && !client.isClosed) {
          val read = clientInput.read(buffer)
          if (read <= 0) break
          if (translator != null) {
            val translated = translator.clientToUpstream(buffer, 0, read)
            if (translated.isNotEmpty()) {
              ws.sendBinary(translated, 0, translated.size)
            }
          } else {
            ws.sendBinary(buffer, 0, read)
          }
          ProxyRuntimeRegistry.addBytesUp(read.toLong())
        }
      } catch (_: IOException) {
        // Client closed or reset
      } finally {
        keepAliveJob.cancel()
        ws.sendClose()
        ws.close()
        runCatching { client.close() }
      }
    }

    val downstreamJob = scope.launch(Dispatchers.IO) {
      try {
        while (isActive && ws.isOpen && !client.isClosed) {
          val frame = ws.readMessage() ?: break
          if (frame.isEmpty()) continue
          val outBytes = if (translator != null) {
            translator.upstreamToClient(frame, 0, frame.size)
          } else {
            frame
          }
          if (outBytes.isNotEmpty()) {
            clientOutput.write(outBytes)
            clientOutput.flush()
            ProxyRuntimeRegistry.addBytesDown(outBytes.size.toLong())
          }
        }
      } catch (_: IOException) {
        // Upstream WebSocket closed or reset
      } finally {
        keepAliveJob.cancel()
        runCatching { clientOutput.flush() }
        // CRITICAL: Close local client socket immediately so upstreamJob unblocks and
        // Telegram receives TCP FIN instead of hanging indefinitely on "Connecting..."
        runCatching { client.close() }
        ws.close()
      }
    }

    joinAll(upstreamJob, downstreamJob)
    keepAliveJob.cancel()
  }

  private suspend fun bridgeDirectTcp(
    client: Socket,
    clientInput: InputStream,
    clientOutput: OutputStream,
    host: String,
    port: Int,
    initialPacket: ByteArray?,
  ) {
    val scope = serverScope ?: return
    val upstream = Socket()
    try {
      upstream.tcpNoDelay = true
      upstream.connect(InetSocketAddress(host, port), 6000)
      ProxyRuntimeRegistry.onTcpFallbackEstablished()
      client.soTimeout = 0

      val upOut = upstream.getOutputStream()
      val upIn = upstream.getInputStream()

      if (initialPacket != null && initialPacket.isNotEmpty()) {
        upOut.write(initialPacket)
        upOut.flush()
        ProxyRuntimeRegistry.addBytesUp(initialPacket.size.toLong())
      }

      val c2s = scope.launch(Dispatchers.IO) {
        val buf = ByteArray(16 * 1024)
        try {
          while (isActive) {
            val n = clientInput.read(buf)
            if (n <= 0) break
            upOut.write(buf, 0, n)
            upOut.flush()
            ProxyRuntimeRegistry.addBytesUp(n.toLong())
          }
        } catch (_: IOException) {
        } finally {
          runCatching { upstream.close() }
          runCatching { client.close() }
        }
      }

      val s2c = scope.launch(Dispatchers.IO) {
        val buf = ByteArray(16 * 1024)
        try {
          while (isActive) {
            val n = upIn.read(buf)
            if (n <= 0) break
            clientOutput.write(buf, 0, n)
            clientOutput.flush()
            ProxyRuntimeRegistry.addBytesDown(n.toLong())
          }
        } catch (_: IOException) {
        } finally {
          runCatching { client.close() }
          runCatching { upstream.close() }
        }
      }

      joinAll(c2s, s2c)
    } catch (t: Throwable) {
      ProxyRuntimeRegistry.log(LogLevel.WARN, "TCP", "Fallback failed ($host:$port): ${t.message}")
    } finally {
      runCatching { upstream.close() }
      runCatching { client.close() }
    }
  }

  private data class SocksTarget(val host: String, val port: Int)

  private fun performSocks5Handshake(input: InputStream, output: OutputStream): SocksTarget? {
    val ver = input.read()
    if (ver != SOCKS5_VERSION) return null
    val nMethods = input.read()
    if (nMethods <= 0) return null
    val methods = readExactBytes(input, nMethods) ?: return null

    val supportsNoAuth = methods.any { it.toInt() == 0x00 }
    val supportsUserPass = methods.any { it.toInt() == 0x02 }

    when {
      supportsNoAuth -> {
        output.write(byteArrayOf(0x05, 0x00))
        output.flush()
      }
      supportsUserPass -> {
        output.write(byteArrayOf(0x05, 0x02))
        output.flush()
        val authVer = input.read()
        if (authVer != 0x01) return null
        val uLen = input.read()
        if (uLen < 0) return null
        if (uLen > 0) readExactBytes(input, uLen) ?: return null
        val pLen = input.read()
        if (pLen < 0) return null
        if (pLen > 0) readExactBytes(input, pLen) ?: return null
        output.write(byteArrayOf(0x01, 0x00))
        output.flush()
      }
      else -> {
        output.write(byteArrayOf(0x05, 0xFF.toByte()))
        output.flush()
        return null
      }
    }

    val reqHeader = readExactBytes(input, 4) ?: return null
    if (reqHeader[0].toInt() != SOCKS5_VERSION || reqHeader[1].toInt() != 0x01) {
      output.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
      output.flush()
      return null
    }

    val host = when (reqHeader[3].toInt() and 0xFF) {
      0x01 -> {
        val ipBytes = readExactBytes(input, 4) ?: return null
        InetAddress.getByAddress(ipBytes).hostAddress ?: return null
      }
      0x03 -> {
        val len = input.read()
        if (len <= 0) return null
        val domainBytes = readExactBytes(input, len) ?: return null
        String(domainBytes, Charsets.US_ASCII)
      }
      0x04 -> {
        val ipBytes = readExactBytes(input, 16) ?: return null
        InetAddress.getByAddress(ipBytes).hostAddress ?: return null
      }
      else -> {
        output.write(byteArrayOf(0x05, 0x08, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
        output.flush()
        return null
      }
    }

    val portBytes = readExactBytes(input, 2) ?: return null
    val port = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)

    output.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
    output.flush()

    return SocksTarget(host, port)
  }

  private fun readExactBytes(input: InputStream, count: Int): ByteArray? {
    val buf = ByteArray(count)
    var off = 0
    while (off < count) {
      val n = input.read(buf, off, count - off)
      if (n == -1) return null
      off += n
    }
    return buf
  }

  private fun readUpTo(input: InputStream, buf: ByteArray, maxBytes: Int): Int {
    var total = 0
    while (total < maxBytes) {
      val n = input.read(buf, total, maxBytes - total)
      if (n == -1) break
      total += n
    }
    return total
  }

  companion object {
    private const val SOCKS5_VERSION = 0x05
    private const val WS_PING_INTERVAL_MS = 25_000L
  }
}
