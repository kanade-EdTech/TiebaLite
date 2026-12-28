package com.huanchengfly.tieba.post.reading

import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** In-process fixtures only. The platform video decoder may request byte ranges. */
internal class LocalMediaServer : Closeable {
    private val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    private val pool = Executors.newFixedThreadPool(5)
    val url = "http://127.0.0.1:${socket.localPort}"
    val requests = AtomicInteger()
    val unblock = CountDownLatch(1)
    @Volatile var mode = Mode.OK
    @Volatile var content = ByteArray(0)
    @Volatile var mime = "video/mp4"

    enum class Mode { OK, HANG, UNAVAILABLE, DISCONNECT }

    init {
        pool.execute {
            try {
                while (!socket.isClosed) {
                    val client = socket.accept()
                    pool.execute {
                        try {
                            client.use { serve(it) }
                        } catch (_: IOException) {
                            // The player cancels obsolete ranges when the user seeks or retries.
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                        }
                    }
                }
            } catch (error: IOException) {
                if (!socket.isClosed) throw error
            }
        }
    }

    private fun serve(client: Socket) {
        client.soTimeout = 5000
        val input = client.getInputStream().bufferedReader(Charsets.US_ASCII)
        val request = input.readLine() ?: return
        var range: String? = null
        while (true) {
            val field = input.readLine() ?: return
            if (field.isEmpty()) break
            if (field.startsWith("Range:", true)) range = field.substringAfter("bytes=")
        }
        val response = mode
        requests.incrementAndGet()
        val output = client.getOutputStream()
        fun header(status: String, length: Int, extra: String = "") {
            output.write(("HTTP/1.1 $status\r\nConnection: close\r\nContent-Type: $mime\r\n" +
                    "Accept-Ranges: bytes\r\nContent-Length: $length\r\n$extra\r\n").toByteArray(Charsets.US_ASCII))
        }
        when (response) {
            Mode.UNAVAILABLE -> return header("503 Service Unavailable", 0)
            Mode.HANG -> {
                unblock.await(35, TimeUnit.SECONDS)
                return header("503 Service Unavailable", 0)
            }
            Mode.DISCONNECT -> {
                header("200 OK", content.size)
                output.write(content, 0, content.size / 2)
                return
            }
            Mode.OK -> Unit
        }
        val data = content
        val start = range?.substringBefore('-')?.toIntOrNull() ?: 0
        val last = (range?.substringAfter('-')?.toIntOrNull() ?: data.lastIndex).coerceAtMost(data.lastIndex)
        if (start !in 0..last) return header("416 Range Not Satisfiable", 0, "Content-Range: bytes */${data.size}\r\n")
        val length = last - start + 1
        if (range == null) header("200 OK", length)
        else header("206 Partial Content", length, "Content-Range: bytes $start-$last/${data.size}\r\n")
        if (!request.startsWith("HEAD ")) output.write(data, start, length)
    }

    override fun close() {
        unblock.countDown()
        socket.close()
        pool.shutdownNow()
    }
}
