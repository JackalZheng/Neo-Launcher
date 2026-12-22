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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.android.launcher3.R
import com.android.launcher3.util.ComponentKey
import com.neoapps.neolauncher.compose.components.DialogNegativeButton
import com.neoapps.neolauncher.compose.components.DialogPositiveButton
import com.neoapps.neolauncher.compose.components.ListItemWithCheckbox
import com.neoapps.neolauncher.groups.category.DrawerTabs
import com.neoapps.neolauncher.preferences.NeoPrefs

/**
 * tw3: lets the user pick which custom drawer tabs an app belongs to.
 * Writes into the existing tab "items" storage and saves, which triggers a tab reload.
 *
 * Uses a single non-lazy, vertically scrollable [Column]: the bottom sheet measures its content
 * with unbounded height, so a nested vertically scrollable list (LazyColumn in LazyColumn) would
 * crash with "infinite maximum height constraints". The number of custom tabs is small, so
 * composing all rows is cheap.
 */
@Composable
fun AppTabsPickerSheet(
    componentKey: ComponentKey,
    appLabel: String,
    onClose: () -> Unit,
) {
    val prefs = NeoPrefs.getInstance()
    val tabsModel = prefs.drawerTabs
    val customTabs = remember {
        if (tabsModel.isEnabled) {
            tabsModel.groups.filterIsInstance<DrawerTabs.CustomTab>()
        } else {
            emptyList()
        }
    }
    val checked = remember {
        mutableStateMapOf<DrawerTabs.CustomTab, Boolean>().apply {
            customTabs.forEach { put(it, it.contents.value().contains(componentKey)) }
        }
    }

    Column(
        modifier = Modifier
            .padding(horizontal = 8.dp, vertical = 16.dp)
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.systemBars)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(id = R.string.app_drawer_tabs_title),
            modifier = Modifier.fillMaxWidth(),
            color = Color(prefs.profileNeoTheme.getValue().getColor()),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        if (appLabel.isNotEmpty()) {
            Text(
                text = appLabel,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        if (customTabs.isEmpty()) {
            Text(
                text = stringResource(id = R.string.app_drawer_tabs_none),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
        } else {
            customTabs.forEach { tab ->
                val isChecked = checked[tab] == true
                ListItemWithCheckbox(
                    title = tab.title,
                    checkBox = true,
                    checked = isChecked,
                    onCheck = { checked[tab] = it },
                    onClick = { checked[tab] = !isChecked },
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            DialogNegativeButton(onClick = onClose)
            if (customTabs.isNotEmpty()) {
                DialogPositiveButton(
                    textId = R.string.tab_bottom_sheet_save,
                    onClick = {
                        var changed = false
                        customTabs.forEach { tab ->
                            // Only touch tabs that still exist (e.g. not deleted meanwhile)
                            if (tab in tabsModel.groups) {
                                val want = checked[tab] == true
                                val items = tab.contents.value()
                                val has = items.contains(componentKey)
                                if (want && !has) {
                                    tab.contents.value = HashSet(items).apply { add(componentKey) }
                                    changed = true
                                } else if (!want && has) {
                                    tab.contents.value = HashSet(items).apply { remove(componentKey) }
                                    changed = true
                                }
                            }
                        }
                        if (changed) {
                            tabsModel.saveToJson()
                            prefs.reloadTabs()
                        }
                        onClose()
                    },
                )
            }
        }
    }
}
