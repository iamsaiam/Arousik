package com.aroet.arousik.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.aroet.arousik.ui.components.ThemeSelectionSheet
import com.aroet.arousik.ui.theme.AppTheme
import com.aroet.arousik.ui.theme.LocalArousikTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    trashedCount: Int,
    onBack: () -> Unit,
    onOpenRecycleBin: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onRescanLibrary: () -> Unit,
    currentTheme: AppTheme,
    onThemeSelected: (AppTheme) -> Unit
) {
    val tokens = LocalArousikTokens.current
    val context = LocalContext.current
    val versionName = remember(context) {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
    }
    var showThemeSheet by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        tokens.backgroundGradientStart,
                        tokens.surface1,
                        tokens.background
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Bar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color.Transparent
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = tokens.textPrimary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Settings",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = tokens.textPrimary
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // SECTION 1: LIBRARY & STORAGE
                item {
                    SettingsSectionHeader(title = "LIBRARY & STORAGE")
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsItemCard(
                        icon = Icons.Default.DeleteSweep,
                        title = "Recycle Bin / Trash",
                        subtitle = if (trashedCount > 0) "$trashedCount deleted audio item(s)" else "Trash is empty",
                        onClick = onOpenRecycleBin
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsItemCard(
                        icon = Icons.Default.Refresh,
                        title = "Rescan Music Library",
                        subtitle = "Scan device storage for new audio tracks",
                        onClick = onRescanLibrary
                    )
                }

                // SECTION: APPEARANCE
                item {
                    SettingsSectionHeader(title = "APPEARANCE")
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsItemCard(
                        icon = Icons.Default.Palette,
                        title = "Theme",
                        subtitle = currentTheme.displayName,
                        onClick = { showThemeSheet = true }
                    )
                }

                // SECTION 2: AUDIO & SOUND FX
                item {
                    SettingsSectionHeader(title = "AUDIO & EQUALIZER")
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsItemCard(
                        icon = Icons.Default.GraphicEq,
                        title = "5-Band Equalizer & Bass Boost",
                        subtitle = "Hardware DSP, Bass Booster & Spatial 3D",
                        onClick = onOpenEqualizer
                    )
                }

                // SECTION 3: ABOUT & APP INFO
                item {
                    SettingsSectionHeader(title = "ABOUT & GENERAL")
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsItemCard(
                        icon = Icons.Default.Info,
                        title = "About Arousik",
                        subtitle = "Version $versionName • High-Fidelity Offline Player",
                        onClick = {}
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(24.dp))
                    Text(
                        text = "Arousik Music Player • Version $versionName",
                        fontSize = 12.sp,
                        color = tokens.textMuted,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    if (showThemeSheet) {
        ThemeSelectionSheet(
            currentTheme = currentTheme,
            onThemeSelected = {
                onThemeSelected(it)
                showThemeSheet = false
            },
            onDismiss = { showThemeSheet = false }
        )
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    val tokens = LocalArousikTokens.current
    Text(
        text = title,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = tokens.primaryLight,
        letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 4.dp)
    )
}

@Composable
private fun SettingsItemCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val tokens = LocalArousikTokens.current

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = tokens.surface2)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(tokens.primary.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tokens.primaryLight,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = tokens.textPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = tokens.textSecondary
                )
            }
            if (trailingContent != null) {
                trailingContent()
                Spacer(modifier = Modifier.width(8.dp))
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = tokens.textMuted,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
