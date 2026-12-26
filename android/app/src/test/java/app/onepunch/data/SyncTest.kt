package app.onepunch.data

import app.onepunch.domain.Routine
import app.onepunch.domain.Spec
import app.onepunch.domain.Workspace
import app.onepunch.domain.collections
import app.onepunch.refused
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncTest {
    private val health = """{"ok":true,"service":"onepunch","version":2}"""
    private val here = Workspace(routines = listOf(Routine("r", "Treino A", updatedAt = 5, exercises = listOf(Spec("squat")))))

    /** Answers one request after the other with what the test prepared. */
    private val answers = LinkedBlockingQueue<Pair<Int, String>>()
    private val requests = LinkedBlockingQueue<Pair<String, String>>()
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val address = "127.0.0.1:${server.localPort}"
    private val running = thread(isDaemon = true) {
        while (!server.isClosed) {
            val socket = try { server.accept() } catch (_: java.io.IOException) { break }
            socket.use {
                val input = it.getInputStream()
                fun line() = buildString {
                    while (true) {
                        val byte = input.read()
                        if (byte < 0 || byte == '\n'.code) break
                        if (byte != '\r'.code) append(byte.toChar())
                    }
                }
                val first = line()
                val headers = generateSequence(::line).takeWhile(String::isNotEmpty).toList()
                val length = headers.find { header -> header.startsWith("Content-Length", ignoreCase = true) }?.substringAfter(':')?.trim()?.toInt() ?: 0
                requests += first to String(ByteArray(length) { input.read().toByte() })
                val (status, body) = answers.take()
                val bytes = body.toByteArray()
                it.getOutputStream().write("HTTP/1.1 $status X\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray() + bytes)
            }
        }
    }

    @After
    fun stop() {
        server.close()
        running.join(2000)
    }

    @Test
    fun `an exchange checks the version, then sends and reads the collections`() {
        answers += 200 to health
        answers += 200 to here.collections().put("revision", 3).toString()
        assertEquals(here, exchange(address, here))
        assertEquals("GET /api/health HTTP/1.1", requests.take().first)
        val (line, body) = requests.take()
        assertEquals("POST /api/sync HTTP/1.1", line)
        assertEquals(setOf("contract", "routines", "workouts", "exercises"), JSONObject(body).keys().asSequence().toSet())
        assertEquals(2, JSONObject(body).getInt("contract"))
    }

    @Test
    fun `problems are explained`() {
        fun answered(message: String, vararg prepared: Pair<Int, String>) {
            answers += prepared
            refused(message) { exchange(address, here) }
            assertTrue(answers.isEmpty())
        }
        answered("versão anterior", 200 to health.replace("2", "1"))
        answered("mais nova", 200 to health.replace("2", "3"))
        answered("não é de um servidor", 200 to """{"service":"outro"}""")
        answered("Conflito", 200 to health, 409 to """{"error":"Conflito."}""")
        answered("erro 500", 200 to health, 500 to "")
        answered("erro 301", 301 to "")
        answered("não pôde ser lida", 200 to "<html>")
        answered("não reconhecidos", 200 to health, 200 to """{"routines":"x","workouts":[]}""")
        server.close()
        refused("Seus dados continuam") { exchange(address, here) }
        refused("endereço") { exchange(" ", here) }
    }

    @Test
    fun `an address can be typed the short way`() {
        assertEquals("http://192.168.0.4:8097", serverAddress(" 192.168.0.4:8097/ "))
        assertEquals("https://treino.casa.lan/app", serverAddress("https://treino.casa.lan/app/"))
        for (wrong in listOf("", "http://", "ftp://casa", "casa:99999", "casa:porta", "http://eu:senha@casa", "http://casa?x=1", "minha casa"))
            assertNull(wrong, serverAddress(wrong))
    }
}
