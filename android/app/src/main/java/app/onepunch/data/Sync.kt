package app.onepunch.data

import app.onepunch.domain.Refusal
import app.onepunch.domain.UnreadableData
import app.onepunch.domain.Workspace
import app.onepunch.domain.collections
import app.onepunch.domain.readCollections
import app.onepunch.domain.readJson
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.SocketTimeoutException
import java.net.URL
import org.json.JSONObject

private const val CONTRACT = 2
private const val MAX_ANSWER = 32 * 1024 * 1024

/** What the user typed as a base address, or null when it cannot be one. */
fun serverAddress(typed: String): String? {
    val text = typed.trim()
    val address = (if ("://" in text) text else "http://$text").trimEnd('/')
    val url = try {
        URL(address)
    } catch (_: MalformedURLException) {
        return null
    }
    return address.takeIf {
        url.protocol in listOf("http", "https") && url.host.isNotEmpty() && url.host.none(Char::isWhitespace) &&
            url.port in -1..65_535 && url.userInfo == null && url.query == null && url.ref == null
    }
}

/** Sends routines, finished workouts and own exercises. Returns the server's copy. */
fun exchange(server: String, workspace: Workspace): Workspace {
    val base = serverAddress(server) ?: throw Refusal("Confira o endereço do servidor em Ajustes.")
    val health = call("$base/api/health")
    if (health.opt("service") != "onepunch") throw Refusal("Este endereço não é de um servidor do app.")
    val version = health.optInt("version")
    if (version < CONTRACT) throw Refusal("O servidor é de uma versão anterior. Atualize o servidor antes de sincronizar.")
    if (version > CONTRACT) throw Refusal("O servidor é de uma versão mais nova. Atualize o app antes de sincronizar.")
    return readCollections(call("$base/api/sync", workspace.collections().put("contract", CONTRACT)))
}

private fun call(url: String, body: JSONObject? = null): JSONObject {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        if (body != null) {
            val bytes = body.toString().toByteArray()
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
        }
        val status = connection.responseCode
        if (status < 0) throw IOException("not HTTP")
        val answer = (if (status < 400) connection.inputStream else connection.errorStream)?.use(InputStream::limited)
        if (status == 200) return readJson(answer ?: throw UnreadableData("arquivo"))
        throw Refusal(problem(answer) ?: "O servidor respondeu com erro $status.")
    } catch (_: UnreadableData) {
        throw Refusal("A resposta do servidor não pôde ser lida.")
    } catch (_: SocketTimeoutException) {
        throw Refusal("O servidor demorou demais para responder.")
    } catch (_: IOException) {
        throw Refusal("Não foi possível falar com o servidor. Seus dados continuam neste aparelho.")
    } finally {
        connection.disconnect()
    }
}

/** The server explains a refusal in `error`. */
private fun problem(answer: String?): String? = try {
    answer?.let { readJson(it).opt("error") as? String }
} catch (_: UnreadableData) {
    null
}

private fun InputStream.limited(): String {
    val bytes = readUpTo(MAX_ANSWER + 1)
    if (bytes.size > MAX_ANSWER) throw UnreadableData("arquivo")
    return bytes.toString(Charsets.UTF_8)
}

/** Reads at most [limit] bytes, so a wrong file or server cannot fill the memory. */
fun InputStream.readUpTo(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (out.size() < limit) {
        val count = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (count < 0) break
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}
