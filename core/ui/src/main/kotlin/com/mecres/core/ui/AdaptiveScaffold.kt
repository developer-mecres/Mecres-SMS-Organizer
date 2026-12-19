package com.mecres.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import com.mecres.core.common.NavigationKind
import com.mecres.core.common.WindowLayout

data class NavDestination(val key: String, val label: String, val icon: ImageVector)

/** Bottom bar < 600dp, rail 600-1199dp (two panes from 700dp), permanent drawer >= 1200dp (handoff S4). */
@Composable
fun AdaptiveScaffold(
    destinations: List<NavDestination>,
    selected: String,
    onSelect: (String) -> Unit,
    content: @Composable (panes: Int) -> Unit,
) {
    currentWindowAdaptiveInfo() // keeps recomposition in step with window changes
    val layout = WindowLayout.forWidthDp(LocalConfiguration.current.screenWidthDp)
    when (layout.navigation) {
        NavigationKind.BOTTOM_BAR -> Scaffold(bottomBar = {
            NavigationBar(Modifier.testTag("nav_bottom")) {
                destinations.forEach { d -> NavigationBarItem(selected = d.key == selected, onClick = { onSelect(d.key) }, icon = { Icon(d.icon, null) }, label = { Text(d.label) }) }
            }
        }) { padding -> Box(Modifier.padding(padding)) { content(layout.panes) } }
        NavigationKind.RAIL -> Row(Modifier.fillMaxSize()) {
            NavigationRail(Modifier.testTag("nav_rail")) {
                destinations.forEach { d -> NavigationRailItem(selected = d.key == selected, onClick = { onSelect(d.key) }, icon = { Icon(d.icon, null) }, label = { Text(d.label) }) }
            }
            content(layout.panes)
        }
        NavigationKind.DRAWER -> PermanentNavigationDrawer(drawerContent = {
            PermanentDrawerSheet(Modifier.testTag("nav_drawer")) {
                destinations.forEach { d -> NavigationDrawerItem(label = { Text(d.label) }, selected = d.key == selected, onClick = { onSelect(d.key) }, icon = { Icon(d.icon, null) }) }
            }
        }) { content(layout.panes) }
    }
}
