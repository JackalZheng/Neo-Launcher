/*
 * This file is part of Neo Launcher
 * Copyright (c) 2026   Neo Launcher Team
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 */

package com.neoapps.neolauncher.groups.ui

import android.os.Handler
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.util.Executors.MAIN_EXECUTOR
import com.android.launcher3.util.Executors.MODEL_EXECUTOR
import com.neoapps.neolauncher.groups.AutoCategorizer

/** tw3: confirmation dialog + background run for "Auto-categorize". */
@Composable
fun AutoCategorizeDialog(
    open: MutableState<Boolean>,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    var createMissing by remember { mutableStateOf(true) }
    var running by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!running) open.value = false },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = { Text(text = stringResource(id = R.string.auto_categorize_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text = stringResource(id = R.string.auto_categorize_message))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = createMissing,
                            enabled = !running,
                            role = Role.Checkbox,
                            onValueChange = { createMissing = it },
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = createMissing, onCheckedChange = null, enabled = !running)
                    Text(
                        text = stringResource(id = R.string.auto_categorize_create_missing),
                        modifier = Modifier.padding(start = 12.dp),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !running,
                onClick = {
                    running = true
                    val appContext = context.applicationContext
                    val create = createMissing
                    Utilities.postAsyncCallback(Handler(MODEL_EXECUTOR.looper)) {
                        val plan = try {
                            AutoCategorizer.computePlan(appContext, create)
                        } catch (t: Throwable) {
                            null
                        }
                        MAIN_EXECUTOR.execute {
                            var count = 0
                            var newTabs = 0
                            if (plan != null) {
                                try {
                                    count = AutoCategorizer.applyPlan(appContext, plan)
                                    newTabs = if (count > 0) plan.newTabCount else 0
                                } catch (t: Throwable) {
                                    count = 0
                                }
                            }
                            val msg = if (count > 0) {
                                if (newTabs > 0) {
                                    appContext.getString(R.string.auto_categorize_done_new, count, newTabs)
                                } else {
                                    appContext.getString(R.string.auto_categorize_done, count)
                                }
                            } else {
                                appContext.getString(R.string.auto_categorize_nothing)
                            }
                            Toast.makeText(appContext, msg, Toast.LENGTH_LONG).show()
                            running = false
                            open.value = false
                            onDone()
                        }
                    }
                },
            ) { Text(text = stringResource(id = android.R.string.ok)) }
        },
        dismissButton = {
            TextButton(enabled = !running, onClick = { open.value = false }) {
                Text(text = stringResource(id = android.R.string.cancel))
            }
        },
    )
}
