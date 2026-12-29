package com.example.androidrosapp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

@Composable
fun ManualControlScreen(viewModel: MainViewModel) {
    var radiusInput by remember { mutableStateOf("") }
    var angleInput by remember { mutableStateOf("") }

    val feedback by viewModel.robotFeedback.collectAsState()
    val isConnected by viewModel.isConnected.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()

    val targetRadius = radiusInput.toFloatOrNull() ?: 0f
    val targetAngle = angleInput.toFloatOrNull() ?: 0f

    val radiusErrorStr = calculateManualPercentage(targetRadius, feedback.movedRadius.toDouble())
    val angleErrorStr = calculateManualPercentage(targetAngle, feedback.movedAngle.toDouble())
    val movedRadiusStr = String.format(Locale.US, "%.2f", feedback.movedRadius)
    val movedAngleStr = String.format(Locale.US, "%.2f", feedback.movedAngle)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Manual Control", fontSize = 22.sp, fontWeight = FontWeight.Bold)

        OutlinedTextField(
            value = radiusInput,
            onValueChange = { radiusInput = it },
            label = { Text("Radius (cm)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = angleInput,
            onValueChange = { angleInput = it },
            label = { Text("Angle (deg)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { viewModel.sendManualMoveCommand(targetRadius, targetAngle) },
                enabled = isConnected,
                modifier = Modifier.weight(1f).height(50.dp)
            ) { Text("MOVE ROBOT") }

            Button(
                onClick = {
                    viewModel.abort()
                    radiusInput = ""
                    angleInput = ""
                },
                enabled = isConnected,
                colors = ButtonDefaults.buttonColors(containerColor = Color.Red, contentColor = Color.White),
                modifier = Modifier.weight(1f).height(50.dp)
            ) { Text("ABORT") }
        }

        Divider(modifier = Modifier.padding(vertical = 16.dp))

        Text("Real-time Telemetry", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TelemetryBox("Moved Radius", movedRadiusStr)
            TelemetryBox("Moved Angle", movedAngleStr)
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TelemetryBox("Radius Error %", radiusErrorStr, isError = true)
            TelemetryBox("Angle Error %", angleErrorStr, isError = true)
        }

        if (!errorMessage.isNullOrEmpty()) {
            Text(
                text = "$errorMessage",
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }
}

/** Signed percentage error; "-" when there is no target to compare against. */
fun calculateManualPercentage(target: Float, actual: Double): String {
    if (target == 0f) return "-"
    val diff = target - actual
    val percentage = (diff / target) * 100
    return String.format(Locale.US, "%.2f%%", percentage)
}

@Composable
fun TelemetryBox(label: String, value: String, isError: Boolean = false) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isError) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.secondaryContainer
        ),
        modifier = Modifier.width(160.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        }
    }
}
