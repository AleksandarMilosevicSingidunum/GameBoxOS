package com.gamebox.os.save

import com.gamebox.os.catalog.CatalogCredentials
import com.gamebox.os.catalog.S3RequestSigner
import com.gamebox.os.net.basicAuthorizationHeader
import com.gamebox.os.provider.ProviderRecoveryDecision
import com.gamebox.os.provider.ProviderRecoveryPolicy
import java.io.IOException
import com.gamebox.os.io.readAtMost
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class CloudSaveTransportException(
    val recovery: ProviderRecoveryDecision,
    cause: Throwable? = null,
) : IOException(recovery.userMessage, cause)

class CloudSaveIntegrityException(
    val expectedSha256: String,
    val actualSha256: String,
) : IOException("Cloud save checksum mismatch")

class HttpsCloudSaveTransportClient(
    private val s3Signer: S3RequestSigner? = null,
    private val maxResponseBytes: Int = CloudSaveSyncContract.MAX_PAYLOAD_BYTES.toInt(),
    private val maxRetries: Int = 2,
    private val retryDelay: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    private val connectionFactory: (URI) -> HttpURLConnection = {
        URL(it.toString()).openConnection() as HttpURLConnection
    },
) {
    init {
        require(maxResponseBytes in 1..CloudSaveSyncContract.MAX_PAYLOAD_BYTES.toInt())
        require(maxRetries in 0..6) { "maxRetries must be between 0 and 6" }
    }

    suspend fun upload(
        request: CloudSaveSyncRequest,
        payload: ByteArray,
        credentials: CatalogCredentials,
    ) {
        require(request.payloadBytes == payload.size.toLong()) { "Save payload size does not match request metadata" }
        requireReady(request, credentials)
        verifyIntegrity(request, payload)
        execute("PUT", request.endpoint, credentials, payload) { connection ->
            val status = connection.responseCode
            if (status !in 200..299) throw transportFailure(status)
        }
    }

    suspend fun download(
        request: CloudSaveSyncRequest,
        credentials: CatalogCredentials,
    ): ByteArray {
        requireReady(request.copy(payloadBytes = 0), credentials)
        return execute("GET", request.endpoint, credentials, ByteArray(0)) { connection ->
            val status = connection.responseCode
            if (status !in 200..299) throw transportFailure(status)
            val declaredLength = connection.contentLengthLong
            if (declaredLength > maxResponseBytes) {
                throw IllegalArgumentException("Cloud save response exceeds the 16 MiB limit")
            }
            val bytes = connection.inputStream.use { it.readAtMost(maxResponseBytes + 1) }
            if (bytes.size > maxResponseBytes) {
                throw IllegalArgumentException("Cloud save response exceeds the 16 MiB limit")
            }
            if (declaredLength >= 0L && bytes.size.toLong() != declaredLength) {
                throw IOException(
                    "Cloud save response ended before its declared length " +
                        "(" + bytes.size + "/" + declaredLength + ")"
                )
            }
            verifyIntegrity(request, bytes)
            bytes
        }
    }

    private fun requireReady(request: CloudSaveSyncRequest, credentials: CatalogCredentials) {
        val basicPairComplete = (credentials.username == null) == (credentials.password == null)
        val s3PairComplete = (credentials.accessKey == null) == (credentials.secretKey == null)
        require(basicPairComplete && s3PairComplete) { "Cloud credentials contain an incomplete pair" }
        require(credentials.hasBasicAuth() xor credentials.hasS3Auth()) {
            "Cloud credentials must contain exactly one supported authentication method"
        }
        val validation = CloudSaveSyncContract.validate(
            request = request,
            networkAvailable = true,
            credentialsAvailable = true,
        )
        require(validation.state == CloudSaveSyncState.READY) { validation.message }
    }

    private fun verifyIntegrity(request: CloudSaveSyncRequest, payload: ByteArray) {
        val expected = request.expectedSha256 ?: return
        val actual = sha256(payload)
        if (!actual.equals(expected, ignoreCase = true)) {
            throw CloudSaveIntegrityException(expected.lowercase(), actual)
        }
    }

    private suspend fun <T> execute(
        method: String,
        endpoint: URI,
        credentials: CatalogCredentials,
        payload: ByteArray,
        block: (HttpURLConnection) -> T,
    ): T {
        var attempt = 0
        while (true) {
            try {
                return executeOnce(method, endpoint, credentials, payload, block)
            } catch (error: CloudSaveTransportException) {
                if (!error.recovery.retryable || attempt >= maxRetries) throw error
                val delayMillis = (error.recovery.delayMillis * (1L shl attempt))
                    .coerceAtMost(64_000L)
                retryDelay(delayMillis)
                attempt++
            }
        }
    }

    private suspend fun <T> executeOnce(
        method: String,
        endpoint: URI,
        credentials: CatalogCredentials,
        payload: ByteArray,
        block: (HttpURLConnection) -> T,
    ): T = suspendCancellableCoroutine { continuation ->
        val connectionReference = AtomicReference<HttpURLConnection?>(null)
        fun disconnectCurrentConnection() {
            runCatching { connectionReference.getAndSet(null)?.disconnect() }
        }
        val worker = CoroutineScope(Dispatchers.IO).launch {
            val outcome = try {
                val connection = try {
                    connectionFactory(endpoint)
                } catch (error: IOException) {
                    throw transportFailure(error = error)
                }
                connectionReference.set(connection)
                if (!continuation.isActive) {
                    disconnectCurrentConnection()
                    return@launch
                }
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.requestMethod = method
                connection.setRequestProperty("Accept", "application/octet-stream")
                connection.setRequestProperty("Content-Type", "application/octet-stream")
                applyAuthentication(connection, method, endpoint, payload, credentials)
                if (method == "PUT") {
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(payload.size)
                }
                val result = try {
                    if (method == "PUT") connection.outputStream.use { it.write(payload) }
                    block(connection)
                } catch (error: CloudSaveTransportException) {
                    throw error
                } catch (error: CloudSaveIntegrityException) {
                    throw error
                } catch (error: IOException) {
                    throw transportFailure(error = error)
                }
                Result.success(result)
            } catch (error: Throwable) {
                Result.failure(error)
            }

            // Close each attempt before resuming the caller, so retries cannot
            // overlap an unfinished socket cleanup.
            disconnectCurrentConnection()
            if (!continuation.isActive) return@launch
            outcome.fold(
                onSuccess = continuation::resume,
                onFailure = continuation::resumeWithException,
            )
        }
        continuation.invokeOnCancellation {
            disconnectCurrentConnection()
            worker.cancel()
        }
    }

    private fun applyAuthentication(
        connection: HttpURLConnection,
        method: String,
        endpoint: URI,
        payload: ByteArray,
        credentials: CatalogCredentials,
    ) {
        if (credentials.hasBasicAuth()) {
            connection.setRequestProperty(
                "Authorization",
                checkNotNull(basicAuthorizationHeader(credentials)),
            )
            return
        }
        val signer = s3Signer ?: throw IllegalArgumentException("S3 signer required for access-key credentials")
        val payloadHash = sha256(payload)
        val signed = signer.sign(method, endpoint.toString(), payloadHash, credentials)
        connection.setRequestProperty("x-amz-date", signed.date)
        connection.setRequestProperty("x-amz-content-sha256", payloadHash)
        connection.setRequestProperty("Authorization", signed.authorization)
    }

    private fun sha256(payload: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }

    private fun transportFailure(status: Int? = null, error: Throwable? = null) =
        CloudSaveTransportException(ProviderRecoveryPolicy.classify(status, error), error)
}
