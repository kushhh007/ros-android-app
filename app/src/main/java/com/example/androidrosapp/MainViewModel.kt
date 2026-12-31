package com.example.androidrosapp

import android.app.Application
import android.content.Context
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.util.Locale
import kotlin.math.abs

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val rosRepository = RosRepository(onError = ::setErrorMessage)
    private val nsdManager = application.getSystemService(Context.NSD_SERVICE) as NsdManager

    val connectionState: StateFlow<ConnectionState> = rosRepository.connectionStatus
    val isConnected: StateFlow<Boolean> = connectionState
        .map { it == ConnectionState.CONNECTED }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val robotFeedback: StateFlow<RobotFeedback> = rosRepository.feedbackMessage

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _automationStepsList = MutableStateFlow<List<AutomationStep>>(emptyList())
    val automationStepsList: StateFlow<List<AutomationStep>> = _automationStepsList.asStateFlow()

    private var currentFeedbackStepIndex = 0

    /** From Send until the last step reports, the robot cancels, ABORT, or the connection is lost. */
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _discoveredDevices = MutableStateFlow<List<NsdServiceInfo>>(emptyList())
    val discoveredDevices: StateFlow<List<NsdServiceInfo>> = _discoveredDevices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val SERVICE_TYPE = "_rosbridge._tcp."

    enum class LogType { ERROR, WARNING, INFO }

    data class SystemLog(
        val timestamp: Long,
        val tag: String,
        val message: String,
        val type: LogType
    )

    private val _systemLogs = MutableStateFlow<List<SystemLog>>(emptyList())
    val systemLogs: StateFlow<List<SystemLog>> = _systemLogs.asStateFlow()

    init {
        viewModelScope.launch {
            rosRepository.feedbackEvents.collect(::handleFeedback)
        }
        viewModelScope.launch {
            connectionState.collect { if (it != ConnectionState.CONNECTED) _isRunning.value = false }
        }
    }

    private fun handleFeedback(feedback: RobotFeedback) {
        if (!feedback.error.isNullOrEmpty()) {
            // Carries a position too, but no step was completed.
            addSystemLog(SystemLog(System.currentTimeMillis(), "Robot", feedback.error, LogType.ERROR))
            // "busy" only refuses a new command: a sequence that is already under way carries on.
            if (!feedback.error.startsWith("busy") || currentFeedbackStepIndex == 0) _isRunning.value = false
        } else if (feedback.logMessage.isNullOrEmpty() ||
            feedback.movedRadius != 0.0f || feedback.movedAngle != 0.0f || feedback.errorVector != 0.0f
        ) {
            // All zeros without a log text is a real result: the robot is exactly at the origin.
            updateAutomationStepFeedback(feedback)
        }
        if (!feedback.logMessage.isNullOrEmpty()) {
            addSystemLog(parseLog(feedback.logMessage))
        }
    }

    // --- Diagnostics log ---------------------------------------------------

    /** Accepts "PSOC:<ERR|WRN|other>:<module>:<text>" or free-form text. */
    private fun parseLog(rawMessage: String): SystemLog {
        var type = LogType.INFO
        var tag = "System"
        var message = rawMessage

        if (rawMessage.startsWith("PSOC:")) {
            val parts = rawMessage.split(":", limit = 4)
            if (parts.size >= 4) {
                type = when (parts[1]) {
                    "ERR" -> LogType.ERROR
                    "WRN" -> LogType.WARNING
                    else -> LogType.INFO
                }
                tag = "PSoC ${parts[2]}"
                message = parts[3].trim()
            }
        } else {
            if (rawMessage.contains("ERROR") || rawMessage.contains("FATAL") || rawMessage.contains("ASSERT")) {
                type = LogType.ERROR
            } else if (rawMessage.contains("WARN")) {
                type = LogType.WARNING
            }
            tag = if (rawMessage.contains("#")) "PSoC" else "Pi/System"
            message = rawMessage.replace("#", "").trim()
        }

        return SystemLog(System.currentTimeMillis(), tag, message, type)
    }

    private fun addSystemLog(newLog: SystemLog) {
        val currentLogs = _systemLogs.value.toMutableList()
        currentLogs.add(0, newLog)
        // Not removeLast(): with compileSdk 35+ that is a method only Android 15+ has.
        if (currentLogs.size > 50) currentLogs.removeAt(currentLogs.lastIndex)
        _systemLogs.value = currentLogs

        if (newLog.type == LogType.ERROR) {
            setErrorMessage("${newLog.tag}: ${newLog.message}")
        }
    }

    fun clearLogs() {
        _systemLogs.value = emptyList()
    }

    // --- Power -------------------------------------------------------------

    fun sendShutdownCommand() {
        rosRepository.publish(RosRepository.TOPIC_SYSTEM, "SHUTDOWN")
        setErrorMessage("Shutdown signal sent to Robot.")
    }

    // --- mDNS discovery ----------------------------------------------------

    fun startDiscovery() {
        _discoveredDevices.value = emptyList()
        _isScanning.value = true

        discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                Log.d("NSD", "Service discovery started")
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                Log.d("NSD", "Service found: $service")
                if (service.serviceType.contains("_rosbridge._tcp")) {
                    nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                            Log.e("NSD", "Resolve failed: $errorCode")
                        }

                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            Log.d("NSD", "Resolve Succeeded. $serviceInfo")
                            val currentList = _discoveredDevices.value.toMutableList()
                            if (currentList.none { it.serviceName == serviceInfo.serviceName }) {
                                currentList.add(serviceInfo)
                                _discoveredDevices.value = currentList
                            }
                        }
                    })
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                Log.e("NSD", "service lost: $service")
                val currentList = _discoveredDevices.value.toMutableList()
                currentList.removeAll { it.serviceName == service.serviceName }
                _discoveredDevices.value = currentList
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _isScanning.value = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isScanning.value = false
                nsdManager.stopServiceDiscovery(this)
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                nsdManager.stopServiceDiscovery(this)
            }
        }

        try {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        } catch (e: Exception) {
            _errorMessage.value = "Discovery error: ${e.message}"
        }
    }

    fun stopDiscovery() {
        try {
            discoveryListener?.let { nsdManager.stopServiceDiscovery(it) }
        } catch (e: Exception) {
            // Listener was not registered; nothing to stop.
        }
        _isScanning.value = false
    }

    // --- Connection --------------------------------------------------------

    fun connect(ipAddress: String) {
        stopDiscovery()
        viewModelScope.launch {
            clearErrorMessage()
            rosRepository.connect(ipAddress)
        }
    }

    fun disconnect() {
        rosRepository.disconnect()
        clearErrorMessage()
    }

    fun setErrorMessage(message: String) {
        _errorMessage.value = message
    }

    fun clearErrorMessage() {
        _errorMessage.value = null
    }

    // --- Motion ------------------------------------------------------------

    fun sendManualMoveCommand(radius: Float, angle: Float) {
        rosRepository.publish(RosRepository.TOPIC_MOVE, Json.encodeToString(PolarMoveCommand(radius, angle)))
    }

    fun sendAutomationFile(automationFile: AutomationFile) {
        // Without the results of an earlier run.
        val steps = automationFile.steps.map { AutomationStep(it.slNo, it.radius, it.angle, it.delaySeconds) }
        currentFeedbackStepIndex = 0
        _automationStepsList.value = steps
        _isRunning.value = rosRepository.publish(RosRepository.TOPIC_MOVE, Json.encodeToString(AutomationFile(steps)))
    }

    fun addStep(radius: Float, angle: Float, delaySeconds: Long) {
        val steps = _automationStepsList.value
        _automationStepsList.value = steps + AutomationStep(steps.size + 1, radius, angle, delaySeconds)
    }

    fun removeStep(index: Int) {
        _automationStepsList.value = _automationStepsList.value
            .filterIndexed { i, _ -> i != index }
            .mapIndexed { i, step -> step.copy(slNo = i + 1) }
    }

    /**
     * Stops the running move and drops the rest of the sequence. The robot answers with a
     * "stopped" error if something was running; an idle robot does nothing.
     */
    fun abort() {
        if (rosRepository.publish(RosRepository.TOPIC_SYSTEM, "STOP")) {
            setErrorMessage("Stop sent")
        }
        // Later feedback must not be written into the step table.
        _isRunning.value = false
    }

    /** Feedback carries no step id: the n-th feedback is applied to the n-th step. */
    private fun updateAutomationStepFeedback(feedback: RobotFeedback) {
        val currentList = _automationStepsList.value.toMutableList()
        if (_isRunning.value && currentFeedbackStepIndex < currentList.size) {
            val stepToUpdate = currentList[currentFeedbackStepIndex]
            val rErrorVal = stepToUpdate.radius - feedback.movedRadius
            val aErrorVal = stepToUpdate.angle - feedback.movedAngle
            val updatedStep = stepToUpdate.copy(
                movedRadius = feedback.movedRadius.toDouble(),
                movedAngle = feedback.movedAngle.toDouble(),
                errorVector = String.format(Locale.US, "%.2f%%", feedback.errorVector),
                radiusError = String.format(Locale.US, "%.2f", rErrorVal),
                angleError = String.format(Locale.US, "%.2f", aErrorVal)
            )
            currentList[currentFeedbackStepIndex] = updatedStep
            _automationStepsList.value = currentList
            currentFeedbackStepIndex++
            if (currentFeedbackStepIndex == currentList.size) _isRunning.value = false
        }
    }

    fun updateStepsListForDisplay(steps: List<AutomationStep>) {
        _automationStepsList.value = steps
        clearErrorMessage()
    }

    // --- Report ------------------------------------------------------------

    fun exportToCsv(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val sb = StringBuilder()
                sb.append("Sl No,Target Radius (cm),Target Angle (deg),Delay (s),Actual Radius,Actual Angle,Radius Error %,Angle Error %\n")

                _automationStepsList.value.forEach { step ->
                    val actR = step.movedRadius?.let { String.format(Locale.US, "%.2f", it) } ?: "-"
                    val actA = step.movedAngle?.let { String.format(Locale.US, "%.2f", it) } ?: "-"

                    val rErr = if (step.radius != 0.0f && step.movedRadius != null) {
                        abs(((step.radius - step.movedRadius) / step.radius) * 100)
                    } else 0.0
                    val aErr = if (step.angle != 0.0f && step.movedAngle != null) {
                        abs(((step.angle - step.movedAngle) / step.angle) * 100)
                    } else 0.0

                    val rErrStr = if (step.movedRadius != null) String.format(Locale.US, "%.2f%%", rErr) else "-"
                    val aErrStr = if (step.movedAngle != null) String.format(Locale.US, "%.2f%%", aErr) else "-"

                    sb.append("${step.slNo},${step.radius},${step.angle},${step.delaySeconds},$actR,$actA,$rErrStr,$aErrStr\n")
                }

                context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                    outputStream.write(sb.toString().toByteArray())
                }
                setErrorMessage("Success: Report exported successfully!")
            } catch (e: Exception) {
                e.printStackTrace()
                setErrorMessage("Export Failed: ${e.message}")
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        disconnect()
        stopDiscovery()
    }
}
