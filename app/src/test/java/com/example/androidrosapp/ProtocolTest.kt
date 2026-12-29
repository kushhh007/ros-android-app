package com.example.androidrosapp

import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pins the JSON exchanged with rosbridge, and the error-percentage maths. */
class ProtocolTest {

    @Test
    fun subscribeOmitsNullMsg() {
        val msg = RosMessage<Unit>(op = "subscribe", topic = "/robot_feedback", type = "std_msgs/String")
        assertEquals(
            """{"op":"subscribe","topic":"/robot_feedback","type":"std_msgs/String"}""",
            Json.encodeToString(RosMessage.serializer(Unit.serializer()), msg)
        )
    }

    @Test
    fun moveCommandIsJsonInsideAString() {
        val inner = Json.encodeToString(PolarMoveCommand(100f, 45f))
        val msg = RosMessage("publish", "/polar_move_cmd", StringMessage(inner), "std_msgs/String")
        assertEquals(
            """{"op":"publish","topic":"/polar_move_cmd","msg":{"data":"{\"radius\":100.0,\"angle\":45.0}"},"type":"std_msgs/String"}""",
            Json.encodeToString(msg)
        )
    }

    @Test
    fun automationFileOmitsEmptyResults() {
        assertEquals(
            """{"steps":[{"slNo":1,"radius":50.0,"angle":90.0,"delaySeconds":2}]}""",
            Json.encodeToString(AutomationFile(listOf(AutomationStep(1, 50f, 90f, 2))))
        )
    }

    @Test
    fun feedbackParses() {
        assertEquals(
            RobotFeedback(99.5f, 44.8f, 0.6f),
            Json.decodeFromString<RobotFeedback>("""{"moved_radius":99.5,"moved_angle":44.8,"error_vector":0.6}""")
        )
    }

    @Test
    fun percentages() {
        assertEquals("-", calculatePercentage(100f, null))
        assertEquals("-", calculatePercentage(0f, 5.0))
        assertEquals("10.00%", calculatePercentage(100f, 110.0))
        assertEquals("-10.00%", calculateManualPercentage(100f, 110.0))
        assertEquals("-", calculateManualPercentage(0f, 5.0))
    }
}
