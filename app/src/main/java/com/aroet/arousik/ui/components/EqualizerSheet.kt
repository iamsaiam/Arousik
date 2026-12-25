package com.aroet.arousik.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aroet.arousik.ui.theme.LocalArousikTokens
import com.aroet.arousik.viewmodel.MusicViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(
    viewModel: MusicViewModel,
    onDismiss: () -> Unit
) {
    val tokens = LocalArousikTokens.current
    val isEqEnabled by viewModel.isEqEnabled.collectAsState()
    val eqPreset by viewModel.eqPreset.collectAsState()
    val bassBoost by viewModel.bassBoostLevel.collectAsState()
    val virtualizer by viewModel.virtualizerLevel.collectAsState()
    val loudnessGain by viewModel.loudnessGain.collectAsState()

    val presets = remember {
        listOf("Normal", "Flat", "Bass Booster", "Rock", "Pop", "Jazz", "Classical", "Heavy Metal", "Vocal")
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = tokens.surface1,
        scrimColor = Color.Black.copy(alpha = 0.65f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = tokens.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Pro Audio FX & Equalizer",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = tokens.textPrimary
                        )
                        Text(
                            text = if (isEqEnabled) "DSP Active • 5-Band Hardware EQ" else "Equalizer Disabled",
                            fontSize = 12.sp,
                            color = if (isEqEnabled) tokens.primaryLight else tokens.textSecondary
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = isEqEnabled,
                        onCheckedChange = { viewModel.toggleEqEnabled() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = tokens.background,
                            checkedTrackColor = tokens.primary,
                            uncheckedThumbColor = tokens.textMuted,
                            uncheckedTrackColor = tokens.surface3
                        )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = tokens.textPrimary)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Presets Selector
            Text("Presets", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = tokens.textSecondary)
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(presets) { preset ->
                    val isSelected = eqPreset.equals(preset, ignoreCase = true)
                    FilterChip(
                        selected = isSelected,
                        onClick = { viewModel.setEqPreset(preset) },
                        enabled = isEqEnabled,
                        label = {
                            Text(
                                text = preset,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = tokens.primary,
                            selectedLabelColor = tokens.background,
                            containerColor = tokens.surface2,
                            labelColor = tokens.textSecondary
                        ),
                        shape = RoundedCornerShape(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 5-Band Frequency Sliders
            Text("5-Band Frequency Spectrum", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = tokens.textSecondary)
            Spacer(modifier = Modifier.height(12.dp))

            val bands = remember {
                listOf(
                    Pair(0.toShort(), "60 Hz"),
                    Pair(1.toShort(), "230 Hz"),
                    Pair(2.toShort(), "910 Hz"),
                    Pair(3.toShort(), "3.6 kHz"),
                    Pair(4.toShort(), "14 kHz")
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(tokens.surface2)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                bands.forEach { (bandIndex, freqLabel) ->
                    var sliderVal by remember { mutableFloatStateOf(0f) }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "${sliderVal.toInt()} dB",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = tokens.primaryLight
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Slider(
                            value = sliderVal,
                            onValueChange = { newDb ->
                                sliderVal = newDb
                                val milliBel = (newDb * 100).toInt().toShort()
                                viewModel.setEqBandLevel(bandIndex, milliBel)
                            },
                            valueRange = -15f..15f,
                            enabled = isEqEnabled,
                            colors = SliderDefaults.colors(
                                thumbColor = tokens.primaryLight,
                                activeTrackColor = tokens.primary,
                                inactiveTrackColor = tokens.outline.copy(alpha = 0.3f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .width(120.dp)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = freqLabel,
                            fontSize = 11.sp,
                            color = tokens.textSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Bass Boost, Virtualizer & Volume Amplifier
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = tokens.surface2)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    // Loudness Amplifier
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("⚡ Volume Boost (Amplifier)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = tokens.textPrimary)
                        Text("+$loudnessGain%", fontWeight = FontWeight.Bold, color = tokens.primaryLight)
                    }
                    Slider(
                        value = loudnessGain.toFloat(),
                        onValueChange = { viewModel.setLoudnessGain(it.toInt()) },
                        valueRange = 0f..100f,
                        enabled = isEqEnabled,
                        colors = SliderDefaults.colors(
                            thumbColor = tokens.primaryLight,
                            activeTrackColor = tokens.primary,
                            inactiveTrackColor = tokens.outline.copy(alpha = 0.3f)
                        )
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("🔊 Bass Boost", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = tokens.textPrimary)
                        Text("$bassBoost%", fontWeight = FontWeight.Bold, color = tokens.accentRose)
                    }
                    Slider(
                        value = bassBoost.toFloat(),
                        onValueChange = { viewModel.setBassBoost(it.toInt()) },
                        valueRange = 0f..100f,
                        enabled = isEqEnabled,
                        colors = SliderDefaults.colors(
                            thumbColor = tokens.accentRose,
                            activeTrackColor = tokens.accentRose,
                            inactiveTrackColor = tokens.outline.copy(alpha = 0.3f)
                        )
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("🎧 3D Spatial Virtualizer", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = tokens.textPrimary)
                        Text("$virtualizer%", fontWeight = FontWeight.Bold, color = tokens.accentCyan)
                    }
                    Slider(
                        value = virtualizer.toFloat(),
                        onValueChange = { viewModel.setVirtualizer(it.toInt()) },
                        valueRange = 0f..100f,
                        enabled = isEqEnabled,
                        colors = SliderDefaults.colors(
                            thumbColor = tokens.accentCyan,
                            activeTrackColor = tokens.accentCyan,
                            inactiveTrackColor = tokens.outline.copy(alpha = 0.3f)
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
