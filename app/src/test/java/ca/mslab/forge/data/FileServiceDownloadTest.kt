package ca.mslab.forge.data

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class FileServiceDownloadTest {
    private lateinit var server: MockWebServer
    private val directory: File = Files.createTempDirectory("forge-files-test").toFile()
    private val bytes = ByteArray(3 * 1024 * 1024 + 11) { (it % 251).toByte() }

    @Before fun start() { server = MockWebServer(); server.start() }
    @After fun stop() { server.shutdown(); directory.deleteRecursively() }

    private fun api() = KandevApi(server.url("/").toString(), "token-1")

    @Test fun `service is found by its marker and never by a plain Kandev response`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(204).addHeader("X-Forge-Files", "1"))
        val service = requireNotNull(api().workspaceFileService())
        assertEquals("/forge-files/v1/ping", server.takeRequest().path)
        assertTrue(service.base.toString().endsWith("/forge-files/v1/"))
        server.enqueue(MockResponse().setBody("<html>Kandev app</html>"))
        val plain = api()
        assertNull(plain.workspaceFileService())
        val probes = server.requestCount
        assertNull(plain.workspaceFileService()) // remembered: no second probe delays the next download
        assertEquals(probes, server.requestCount)
    }

    @Test fun `download streams to the destination and resumes a dropped connection with a range`() = runBlocking {
        var cut = -1L
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                assertEquals("Bearer token-1", request.getHeader("Authorization"))
                assertEquals("s1", request.requestUrl!!.pathSegments[3])
                assertEquals("build/app.apk", request.requestUrl!!.queryParameter("path"))
                // First answer promises every byte but closes cleanly after half: a deterministic dropped transfer.
                val range = request.getHeader("Range") ?: return MockResponse().addHeader("ETag", "\"v1\"")
                    .setBody(Buffer().write(bytes, 0, bytes.size / 2)).setHeader("Content-Length", bytes.size)
                    .setSocketPolicy(SocketPolicy.DISCONNECT_AT_END)
                assertEquals("\"v1\"", request.getHeader("If-Range"))
                cut = range.removePrefix("bytes=").removeSuffix("-").toLong()
                return MockResponse().setResponseCode(206).addHeader("ETag", "\"v1\"")
                    .addHeader("Content-Range", "bytes $cut-${bytes.size - 1}/${bytes.size}")
                    .setBody(Buffer().write(bytes, cut.toInt(), bytes.size - cut.toInt()))
            }
        }
        val api = api()
        val service = FileService(server.url("/forge-files/v1/"), KandevApi.defaultClient, "token-1")
        var reported = 0L
        val file = api.downloadWorkspaceFile(service, "s1", "build/app.apk", File(directory, "app.apk")) { done, _ -> reported = done }
        assertEquals(bytes.size / 2L, cut)
        assertArrayEquals(bytes, file.readBytes())
        assertEquals(bytes.size.toLong(), reported)
        assertEquals(listOf("app.apk"), directory.list()!!.toList()) // no partial files left behind
    }

    @Test fun `missing file fails with a specific reason and leaves nothing behind`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        val service = FileService(server.url("/forge-files/v1/"), KandevApi.defaultClient, "")
        val error = runCatching { api().downloadWorkspaceFile(service, "s1", "gone.mp4", File(directory, "gone.mp4")) }.exceptionOrNull()
        assertTrue(error is DownloadFailed)
        assertTrue(directory.list().isNullOrEmpty())
    }

    @Test fun `without the service small files use Kandev and large files explain the limit`() = runBlocking {
        val model = WorkspaceController(this, { _, _ ->
            buildJsonObject { put("path", "notes.txt"); put("content", "hello") }
        }, { null }, { null })
        model.selectSession("t", AgentSession("s", state = "IDLE")); model.onConnected()
        val saved = model.downloadToCache("notes.txt", directory, 5)
        assertEquals("hello", saved.readText())
        val error = runCatching { model.downloadToCache("render.mp4", directory, 48L * 1024 * 1024) }.exceptionOrNull()
        assertTrue(error is DownloadFailed)
        assertTrue(error!!.message!!.contains("48 MB"))
        assertNull(model.downloadProgress)
    }
}
