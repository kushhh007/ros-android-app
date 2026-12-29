package com.example.androidrosapp

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit

enum class ConnectionState {
    IDLE, CONNECTING, CONNECTED, DISCONNECTED
}

/** Owns the rosbridge WebSocket (ws://<ip>:9090). */
class RosRepository(
    private val port: Int = 9090,
    private val onError: (String) -> Unit
) {

    private val _connectionStatus = MutableStateFlow(ConnectionState.IDLE)
    val connectionStatus: StateFlow<ConnectionState> = _connectionStatus

    /** Latest reported position, for display. */
    private val _feedbackMessage = MutableStateFlow(RobotFeedback())
    val feedbackMessage: StateFlow<RobotFeedback> = _feedbackMessage

    /** Every message in order. Unlike a StateFlow this also delivers identical ones. */
    private val _feedbackEvents = MutableSharedFlow<RobotFeedback>(
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val feedbackEvents: SharedFlow<RobotFeedback> = _feedbackEvents

    /** The robot may add fields at any time; they must not make a message unreadable. */
    private val json = Json { ignoreUnknownKeys = true }

    /** Guards [webSocket]: listener callbacks arrive on OkHttp threads. */
    private val lock = Any()
    private var webSocket: WebSocket? = null

    private val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC })
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    fun connect(ipAddress: String) = synchronized(lock) {
        if (webSocket != null) return

        _connectionStatus.value = ConnectionState.CONNECTING
        try {
            val request = Request.Builder().url("ws://$ipAddress:$port").build()
            webSocket = client.newWebSocket(request, RosWebSocketListener())
        } catch (e: Exception) {
            _connectionStatus.value = ConnectionState.DISCONNECTED
            onError("Invalid IP: ${e.message}")
        }
    }

    fun disconnect() = synchronized(lock) {
        webSocket?.close(1000, "User disconnected")
        webSocket = null
        _connectionStatus.value = ConnectionState.DISCONNECTED
    }

    /** Returns false, after reporting why, if the message could not be handed to the connection. */
    fun sendCommand(jsonMessage: String): Boolean {
        val socket = synchronized(lock) {
            webSocket.takeIf { _connectionStatus.value == ConnectionState.CONNECTED }
        }
        if (socket == null) {
            onError("Not connected.")
            return false
        }
        if (!socket.send(jsonMessage)) {
            onError("Command not sent: the connection is closing.")
            return false
        }
        return true
    }

    /** Publishes [data] as a std_msgs/String. */
    fun publish(topic: String, data: String): Boolean =
        sendCommand(json.encodeToString(RosMessage("publish", topic, StringMessage(data), STRING_TYPE)))

    private inner class RosWebSocketListener : WebSocketListener() {

        /** Runs [block] only for the current connection, so a late event from an old one is ignored. */
        private inline fun ifCurrent(socket: WebSocket, block: () -> Unit) = synchronized(lock) {
            if (socket === webSocket) block()
        }

        override fun onOpen(webSocket: WebSocket, response: Response) = ifCurrent(webSocket) {
            println("WebSocket Connected")
            // Advertise first: rosbridge otherwise creates the publisher on the first message,
            // which can then be lost before the robot is matched to it. That could be a STOP.
            webSocket.send(envelope("advertise", TOPIC_MOVE))
            webSocket.send(envelope("advertise", TOPIC_SYSTEM))
            webSocket.send(envelope("subscribe", TOPIC_FEEDBACK))
            _connectionStatus.value = ConnectionState.CONNECTED
        }

        override fun onMessage(webSocket: WebSocket, text: String) = ifCurrent(webSocket) {
            try {
                val outerMessage = json.decodeFromString<RosMessage<StringMessage>>(text)
                if (outerMessage.op == "publish" && outerMessage.msg != null) {
                    val feedback = json.decodeFromString<RobotFeedback>(outerMessage.msg.data)
                    _feedbackMessage.value = feedback
                    _feedbackEvents.tryEmit(feedback)
                }
            } catch (e: Exception) {
                if (text.trim().startsWith("#") || text.trim().startsWith("PSOC")) {
                    println("Received Raw Log: $text")
                    _feedbackEvents.tryEmit(RobotFeedback(logMessage = text))
                } else {
                    println("Ignored malformed message: $text")
                }
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            println("WebSocket Closing: $reason")
            connectionLost(webSocket, "The robot closed the connection.")
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            connectionLost(webSocket, "Connection Failed: ${t.message}")

        private fun connectionLost(socket: WebSocket, message: String) = ifCurrent(socket) {
            this@RosRepository.webSocket = null
            _connectionStatus.value = ConnectionState.DISCONNECTED
            onError(message)
        }
    }

    private fun envelope(op: String, topic: String): String =
        json.encodeToString(RosMessage.serializer(Unit.serializer()), RosMessage(op, topic, type = STRING_TYPE))

    companion object {
        const val TOPIC_MOVE = "/polar_move_cmd"
        const val TOPIC_SYSTEM = "/sys_command"
        const val TOPIC_FEEDBACK = "/robot_feedback"
        private const val STRING_TYPE = "std_msgs/String"
    }
}
