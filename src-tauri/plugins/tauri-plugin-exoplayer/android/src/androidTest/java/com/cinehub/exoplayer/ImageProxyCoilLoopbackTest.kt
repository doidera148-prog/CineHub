package com.cinehub.exoplayer

import android.graphics.Bitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImageProxyCoilLoopbackTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<CineHubTvDpadTestHostActivity>()

    @Test
    fun coilComposeLoadsRasterImageFromLoopbackProxyEndpoint() {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).apply {
            soTimeout = 10_000
        }
        val token = "0123456789abcdef0123456789abcdef"
        val requestedLine = AtomicReference<String?>()
        val worker = thread(name = "image-proxy-loopback-test", isDaemon = true) {
            runCatching {
                server.accept().use { socket ->
                    socket.soTimeout = 5_000
                    val reader = InputStreamReader(
                        socket.getInputStream(),
                        StandardCharsets.US_ASCII
                    ).buffered()
                    requestedLine.set(reader.readLine())
                    while (reader.readLine()?.isNotEmpty() == true) {
                        // Consume request headers before writing the response.
                    }

                    val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                    val image = ByteArrayOutputStream().use { output ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                        bitmap.recycle()
                        output.toByteArray()
                    }
                    val headers = (
                        "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: image/png\r\n" +
                            "Content-Length: ${image.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        ).toByteArray(StandardCharsets.US_ASCII)
                    socket.getOutputStream().apply {
                        write(headers)
                        write(image)
                        flush()
                    }
                }
            }
        }

        val completed = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        try {
            composeRule.activity.runOnUiThread {
                composeRule.activity.setContentView(
                    ComposeView(composeRule.activity).apply {
                        setContent {
                            AsyncImage(
                                model = "http://127.0.0.1:${server.localPort}/image/$token",
                                contentDescription = "Imagem local do proxy",
                                onState = { state ->
                                    when (state) {
                                        is AsyncImagePainter.State.Success -> completed.countDown()
                                        is AsyncImagePainter.State.Error -> {
                                            failure.set(state.result.throwable)
                                            completed.countDown()
                                        }
                                        else -> Unit
                                    }
                                }
                            )
                        }
                    }
                )
            }

            assertTrue(
                "Coil/Compose não conseguiu carregar a imagem HTTP de loopback",
                completed.await(10, TimeUnit.SECONDS)
            )
            assertNull("Coil retornou erro ao carregar a imagem", failure.get())
            assertEquals("GET /image/$token HTTP/1.1", requestedLine.get())
        } finally {
            server.close()
            worker.join(1_000)
        }
    }
}
