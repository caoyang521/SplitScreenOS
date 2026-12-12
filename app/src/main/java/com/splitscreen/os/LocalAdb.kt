package com.splitscreen.os

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.charset.Charset
import java.util.zip.CRC32

/**
 * 极简 ADB 协议客户端：连接车机本地的 adbd（127.0.0.1:5555），用 shell 身份执行命令。
 *
 * 为什么需要它：普通应用没有权限写 Settings.Global 或调 am stack resize，
 * 但 adbd 的 shell 身份有。应用内嵌一个 ADB 客户端连本地 adbd，就能以 shell 权限执行
 * `settings put` / `am stack resize` 等命令，实现「强制分屏」而不需要 WRITE_SECURE_SETTINGS。
 *
 * 前置：车机已开启 adbd 监听（电脑执行一次 adb tcpip 5555，或车机开无线调试），
 * 且 adbd 对本机已授权（ro.adb.secure=0 或曾配对过）。未实现 AUTH 签名，
 * 遇到 adbd 要求授权会直接抛错。
 */
class LocalAdb private constructor(private val socket: Socket) {

    private val inp: InputStream = BufferedInputStream(socket.getInputStream())
    private val out: OutputStream = BufferedOutputStream(socket.getOutputStream())

    init {
        handshake()
    }

    @Throws(IOException::class)
    fun exec(command: String, timeoutMs: Int): String {
        send(CMD_OPEN, 1, 0, ("shell:$command\u0000").toByteArray(UTF8))
        val buf = ByteArrayOutputStream()
        val deadline = System.currentTimeMillis() + timeoutMs
        var localId = 0
        while (true) {
            val remain = deadline - System.currentTimeMillis()
            if (remain <= 0) throw IOException("ADB exec 超时: $command")
            socket.soTimeout = remain.coerceAtMost(3000).toInt()
            try {
                val p = readPacket()
                if (p.cmd == CMD_OKAY && p.arg1 == 1 && localId == 0) {
                    localId = p.arg0
                } else if (p.cmd == CMD_WRTE && p.arg1 == 1) {
                    buf.write(p.data, 0, p.data.size)
                    send(CMD_OKAY, p.arg1, p.arg0, EMPTY)
                } else if (p.cmd == CMD_CLSE && p.arg1 == 1) {
                    send(CMD_CLSE, p.arg1, p.arg0, EMPTY)
                    return String(buf.toByteArray(), UTF8)
                }
            } catch (_: SocketTimeoutException) {
                // 继续等
            }
        }
    }

    fun close() {
        try {
            socket.close()
        } catch (_: Throwable) {
        }
    }

    @Throws(IOException::class)
    private fun handshake() {
        socket.soTimeout = 5000
        send(CMD_CNXN, A_VERSION, HOST_MAX_PAYLOAD, "host::\u0000".toByteArray(ASCII))
        val p = readPacket()
        if (p.cmd == CMD_AUTH) {
            throw IOException("车机要求 ADB 授权（未实现 AUTH）")
        }
        if (p.cmd != CMD_CNXN) {
            throw IOException("ADB 握手异常: ${p.cmd}")
        }
        socket.soTimeout = 0
    }

    @Synchronized
    @Throws(IOException::class)
    private fun send(cmd: String, arg0: Int, arg1: Int, data: ByteArray) {
        out.write(cmd.toByteArray(ASCII))
        writeLeInt(arg0)
        writeLeInt(arg1)
        writeLeInt(data.size)
        writeLeInt(crc32(data).toInt())
        writeLeInt(cmdWord(cmd) xor (-1))
        if (data.isNotEmpty()) out.write(data)
        out.flush()
    }

    @Throws(IOException::class)
    private fun writeLeInt(v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }

    @Throws(IOException::class)
    private fun readPacket(): Packet {
        val header = readFully(24)
        val cmd = String(header, 0, 4, ASCII)
        val arg0 = leInt(header, 4)
        val arg1 = leInt(header, 8)
        val len = leInt(header, 12)
        if (len < 0 || len > MAX_PACKET_BYTES) throw IOException("非法 ADB 包长: $len")
        return Packet(cmd, arg0, arg1, if (len > 0) readFully(len) else EMPTY)
    }

    @Throws(IOException::class)
    private fun readFully(n: Int): ByteArray {
        val b = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = inp.read(b, off, n - off)
            if (r < 0) throw EOFException("车机断开 ADB 连接")
            off += r
        }
        return b
    }

    private class Packet(val cmd: String, val arg0: Int, val arg1: Int, val data: ByteArray)

    companion object {
        private const val A_VERSION = 0x01000000
        private const val HOST_MAX_PAYLOAD = 65536
        private const val MAX_PACKET_BYTES = 1024 * 1024

        private const val CMD_CNXN = "CNXN"
        private const val CMD_AUTH = "AUTH"
        private const val CMD_OPEN = "OPEN"
        private const val CMD_OKAY = "OKAY"
        private const val CMD_WRTE = "WRTE"
        private const val CMD_CLSE = "CLSE"

        private val ASCII: Charset = Charset.forName("US-ASCII")
        private val UTF8: Charset = Charset.forName("UTF-8")
        private val EMPTY = ByteArray(0)

        @JvmStatic
        @Throws(IOException::class)
        fun connect(host: String, port: Int, timeoutMs: Int): LocalAdb {
            val s = Socket()
            try {
                s.connect(InetSocketAddress(host, port), timeoutMs)
                s.tcpNoDelay = true
                return LocalAdb(s)
            } catch (t: Throwable) {
                try {
                    s.close()
                } catch (_: Throwable) {
                }
                if (t is IOException) throw t
                throw IOException(t)
            }
        }

        private fun leInt(b: ByteArray, off: Int): Int =
            (b[off].toInt() and 0xFF) or
                ((b[off + 1].toInt() and 0xFF) shl 8) or
                ((b[off + 2].toInt() and 0xFF) shl 16) or
                ((b[off + 3].toInt() and 0xFF) shl 24)

        private fun cmdWord(cmd: String): Int {
            val b = cmd.toByteArray(ASCII)
            return (b[0].toInt() and 0xFF) or
                ((b[1].toInt() and 0xFF) shl 8) or
                ((b[2].toInt() and 0xFF) shl 16) or
                ((b[3].toInt() and 0xFF) shl 24)
        }

        private fun crc32(data: ByteArray): Long {
            val c = CRC32()
            c.update(data)
            return c.value
        }
    }
}
