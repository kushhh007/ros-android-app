package com.example.androidrosapp

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** rosbridge v2 envelope. Null optional fields are omitted from the JSON. */
@Serializable
data class RosMessage<T>(
    val op: String,
    val topic: String? = null,
    val msg: T? = null,
    val type: String? = null
)

/** std_msgs/String. The payload in [data] is itself a JSON document. */
@Serializable
data class StringMessage(
    val data: String
)

/** Single move to an absolute position, radius in cm and angle in degrees. (0, 0) is the origin. */
@Serializable
data class PolarMoveCommand(
    val radius: Float,
    val angle: Float
)

/** Payload the robot publishes on /robot_feedback. */
@Serializable
data class RobotFeedback(
    @SerialName("moved_radius") val movedRadius: Float = 0.0f,
    @SerialName("moved_angle") val movedAngle: Float = 0.0f,
    @SerialName("error_vector") val errorVector: Float = 0.0f,
    @SerialName("log_message") val logMessage: String? = null,
    /** Set when the robot refused or cancelled a command. The position fields are still valid. */
    val error: String? = null
)

/** One spreadsheet row. The nullable fields are filled in from robot feedback. */
@Serializable
data class AutomationStep(
    val slNo: Int,
    val radius: Float,
    val angle: Float,
    val delaySeconds: Long,
    val movedRadius: Double? = null,
    val movedAngle: Double? = null,
    val errorVector: String? = null,
    val radiusError: String? = null,
    val angleError: String? = null
)

@Serializable
data class AutomationFile(
    val steps: List<AutomationStep>
)
