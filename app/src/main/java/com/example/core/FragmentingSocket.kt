package com.example.core

import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Wraps a connected TCP Socket so that the initial TLS Handshake record (ClientHello,
 * record type 0x16) is fragmented into tiny TCP segments with brief inter-chunk delays.
 * This defeats SNI-inspecting DPI appliances while leaving all post-handshake traffic
 * at full zero-overhead speed.
 */
class FragmentingSocket(
  private val delegate: Socket,
  private val chunkSize: Int = 20,
  private val delayMs: Long = 6L,
) : Socket() {

  private val wrappedOutput: OutputStream by lazy {
    FragmentingOutputStream(delegate.getOutputStream(), chunkSize.coerceIn(8, 128), delayMs)
  }

  override fun getInputStream(): InputStream = delegate.getInputStream()
  override fun getOutputStream(): OutputStream = wrappedOutput
  override fun getInetAddress(): InetAddress? = delegate.inetAddress
  override fun getLocalAddress(): InetAddress = delegate.localAddress
  override fun getPort(): Int = delegate.port
  override fun getLocalPort(): Int = delegate.localPort
  override fun getRemoteSocketAddress(): SocketAddress? = delegate.remoteSocketAddress
  override fun getLocalSocketAddress(): SocketAddress? = delegate.localSocketAddress
  override fun setTcpNoDelay(on: Boolean) { delegate.tcpNoDelay = on }
  override fun getTcpNoDelay(): Boolean = delegate.tcpNoDelay
  override fun setSoLinger(on: Boolean, linger: Int) { delegate.setSoLinger(on, linger) }
  override fun getSoLinger(): Int = delegate.soLinger
  override fun setSoTimeout(timeout: Int) { delegate.soTimeout = timeout }
  override fun getSoTimeout(): Int = delegate.soTimeout
  override fun setSendBufferSize(size: Int) { delegate.sendBufferSize = size }
  override fun getSendBufferSize(): Int = delegate.sendBufferSize
  override fun setReceiveBufferSize(size: Int) { delegate.receiveBufferSize = size }
  override fun getReceiveBufferSize(): Int = delegate.receiveBufferSize
  override fun setKeepAlive(on: Boolean) { delegate.keepAlive = on }
  override fun getKeepAlive(): Boolean = delegate.keepAlive
  override fun setTrafficClass(tc: Int) { delegate.trafficClass = tc }
  override fun getTrafficClass(): Int = delegate.trafficClass
  override fun setReuseAddress(on: Boolean) { delegate.reuseAddress = on }
  override fun getReuseAddress(): Boolean = delegate.reuseAddress
  override fun shutdownInput() { delegate.shutdownInput() }
  override fun shutdownOutput() { delegate.shutdownOutput() }
  override fun isConnected(): Boolean = delegate.isConnected
  override fun isBound(): Boolean = delegate.isBound
  override fun isClosed(): Boolean = delegate.isClosed
  override fun isInputShutdown(): Boolean = delegate.isInputShutdown
  override fun isOutputShutdown(): Boolean = delegate.isOutputShutdown
  override fun close() { delegate.close() }
}

internal class FragmentingOutputStream(
  out: OutputStream,
  private val chunkSize: Int,
  private val delayMs: Long,
) : FilterOutputStream(out) {

  private val clientHelloFragmented = AtomicBoolean(false)

  override fun write(b: Int) {
    out.write(b)
  }

  override fun write(b: ByteArray, off: Int, len: Int) {
    if (len <= 0) return

    // Only fragment the very first TLS Handshake record (0x16 = Handshake, version 0x03 0x01..0x04)
    val isTlsHandshake = len > chunkSize &&
      b[off] == 0x16.toByte() &&
      b[off + 1] == 0x03.toByte()

    if (isTlsHandshake && clientHelloFragmented.compareAndSet(false, true)) {
      var cursor = off
      val end = off + len
      while (cursor < end) {
        val partLen = minOf(chunkSize, end - cursor)
        out.write(b, cursor, partLen)
        out.flush()
        cursor += partLen
        if (cursor < end && delayMs > 0L) {
          try {
            Thread.sleep(delayMs)
          } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
          }
        }
      }
      return
    }

    out.write(b, off, len)
  }
}
