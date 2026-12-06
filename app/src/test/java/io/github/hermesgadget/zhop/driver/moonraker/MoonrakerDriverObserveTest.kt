package io.github.hermesgadget.zhop.driver.moonraker

import io.github.hermesgadget.zhop.core.model.ConnectionStatus
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterState
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger

class MoonrakerDriverObserveTest {
    @Test
    fun prefixedAuthenticatedSocketAppliesBaselineBeforeDiffsThenGoesOfflineOnClose() {
        val calls = LinkedBlockingQueue<RecordedRequest>()
        val methods = LinkedBlockingQueue<String>()
        MockWebServer().use { server ->
            serve(server, calls, onSubscribe = { socket, request ->
                methods.add(request.getValue("method").toString())
                val id = request.getValue("id")
                socket.send("""{"jsonrpc":"2.0","id":99,"result":{"status":{"print_stats":{"state":"paused"}}}}""")
                socket.send("""{"jsonrpc":"2.0","method":"notify_status_update","params":[{"print_stats":{"state":"paused"}},1.0]}""")
                socket.send("""{"jsonrpc":"2.0","id":$id,"result":{"status":{"print_stats":{"state":"printing","filename":"part.gcode"}},"eventtime":2.0}}""")
                socket.send("""{"jsonrpc":"2.0","method":"notify_status_update","params":[{"virtual_sdcard":{"progress":0.5}},3.0]}""")
                socket.close(1000, "Done")
            })

            val snapshots = runBlocking {
                withTimeout(5_000) { MoonrakerDriver().observe(profile(server, "/proxy/"), "fixture-key").take(4).toList() }
            }
            assertEquals(listOf(ConnectionStatus.CONNECTING, ConnectionStatus.ONLINE, ConnectionStatus.ONLINE, ConnectionStatus.OFFLINE), snapshots.map { it.connection })
            assertEquals(PrinterState.PRINTING, snapshots[1].state)
            assertEquals("part.gcode", snapshots[1].job?.filename)
            assertNull(snapshots[1].job?.progress)
            assertEquals("part.gcode", snapshots[2].job?.filename)
            assertEquals(0.5f, snapshots[2].job?.progress)
            assertEquals("\"printer.objects.subscribe\"", methods.poll())
            val upgrade = calls.single { it.getHeader("Upgrade") == "websocket" }
            assertEquals("/proxy/websocket", upgrade.path)
            assertEquals("fixture-key", upgrade.getHeader("X-Api-Key"))
        }
    }

    @Test
    fun subscriptionRpcAuthRejectionNeverPublishesLiveStatus() {
        MockWebServer().use { server ->
            serve(server, onSubscribe = { socket, request ->
                socket.send("""{"jsonrpc":"2.0","id":${request.getValue("id")},"error":{"code":-32001,"message":"Unauthorized"}}""")
            })
            val snapshots = runBlocking {
                withTimeout(5_000) { MoonrakerDriver().observe(profile(server), null).take(2).toList() }
            }
            assertEquals(listOf(ConnectionStatus.CONNECTING, ConnectionStatus.AUTH_ERROR), snapshots.map { it.connection })
            assertTrue(snapshots.last().stateMessage.orEmpty().contains("auth", ignoreCase = true))
        }
    }

    @Test
    fun deniedUpgradeIsAnAuthError() {
        MockWebServer().use { server ->
            serve(server, onSubscribe = { _, _ -> error("An unauthorized connection must not upgrade") })
            val snapshots = runBlocking {
                withTimeout(5_000) { MoonrakerDriver().observe(profile(server), "wrong-key").take(2).toList() }
            }
            assertEquals(listOf(ConnectionStatus.CONNECTING, ConnectionStatus.AUTH_ERROR), snapshots.map { it.connection })
        }
    }

    @Test
    fun matchingResponseWithoutStatusIsNotReady() {
        MockWebServer().use { server ->
            serve(server, onSubscribe = { socket, request ->
                socket.send("""{"jsonrpc":"2.0","id":${request.getValue("id")},"result":{"eventtime":1.0}}""")
            })
            val snapshots = runBlocking {
                withTimeout(5_000) { MoonrakerDriver().observe(profile(server), null).take(2).toList() }
            }
            assertEquals(listOf(ConnectionStatus.CONNECTING, ConnectionStatus.OFFLINE), snapshots.map { it.connection })
        }
    }

