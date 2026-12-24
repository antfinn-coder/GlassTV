package com.glasstv.launcher

import android.content.Context
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher

class AdbClient(private val context: Context) {

    companion object {
        private const val CMD_AUTH = 0x48545541
        private const val CMD_CNXN = 0x4e584e43
        private const val CMD_OPEN = 0x4e45504f
        private const val CMD_OKAY = 0x59414b4f
        private const val CMD_CLSE = 0x45534c43
        private const val CMD_WRTE = 0x45545257

        private const val AUTH_TYPE_TOKEN = 1
        private const val AUTH_TYPE_SIGNATURE = 2
        private const val AUTH_TYPE_RSAPUBLICKEY = 3

        private const val VERSION = 0x01000000
        private const val MAX_PAYLOAD = 256 * 1024
        private const val PREFS_KEY = "glasstv_adb_rsa"
    }

    private data class AdbPacket(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val data: ByteArray
    )

    fun executeShellCommands(
        host: String,
        commands: List<String>,
        port: Int = 5555,
        onProgress: ((String) -> Unit)? = null
    ): List<Pair<String, String>> {
        val keyPair = getOrCreateKeyPair()
        val results = mutableListOf<Pair<String, String>>()

        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), 8000)
            socket.soTimeout = 35000

            val input = DataInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            sendPacket(output, CMD_CNXN, VERSION, MAX_PAYLOAD, "host::glasstv-companion\u0000".toByteArray())

            var sentPublicKey = false
            while (true) {
                val pkt = readPacket(input)
                if (pkt.command == CMD_CNXN) {
                    break
                } else if (pkt.command == CMD_AUTH && pkt.arg0 == AUTH_TYPE_TOKEN) {
                    if (!sentPublicKey) {
                        val sig = signToken(keyPair.private as RSAPrivateKey, pkt.data)
                        sendPacket(output, CMD_AUTH, AUTH_TYPE_SIGNATURE, 0, sig)
                        sentPublicKey = true
                    } else {
                        onProgress?.invoke("Tap 'Allow USB debugging' on your TV screen...")
                        val pubBytes = encodeAdbPublicKey(keyPair.public as RSAPublicKey, "glasstv@phone")
                        sendPacket(output, CMD_AUTH, AUTH_TYPE_RSAPUBLICKEY, 0, pubBytes)
                    }
                }
            }

            socket.soTimeout = 12000
            var localId = 10

            for (cmd in commands) {
                localId++
                onProgress?.invoke(cmd)
                val dest = "shell:$cmd\u0000".toByteArray(Charsets.UTF_8)
                sendPacket(output, CMD_OPEN, localId, 0, dest)

                val outBuffer = ByteArrayOutputStream()
                var remoteId = 0

                while (true) {
                    val pkt = readPacket(input)
                    when (pkt.command) {
                        CMD_OKAY -> {
                            if (pkt.arg1 == localId) {
                                remoteId = pkt.arg0
                            }
                        }
                        CMD_WRTE -> {
                            if (pkt.arg1 == localId) {
                                remoteId = pkt.arg0
                                outBuffer.write(pkt.data)
                                sendPacket(output, CMD_OKAY, localId, remoteId, ByteArray(0))
                            }
                        }
                        CMD_CLSE -> {
                            if (pkt.arg1 == localId) {
                                sendPacket(output, CMD_CLSE, localId, pkt.arg0, ByteArray(0))
                                break
                            }
                        }
                    }
                }
                results.add(cmd to outBuffer.toString("UTF-8").trim())
            }
        }
        return results
    }

    private fun sendPacket(out: OutputStream, command: Int, arg0: Int, arg1: Int, data: ByteArray) {
        var checksum = 0
        for (b in data) {
            checksum += (b.toInt() and 0xFF)
        }
        val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(command)
        header.putInt(arg0)
        header.putInt(arg1)
        header.putInt(data.size)
        header.putInt(checksum)
        header.putInt(command xor -1)
        out.write(header.array())
        if (data.isNotEmpty()) {
            out.write(data)
        }
        out.flush()
    }

    private fun readPacket(input: DataInputStream): AdbPacket {
        val headerBytes = ByteArray(24)
        input.readFully(headerBytes)
        val buf = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
        val command = buf.int
        val arg0 = buf.int
        val arg1 = buf.int
        val length = buf.int
        buf.int
        buf.int

        val data = if (length > 0) {
            ByteArray(length).also { input.readFully(it) }
        } else {
            ByteArray(0)
        }
        return AdbPacket(command, arg0, arg1, data)
    }

    private fun getOrCreateKeyPair(): KeyPair {
        val prefs = context.getSharedPreferences(PREFS_KEY, Context.MODE_PRIVATE)
        val privB64 = prefs.getString("priv", null)
        val pubB64 = prefs.getString("pub", null)
        if (privB64 != null && pubB64 != null) {
            try {
                val kf = KeyFactory.getInstance("RSA")
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(Base64.decode(privB64, Base64.NO_WRAP)))
                val pub = kf.generatePublic(X509EncodedKeySpec(Base64.decode(pubB64, Base64.NO_WRAP)))
                return KeyPair(pub, priv)
            } catch (_: Exception) {
            }
        }
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val kp = kpg.generateKeyPair()
        prefs.edit()
            .putString("priv", Base64.encodeToString(kp.private.encoded, Base64.NO_WRAP))
            .putString("pub", Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP))
            .apply()
        return kp
    }

    private fun signToken(privateKey: RSAPrivateKey, token: ByteArray): ByteArray {
        val sha1Prefix = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
        )
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, privateKey)
        return cipher.doFinal(sha1Prefix + token)
    }

    private fun encodeAdbPublicKey(publicKey: RSAPublicKey, label: String): ByteArray {
        val modulus = publicKey.modulus
        val r32 = BigInteger.ONE.shiftLeft(32)
        val n0 = modulus.mod(r32)
        val n0inv = r32.subtract(n0.modInverse(r32)).toLong().toInt()
        val rr = BigInteger.ONE.shiftLeft(4096).mod(modulus)
        val mask = BigInteger.valueOf(0xFFFFFFFFL)

        val buf = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(64)
        buf.putInt(n0inv)
        for (i in 0 until 64) {
            buf.putInt(modulus.shiftRight(i * 32).and(mask).toLong().toInt())
        }
        for (i in 0 until 64) {
            buf.putInt(rr.shiftRight(i * 32).and(mask).toLong().toInt())
        }
        buf.putInt(publicKey.publicExponent.toInt())

        val b64 = Base64.encodeToString(buf.array(), Base64.NO_WRAP)
        return "$b64 $label\u0000".toByteArray(Charsets.UTF_8)
    }
}
