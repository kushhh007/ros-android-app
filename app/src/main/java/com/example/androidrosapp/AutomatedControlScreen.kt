package com.example.androidrosapp

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.apache.poi.ss.usermodel.WorkbookFactory
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
fun AutomatedControlScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val automationSteps by viewModel.automationStepsList.collectAsState()
    val isConnected by viewModel.isConnected.collectAsState()
    val isRunning by viewModel.isRunning.collectAsState()
    var stepToRemove by remember { mutableStateOf<Int?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            val steps = parseExcelFile(context, it)
            if (steps.isNotEmpty()) {
                viewModel.updateStepsListForDisplay(steps)
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        uri?.let { viewModel.exportToCsv(context, it) }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Automation", style = MaterialTheme.typography.titleMedium, fontSize = 20.sp)

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    importLauncher.launch(
                        arrayOf(
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            "application/vnd.ms-excel"
                        )
                    )
                },
                enabled = !isRunning,
                modifier = Modifier.weight(1f)
            ) { Text("Load Excel") }

            Button(
                onClick = {
                    val dateFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US)
                    val timestamp = dateFormat.format(Date())
                    val fileName = "Robot_Report_$timestamp.csv"
                    exportLauncher.launch(fileName)
                },
                enabled = automationSteps.isNotEmpty(),
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Export")
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val automationFile = AutomationFile(steps = automationSteps)
                    viewModel.sendAutomationFile(automationFile)
                },
                enabled = isConnected && !isRunning && automationSteps.isNotEmpty(),
                modifier = Modifier.weight(1f)
            ) { Text(if (isRunning) "Running..." else "Send") }

            Button(
                onClick = { viewModel.abort() },
                enabled = isConnected,
                colors = ButtonDefaults.buttonColors(containerColor = Color.Red, contentColor = Color.White),
                modifier = Modifier.weight(1f)
            ) { Text("Abort") }
        }

        AddPointRow(enabled = !isRunning, onAdd = viewModel::addStep)

        // Table header
        Row(modifier = Modifier.fillMaxWidth().background(Color.LightGray).padding(8.dp)) {
            val headerSize = 12.sp
            Text("#", Modifier.weight(0.35f), fontWeight = FontWeight.Bold, fontSize = headerSize, textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
            Text("Rad", Modifier.weight(0.6f), fontWeight = FontWeight.Bold, fontSize = headerSize, textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
            Text("Ang", Modifier.weight(0.6f), fontWeight = FontWeight.Bold, fontSize = headerSize, textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
            Text("Dly", Modifier.weight(0.5f), fontWeight = FontWeight.Bold, fontSize = headerSize, textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
            Text("Act.R", Modifier.weight(0.7f), fontWeight = FontWeight.Bold, fontSize = headerSize, textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
            Text("Act.A", Modifier.weight(0.7f), fontWeight = FontWeight.Bold, fontSize = headerSize, textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
            Text("R.Err%", Modifier.weight(0.7f), fontWeight = FontWeight.Bold, fontSize = headerSize, textAlign = TextAlign.Center, color = Color.Red, maxLines = 1, softWrap = false)
            Text("A.Err%", Modifier.weight(0.7f), fontWeight = FontWeight.Bold, fontSize = headerSize, textAlign = TextAlign.Center, color = Color.Red, maxLines = 1, softWrap = false)
        }

        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f).border(1.dp, Color.Gray)) {
            itemsIndexed(automationSteps) { index, step ->
                AutomationStepRow(
                    step,
                    Modifier.clickable(enabled = !isRunning, onClickLabel = "Remove point") { stepToRemove = index }
                )
                Divider(color = Color.LightGray)
            }
        }

        if (automationSteps.isNotEmpty() && !isRunning) {
            Text("Tap a point to remove it", style = MaterialTheme.typography.bodySmall)
        }
    }

    stepToRemove?.let { index ->
        AlertDialog(
            onDismissRequest = { stepToRemove = null },
            title = { Text("Remove point ${index + 1}?") },
            confirmButton = {
                TextButton(onClick = { viewModel.removeStep(index); stepToRemove = null }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.updateStepsListForDisplay(emptyList()); stepToRemove = null }) {
                    Text("Remove all")
                }
                TextButton(onClick = { stepToRemove = null }) { Text("Cancel") }
            }
        )
    }
}

/** Types one point into the list. An empty delay means 0 s. */
@Composable
fun AddPointRow(enabled: Boolean, onAdd: (Float, Float, Long) -> Unit) {
    var radiusInput by remember { mutableStateOf("") }
    var angleInput by remember { mutableStateOf("") }
    var delayInput by remember { mutableStateOf("") }
    val radiusFocus = remember { FocusRequester() }

    val radius = radiusInput.toFloatOrNull()
    val angle = angleInput.toFloatOrNull()
    val delay = if (delayInput.isEmpty()) 0L else delayInput.toLongOrNull()
    val numbers = KeyboardOptions(keyboardType = KeyboardType.Number)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(radiusInput, { radiusInput = it }, Modifier.weight(1f).focusRequester(radiusFocus), enabled,
            label = { Text("cm") }, keyboardOptions = numbers, singleLine = true)
        OutlinedTextField(angleInput, { angleInput = it }, Modifier.weight(1f), enabled,
            label = { Text("deg") }, keyboardOptions = numbers, singleLine = true)
        OutlinedTextField(delayInput, { delayInput = it }, Modifier.weight(1f), enabled,
            label = { Text("wait s") }, keyboardOptions = numbers, singleLine = true)
        FilledIconButton(
            onClick = {
                if (radius != null && angle != null && delay != null) {
                    onAdd(radius, angle, delay)
                    radiusInput = ""
                    angleInput = ""
                    delayInput = ""
                    radiusFocus.requestFocus()
                }
            },
            enabled = enabled && radius != null && angle != null && delay != null
        ) { Icon(Icons.Default.Add, contentDescription = "Add point") }
    }
}

