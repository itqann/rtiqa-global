package com.rtiqa.mobile.data.tutor

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Only this unmodified public Qwen artifact can reach the GGUF parser. */
internal const val MODEL_URL = "https://huggingface.co/Qwen/Qwen3-0.6B-GGUF/resolve/1eaf4d9657fe65ad10a51eab76a8db5b363bddaa/Qwen3-0.6B-Q8_0.gguf"
internal const val MODEL_SHA256 = "9465e63a22add5354d9bb4b99e90117043c7124007664907259bd16d043bb031"
internal const val MODEL_FILE = "qwen3-06b-q8-v1.gguf"
internal const val MODEL_BYTES = 639_000_000L
internal class WrongModel : IOException()
internal class NoStorage : IOException()

internal class TutorWeights(
    directory: File,
    private val digest: String = MODEL_SHA256,
    private val maxBytes: Long = 650_000_000L
) {
    val installed = File(directory, MODEL_FILE)
    private val partial = File(directory, "$MODEL_FILE.download")
    private val staging = File(directory, "$MODEL_FILE.import")
    val downloaded get() = partial.length().coerceIn(0, maxBytes)

    private fun space(file: File, extra: Long) {
        if (checkNotNull(file.parentFile).usableSpace < extra + 48L * 1024 * 1024) throw NoStorage()
    }

    suspend fun verify(file: File = installed) {
        if (!file.isFile || file.length() !in 1..maxBytes) throw WrongModel()
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n == -1) break
                hash.update(buffer, 0, n)
            }
        }
        val actual = hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        if (digest != actual) throw WrongModel()
    }

    suspend fun importFile(input: InputStream, progress: (Long) -> Unit) {
        staging.delete()
        try {
            space(staging, maxBytes)
            copy(input, staging, 0, progress)
            promote(staging)
            partial.delete()
        } finally {
            staging.delete()
        }
    }

    private suspend fun copy(input: InputStream, to: File, offset: Long, progress: (Long) -> Unit) {
        var size = offset
        FileOutputStream(to, offset > 0).use { output ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n == -1) break
                if (n <= 0) throw IOException()
                size += n
                if (size > maxBytes) throw WrongModel()
                output.write(buffer, 0, n)
                progress(size)
            }
            output.fd.sync()
        }
    }

    private suspend fun promote(file: File) {
        verify(file)
        currentCoroutineContext().ensureActive()
        if (!file.renameTo(installed)) throw IOException()
    }

    fun erase() {
        for (file in listOf(partial, staging, installed)) {
            if (file.exists() && !file.delete()) throw IOException()
        }
    }

    // No shared API interceptors, cookies, account tokens, analytics, cache or arbitrary input URLs.
    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false).build()
    }

    private suspend fun response(offset: Long): Response {
        var url = Request.Builder().url(MODEL_URL).build().url
        repeat(6) {
            currentCoroutineContext().ensureActive()
            if (!trusted(url)) throw IOException()
            val request = Request.Builder().url(url).header("Accept-Encoding", "identity")
            if (offset > 0) request.header("Range", "bytes=$offset-")
            val result = client.newCall(request.build()).execute()
            if (result.code !in setOf(301, 302, 303, 307, 308)) return result
            url = result.use { url.resolve(it.header("Location") ?: throw IOException()) ?: throw IOException() }
        }
        throw IOException()
    }

    suspend fun download(progress: (Long) -> Unit) {
        val offset = downloaded
        space(partial, maxBytes - offset)
        try {
            response(offset).use { reply ->
                if (reply.code == 416 && offset > 0) {
                    promote(partial)
                    return
                }
                val body = reply.body ?: throw IOException()
                val start = when (reply.code) {
                    200 -> 0L
                    206 -> {
                        val range = reply.header("Content-Range").orEmpty()
                        if (!range.startsWith("bytes $offset-")) throw IOException()
                        offset
                    }
                    else -> throw IOException()
                }
                if (body.contentLength() > maxBytes - start) throw WrongModel()
                copy(body.byteStream(), partial, start, progress)
                if (reply.code == 206 && reply.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() != partial.length()) {
                    throw IOException()
                }
                promote(partial)
            }
        } catch (error: WrongModel) {
            partial.delete()
            throw error
        }
    }

    companion object {
        fun trusted(url: HttpUrl): Boolean = url.isHttps && url.port == 443 &&
            url.username.isEmpty() && url.password.isEmpty() &&
            (url.host == "huggingface.co" || url.host.endsWith(".huggingface.co") || url.host.endsWith(".hf.co"))
    }
}
