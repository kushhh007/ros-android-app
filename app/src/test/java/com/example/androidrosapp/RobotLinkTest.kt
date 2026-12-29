package com.example.androidrosapp

import android.os.Looper
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/** Runs the real view model against a fake rosbridge on port 9090. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RobotLinkTest {
    private val server = MockWebServer()
    private val received = CopyOnWriteArrayList<String>()
    private val sockets = CopyOnWriteArrayList<WebSocket>()
    private lateinit var vm: MainViewModel
    @Volatile private var answerClose = true

    private val fakeRobot = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) { sockets += webSocket }
        override fun onMessage(webSocket: WebSocket, text: String) { received += text }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { if (answerClose) webSocket.close(code, reason) }
    }

    @Before
    fun setUp() {
        repeat(3) { server.enqueue(MockResponse().withWebSocketUpgrade(fakeRobot)) }
        server.start(9090)
        vm = MainViewModel(RuntimeEnvironment.getApplication())
        connect(1)
    }

    @After
    fun tearDown() {
        answerClose = true
        vm.disconnect()
        server.shutdown()
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5000
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            assertTrue("timed out: $what", System.currentTimeMillis() < end)
            Thread.sleep(10)
        }
    }

    private fun connect(n: Int) {
        vm.connect("127.0.0.1")
        waitFor("connection $n") { sockets.size == n && vm.connectionState.value == ConnectionState.CONNECTED }
        waitFor("set-up messages") { received.count { "\"subscribe\"" in it } == n }
    }

    private fun robotSays(data: String) {
        val escaped = data.replace("\"", "\\\"")
        sockets.last().send("""{"op":"publish","topic":"/robot_feedback","msg":{"data":"$escaped"}}""")
    }

    private fun loadTwoSteps() =
        vm.sendAutomationFile(AutomationFile(listOf(AutomationStep(1, 50f, 0f, 0), AutomationStep(2, 50f, 0f, 0))))

    @Test
    fun topicsAreAdvertisedBeforeAnyCommand() {
        assertEquals("""{"op":"advertise","topic":"/polar_move_cmd","type":"std_msgs/String"}""", received[0])
        assertEquals("""{"op":"advertise","topic":"/sys_command","type":"std_msgs/String"}""", received[1])
    }

    @Test
    fun abortSendsStopAndNoMove() {
        val before = received.size
        vm.abort()
        waitFor("stop") { received.size > before }
        assertEquals(
            listOf("""{"op":"publish","topic":"/sys_command","msg":{"data":"STOP"},"type":"std_msgs/String"}"""),
            received.drop(before)
        )
        assertEquals("Stop sent", vm.errorMessage.value)
    }

    @Test
    fun abortDoesNotClaimSuccessWhenDisconnected() {
        vm.disconnect()
        vm.abort()
        assertEquals("Not connected.", vm.errorMessage.value)
    }

    @Test
    fun robotErrorIsShownAndDoesNotCompleteAStep() {
        loadTwoSteps()
        robotSays("""{"moved_radius":12.0,"moved_angle":3.0,"error_vector":38.0,"error":"motors not ready"}""")
        waitFor("error") { vm.errorMessage.value == "Robot: motors not ready" }
        assertEquals("motors not ready", vm.systemLogs.value.single().message)
        assertNull(vm.automationStepsList.value[0].movedRadius)
    }

    @Test
    fun identicalFeedbackCompletesBothSteps() {
        loadTwoSteps()
        repeat(2) { robotSays("""{"moved_radius":50.0,"moved_angle":0.0,"error_vector":0.0,"new_field":1}""") }
        waitFor("both steps") { vm.automationStepsList.value.all { it.movedRadius == 50.0 } }
    }

    @Test
    fun feedbackAfterAbortDoesNotTouchTheTable() {
        loadTwoSteps()
        vm.abort()
        robotSays("""{"moved_radius":9.0}""")
        waitFor("feedback") { vm.robotFeedback.value.movedRadius == 9f }
        assertNull(vm.automationStepsList.value[0].movedRadius)
    }

    @Test
    fun logKeepsTheNewestFiftyLines() {
        repeat(51) { robotSays("""{"log_message":"line $it"}""") }
        waitFor("last line") { vm.systemLogs.value.firstOrNull()?.message == "line 50" }
        assertEquals(50, vm.systemLogs.value.size)
        assertEquals("line 1", vm.systemLogs.value.last().message)
    }

    @Test
    fun canReconnectAfterTheRobotClosesTheConnection() {
        sockets.last().close(1001, "going away")
        waitFor("disconnect") { vm.connectionState.value == ConnectionState.DISCONNECTED }
        connect(2)
        vm.sendManualMoveCommand(10f, 20f)
        waitFor("move on new connection") { received.last().contains("polar_move_cmd") && received.last().contains("10.0") }
    }

    @Test
    fun oldConnectionCannotDisturbTheNewOne() {
        answerClose = false
        vm.disconnect()
        connect(2)
        sockets.first().close(1000, "late goodbye")
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(ConnectionState.CONNECTED, vm.connectionState.value)
    }
}
