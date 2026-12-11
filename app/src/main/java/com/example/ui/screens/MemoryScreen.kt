package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.UiState
import com.example.data.model.UserMemory
import com.example.ui.JarvisViewModel
import com.example.ui.components.GlassCard
import com.example.ui.components.TelemetryBadge
import com.example.ui.theme.AlertCrimson
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SurfaceNavy
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun MemoryScreen(
    viewModel: JarvisViewModel,
    modifier: Modifier = Modifier
) {
    val memoriesState by viewModel.memoriesState.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("NEURAL MEMORY", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                TelemetryBadge(label = "USER-APPROVED PERSONALIZATION", dotColor = CyanGlow)
            }
            Row {
                IconButton(
                    onClick = { showAddDialog = true },
                    modifier = Modifier.testTag("add_memory_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Add memory", tint = CyanGlow)
                }
                IconButton(
                    onClick = { showClearConfirm = true },
                    modifier = Modifier.testTag("clear_memory_button")
                ) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear all memories", tint = AlertCrimson)
                }
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "JARVIS stores only your approved preferences and facts here so every conversation stays personalized across devices. You have full control to edit or erase any entry.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }

        when (val state = memoriesState) {
            is UiState.Loading -> {
                CircularProgressIndicator(color = CyanGlow)
            }
            is UiState.Error -> {
                Text(text = state.message, color = AlertCrimson, style = MaterialTheme.typography.bodyMedium)
            }
            is UiState.Success -> {
                val list = state.data
                if (list.isEmpty()) {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Filled.Memory, contentDescription = null, tint = CyanGlow)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("No saved memories yet", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Tap + above or say \"Hey JARVIS, remember that I prefer concise replies.\"",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = { showAddDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = CyanGlow, contentColor = ObsidianBlack)
                            ) {
                                Text("Add First Memory", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(list, key = { it.id }) { memory ->
                            MemoryCard(
                                memory = memory,
                                onDelete = { viewModel.deleteMemory(memory.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var keyText by remember { mutableStateOf("") }
        var valueText by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("preference") }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = DeepNavy,
            title = { Text("Add JARVIS Memory", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = keyText,
                        onValueChange = { keyText = it },
                        label = { Text("Label (e.g. Home City, Coding Stack)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = valueText,
                        onValueChange = { valueText = it },
                        label = { Text("Detail to remember") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("preference", "personal", "routine").forEach { cat ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { category = cat },
                                label = { Text(cat.replaceFirstChar { it.uppercase() }) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (keyText.isNotBlank() && valueText.isNotBlank()) {
                            viewModel.addMemory(keyText, valueText, category)
                            showAddDialog = false
                        }
                    }
                ) { Text("Save", color = CyanGlow) }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = DeepNavy,
            title = { Text("Erase All Memories?", color = TextPrimary) },
            text = { Text("This permanently deletes all saved preferences and facts from your JARVIS memory bank.", color = TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    viewModel.clearAllMemories()
                }) { Text("Erase All", color = AlertCrimson) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel", color = CyanGlow) }
            }
        )
    }
}

@Composable
private fun MemoryCard(
    memory: UserMemory,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceNavy.copy(alpha = 0.8f),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(memory.key, style = MaterialTheme.typography.titleMedium, color = CyanGlow)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = memory.category.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(memory.value, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete memory", tint = AlertCrimson)
            }
        }
    }
}
