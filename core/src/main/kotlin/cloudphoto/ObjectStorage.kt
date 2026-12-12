package cloudphoto

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.S3Exception
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request
import java.net.URI
import java.time.Duration

fun env(key: String) = System.getenv(key)?.takeIf(String::isNotBlank)
    ?: throw Invalid("Не задана переменная $key")

class ObjectStorage : Store {
    private val meta = env("META_BUCKET")
    private val files = env("PHOTOS_BUCKET")
    private val client = S3Client.builder()
        .endpointOverride(URI.create("https://storage.yandexcloud.net"))
        .region(Region.of("ru-central1"))
        .forcePathStyle(true)
        .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(
            env("AWS_ACCESS_KEY_ID"), env("AWS_SECRET_ACCESS_KEY")
        )))
        .httpClientBuilder(UrlConnectionHttpClient.builder()
            .connectionTimeout(Duration.ofSeconds(4)).socketTimeout(Duration.ofSeconds(12)))
        .overrideConfiguration { it.apiCallTimeout(Duration.ofSeconds(25)) }
        .build()

    override fun put(key: String, text: String) {
        client.putObject({ it.bucket(meta).key(key).contentType("text/plain; charset=utf-8") }, RequestBody.fromString(text))
    }
    override fun read(key: String) = try {
        client.getObjectAsBytes { it.bucket(meta).key(key) }.asUtf8String()
    } catch (e: S3Exception) {
        if (e.statusCode() == 404 && e.awsErrorDetails()?.errorCode() != "NoSuchBucket") null else throw e
    }
    override fun keys(prefix: String): List<String> {
        val request = ListObjectsV2Request.builder().bucket(meta).prefix(prefix).build()
        return client.listObjectsV2Paginator(request).contents().map { it.key() }
    }
    override fun delete(key: String) { client.deleteObject { it.bucket(meta).key(key) } }
    override fun upload(key: String, bytes: ByteArray, type: String) {
        client.putObject({ it.bucket(files).key(key).contentType(type) }, RequestBody.fromBytes(bytes))
    }
    override fun removeFile(key: String) { client.deleteObject { it.bucket(files).key(key) } }
    override fun close() { client.close() }
}