@Composable
fun AutomationStepRow(step: AutomationStep, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val dataSize = 13.sp
        Text("${step.slNo}", Modifier.weight(0.35f), fontSize = dataSize, textAlign = TextAlign.Center)
        Text("${step.radius}", Modifier.weight(0.6f), fontSize = dataSize, textAlign = TextAlign.Center)
        Text("${step.angle}", Modifier.weight(0.6f), fontSize = dataSize, textAlign = TextAlign.Center)
        Text("${step.delaySeconds}", Modifier.weight(0.5f), fontSize = dataSize, textAlign = TextAlign.Center)

        Text(
            text = step.movedRadius?.let { String.format(Locale.US, "%.2f", it) } ?: "-",
            modifier = Modifier.weight(0.7f),
            fontSize = dataSize,
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = step.movedAngle?.let { String.format(Locale.US, "%.2f", it) } ?: "-",
            modifier = Modifier.weight(0.7f),
            fontSize = dataSize,
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = calculatePercentage(step.radius, step.movedRadius),
            modifier = Modifier.weight(0.7f),
            fontSize = dataSize,
            textAlign = TextAlign.Center,
            color = Color.Red
        )
        Text(
            text = calculatePercentage(step.angle, step.movedAngle),
            modifier = Modifier.weight(0.7f),
            fontSize = dataSize,
            textAlign = TextAlign.Center,
            color = Color.Red
        )
    }
}

/** Absolute percentage error; "-" when there is no feedback or no target. */
fun calculatePercentage(target: Float, actual: Double?): String {
    if (actual == null) return "-"
    if (target == 0f) return "-"
    val diff = target - actual
    val percentage = abs((diff / target) * 100)
    return String.format(Locale.US, "%.2f%%", percentage)
}

/**
 * Reads the first sheet of an .xls/.xlsx file. Row 1 is a header; the columns are
 * Sl No | Radius (cm) | Angle (deg) | Delay (s).
 */
fun parseExcelFile(context: Context, uri: Uri): List<AutomationStep> {
    val steps = mutableListOf<AutomationStep>()
    try {
        val inputStream = context.contentResolver.openInputStream(uri)
        if (inputStream != null) {
            val workbook = WorkbookFactory.create(inputStream)
            val sheet = workbook.getSheetAt(0)
            for (row in sheet) {
                if (row.rowNum == 0) continue
                val slNo = row.getCell(0)?.numericCellValue?.toInt() ?: 0
                val radius = row.getCell(1)?.numericCellValue?.toFloat() ?: 0f
                val angle = row.getCell(2)?.numericCellValue?.toFloat() ?: 0f
                val delay = row.getCell(3)?.numericCellValue?.toLong() ?: 0L
                steps.add(AutomationStep(slNo, radius, angle, delay))
            }
            workbook.close()
            inputStream.close()
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
    return steps
}