    @Test
    fun malformedStatusObjectCannotBecomeASubscriptionBaseline() {
        MockWebServer().use { server ->
            serve(server, onSubscribe = { socket, request ->
                socket.send("""{"jsonrpc":"2.0","id":${request.getValue("id")},"result":{"status":{"print_stats":{"state":"printing"},"heater_bed":42}}}""")
            })
            val snapshots = runBlocking {
                withTimeout(5_000) { MoonrakerDriver().observe(profile(server), null).take(2).toList() }
            }
            assertEquals(listOf(ConnectionStatus.CONNECTING, ConnectionStatus.OFFLINE), snapshots.map { it.connection })
            assertTrue(snapshots.last().stateMessage.orEmpty().contains("baseline"))
        }
    }

    @Test
    fun reconnectWaitsForItsOwnBaselineAndDoesNotCarryOverThePreviousJob() {
        val subscriptions = AtomicInteger()
        MockWebServer().use { server ->
            serve(server, onSubscribe = { socket, request ->
                val id = request.getValue("id")
                when (subscriptions.incrementAndGet()) {
                    1 -> {
                        socket.send("""{"jsonrpc":"2.0","id":$id,"result":{"status":{"print_stats":{"state":"printing","filename":"first.gcode"},"virtual_sdcard":{"progress":0.8}}}}""")
                        socket.close(1000, "Reconnect")
                    }
                    2 -> {
                        socket.send("""{"jsonrpc":"2.0","method":"notify_status_update","params":[{"print_stats":{"state":"paused"}},1.0]}""")
                        socket.send("""{"jsonrpc":"2.0","id":$id,"result":{"status":{"print_stats":{"state":"printing","filename":"second.gcode"}}}}""")
                    }
                    else -> error("Unexpected extra subscription")
                }
            })
            val snapshots = runBlocking {
                withTimeout(8_000) { MoonrakerDriver().observe(profile(server), null).take(5).toList() }
            }
            assertEquals(
                listOf(ConnectionStatus.CONNECTING, ConnectionStatus.ONLINE, ConnectionStatus.OFFLINE,
                    ConnectionStatus.CONNECTING, ConnectionStatus.ONLINE),
                snapshots.map { it.connection },
            )
            assertEquals("first.gcode", snapshots[1].job?.filename)
            assertEquals(0.8f, snapshots[1].job?.progress)
            assertEquals(PrinterState.PRINTING, snapshots.last().state)
            assertEquals("second.gcode", snapshots.last().job?.filename)
            assertNull(snapshots.last().job?.progress)
            assertEquals(2, subscriptions.get())
        }
    }

    @Test
    fun unacknowledgedSubscriptionTimesOut() {
        MockWebServer().use { server ->
            serve(server, onSubscribe = { _, _ -> })
            val snapshots = runBlocking {
                withTimeout(12_000) { MoonrakerDriver().observe(profile(server), null).take(2).toList() }
            }
            assertEquals(listOf(ConnectionStatus.CONNECTING, ConnectionStatus.OFFLINE), snapshots.map { it.connection })
            assertTrue(snapshots.last().stateMessage.orEmpty().contains("timed out"))
        }
    }

    private fun profile(server: MockWebServer, prefix: String = "/") = PrinterProfile(
        id = "fixture",
        name = "Fixture printer",
        driver = DriverType.MOONRAKER,
        baseUrl = server.url(prefix).toString(),
    )

    private fun serve(
        server: MockWebServer,
        calls: LinkedBlockingQueue<RecordedRequest> = LinkedBlockingQueue(),
        onSubscribe: (WebSocket, JsonObject) -> Unit,
    ) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                calls.add(request)
                return when (request.requestUrl?.encodedPath?.removePrefix("/proxy")) {
                    "/printer/objects/list" -> MockResponse().setBody("""{"result":{"objects":[]}}""")
                    "/printer/objects/query" -> MockResponse().setBody("""{"result":{"status":{"print_stats":{"state":"standby"}}}}""")
                    "/server/webcams/list" -> MockResponse().setBody("""{"result":{"webcams":[]}}""")
                    "/websocket" -> {
                        val expectedKey = if (request.path == "/proxy/websocket") "fixture-key" else null
                        if (request.getHeader("X-Api-Key") != expectedKey) return MockResponse().setResponseCode(401)
                        MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                            override fun onMessage(webSocket: WebSocket, text: String) {
                                onSubscribe(webSocket, Json.parseToJsonElement(text).jsonObject)
                            }
                        })
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }
}
