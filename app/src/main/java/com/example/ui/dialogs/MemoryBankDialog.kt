package com.example.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.local.MemoryEntity
import com.example.ui.theme.BorderDim
import com.example.ui.theme.DeepVoid
import com.example.ui.theme.HologramDark
import com.example.ui.theme.TextHoloCyan
import com.example.ui.theme.TextHoloDim
import com.example.ui.theme.TextHoloWhite

@Composable
fun MemoryBankDialog(
    memories: List<MemoryEntity>,
    accentColor: Color,
    onSaveMemory: (String, String, String) -> Unit,
    onDeleteMemory: (MemoryEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var newKey by remember { mutableStateOf("") }
    var newValue by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var showAddForm by remember { mutableStateOf(false) }

    val filteredMemories = remember(memories, searchQuery) {
        if (searchQuery.isBlank()) memories
        else memories.filter {
            it.key.contains(searchQuery, ignoreCase = true) ||
                it.value.contains(searchQuery, ignoreCase = true) ||
                it.category.contains(searchQuery, ignoreCase = true)
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = accentColor,
        unfocusedBorderColor = BorderDim,
        focusedTextColor = TextHoloWhite,
        unfocusedTextColor = TextHoloCyan,
        focusedLabelColor = accentColor,
        unfocusedLabelColor = TextHoloDim,
        cursorColor = accentColor
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = DeepVoid,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.5.dp, accentColor, RoundedCornerShape(12.dp))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "🧠 QUANTUM MEMORY BANK",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_memory_bank_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Memory Bank",
                            tint = TextHoloDim
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Search & Add Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(
                                "Filter memories...",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = TextHoloDim
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("memory_search_input"),
                        singleLine = true,
                        colors = fieldColors
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(
                        onClick = { showAddForm = !showAddForm },
                        modifier = Modifier
                            .size(48.dp)
                            .background(accentColor.copy(alpha = 0.2f), RoundedCornerShape(6.dp))
                            .border(1.dp, accentColor, RoundedCornerShape(6.dp))
                            .testTag("toggle_add_memory_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add Memory",
                            tint = accentColor
                        )
                    }
                }

                if (showAddForm) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(HologramDark, RoundedCornerShape(8.dp))
                            .border(1.dp, BorderDim, RoundedCornerShape(8.dp))
                            .padding(8.dp)
                    ) {
                        Column {
                            OutlinedTextField(
                                value = newKey,
                                onValueChange = { newKey = it },
                                label = { Text("Topic / Key (e.g. Favorite Food)", fontSize = 10.sp, fontFamily = FontFamily.Monospace) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("memory_key_input"),
                                singleLine = true,
                                colors = fieldColors
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            OutlinedTextField(
                                value = newValue,
                                onValueChange = { newValue = it },
                                label = { Text("Value (e.g. Shawarma)", fontSize = 10.sp, fontFamily = FontFamily.Monospace) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("memory_val_input"),
                                singleLine = true,
                                colors = fieldColors
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    if (newKey.isNotBlank() && newValue.isNotBlank()) {
                                        onSaveMemory("CUSTOM", newKey, newValue)
                                        newKey = ""
                                        newValue = ""
                                        showAddForm = false
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("save_memory_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = accentColor)
                            ) {
                                Text("COMMIT TO MEMORY", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Color.Black)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Memory Items List
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .testTag("memory_list")
                ) {
                    if (filteredMemories.isEmpty()) {
                        item {
                            Text(
                                text = "No matching records found in databank.",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = TextHoloDim,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    } else {
                        items(filteredMemories, key = { it.id }) { mem ->
                            MemoryRow(mem, accentColor, onDeleteMemory)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MemoryRow(
    memory: MemoryEntity,
    accentColor: Color,
    onDelete: (MemoryEntity) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .background(HologramDark, RoundedCornerShape(4.dp))
            .border(1.dp, BorderDim, RoundedCornerShape(4.dp))
            .padding(start = 8.dp, top = 4.dp, bottom = 4.dp, end = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${memory.category}: ${memory.key}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = accentColor
                )
                Text(
                    text = memory.value,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = TextHoloWhite
                )
            }
            IconButton(
                onClick = { onDelete(memory) },
                modifier = Modifier.testTag("delete_memory_button_${memory.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete Memory ${memory.key}",
                    tint = Color(0xFFFF3366),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
