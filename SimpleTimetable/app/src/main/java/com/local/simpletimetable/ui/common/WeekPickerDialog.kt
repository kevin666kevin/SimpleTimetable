package com.local.simpletimetable.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.local.simpletimetable.domain.WeekCalculator

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeekPickerDialog(
    initialWeeks: Set<Int>,
    totalWeeks: Int,
    onDismiss: () -> Unit,
    onConfirm: (Set<Int>) -> Unit,
) {
    val safeTotal = totalWeeks.coerceIn(1, 30)
    var selected by remember(initialWeeks) { mutableStateOf(initialWeeks.filter { it in 1..safeTotal }.toSet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("选择上课周次", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = WeekCalculator.formatWeeks(selected),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        text = {
            Column {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val allSet = (1..safeTotal).toSet()
                    val oddSet = (1..safeTotal step 2).toSet()
                    val evenSet = (2..safeTotal step 2).toSet()
                    FilterChip(
                        selected = selected == allSet,
                        onClick = { selected = allSet },
                        label = { Text("全选") },
                    )
                    FilterChip(
                        selected = selected == oddSet,
                        onClick = { selected = oddSet },
                        label = { Text("单周") },
                    )
                    FilterChip(
                        selected = selected == evenSet,
                        onClick = { selected = evenSet },
                        label = { Text("双周") },
                    )
                    FilterChip(
                        selected = selected.isEmpty(),
                        onClick = { selected = emptySet() },
                        label = { Text("清空") },
                    )
                }

                Spacer(Modifier.height(10.dp))

                LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items((1..safeTotal).toList()) { week ->
                        val isSelected = week in selected
                        Box(
                            modifier = Modifier
                                .height(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .clickable {
                                    selected = if (isSelected) selected - week else selected + week
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "$week",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(selected) },
                enabled = selected.isNotEmpty(),
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) {
                    Text("取消")
                }
            }
        },
    )
}
