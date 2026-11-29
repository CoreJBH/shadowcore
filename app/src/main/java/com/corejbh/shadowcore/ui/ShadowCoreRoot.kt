package com.corejbh.shadowcore.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.corejbh.shadowcore.core.AppGraph
import com.corejbh.shadowcore.ui.components.BottomNav
import com.corejbh.shadowcore.ui.components.ShadowBackground
import com.corejbh.shadowcore.ui.mine.MineScreen
import com.corejbh.shadowcore.ui.node.NodeScreen
import com.corejbh.shadowcore.ui.pulse.PulseScreen
import com.corejbh.shadowcore.ui.settings.SettingsScreen
import com.corejbh.shadowcore.ui.wallet.WalletScreen

private const val TAB_MINE = 0
private const val TAB_PULSE = 1
private const val TAB_WALLET = 2
private const val TAB_NODE = 3
private const val TAB_SETTINGS = 4

@Composable
fun ShadowCoreRoot(graph: AppGraph) {
    var tab by rememberSaveable { mutableIntStateOf(TAB_MINE) }

    Box(Modifier.fillMaxSize()) {
        ShadowBackground()
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars),
        ) {
            Box(Modifier.weight(1f)) {
                when (tab) {
                    TAB_MINE -> MineScreen(graph, onOpenSettings = { tab = TAB_SETTINGS })
                    TAB_PULSE -> PulseScreen(graph, onOpenSettings = { tab = TAB_SETTINGS })
                    TAB_WALLET -> WalletScreen(graph, onOpenSettings = { tab = TAB_SETTINGS })
                    TAB_NODE -> NodeScreen(graph, onOpenSettings = { tab = TAB_SETTINGS })
                    else -> SettingsScreen(graph)
                }
            }
            BottomNav(selected = tab, onSelect = { tab = it })
        }
    }
}
