package ds.cooltool.cockpit.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Cockpit HUD palette: near-black instrument surfaces with one amber signal accent.
 * Background, surfaces, bars and cards are lifted ~1.5x from the mockup values
 * (maintainer request, 2026-12-01: the app read too dark); wells and lines unchanged.
 */
@Immutable
data class CockpitColors(
    val bg: Color = Color(0xFF0E1013),
    val surface: Color = Color(0xFF14171B),
    val surface2: Color = Color(0xFF1A1D22),
    val surface3: Color = Color(0xFF22262C),
    val well: Color = Color(0xFF050607),
    val line: Color = Color(0xFF23272D),
    val lineStrong: Color = Color(0xFF363C44),
    val fg: Color = Color(0xFFEEEBE3),
    val fg2: Color = Color(0xFFAAA59A),
    val fg3: Color = Color(0xFF878275),
    val accent: Color = Color(0xFFFFBF1F),
    val accentStrong: Color = Color(0xFFFFD35E),
    val onAccent: Color = Color(0xFF1C1300),
    val accentSoft: Color = Color(0x21FFBF1F),
    val critical: Color = Color(0xFFFF5A4A),
    val positive: Color = Color(0xFF6BE0A0),
    val info: Color = Color(0xFF5CC8FF),
    val barTop: Color = Color(0xFF20242A),
    val barBottom: Color = Color(0xFF15181C),
    val navTop: Color = Color(0xFF1F2328),
    val navBottom: Color = Color(0xFF14171A),
    val cardTop: Color = Color(0xFF1A1D22),
    val cardBottom: Color = Color(0xFF15181C),
    val trash: Color = Color(0xFFC7716D),
    val checkerDark: Color = Color(0xFF8A8F93),
    val checkerLight: Color = Color(0xFFD8DADC),
    val powerOff: List<Color> = listOf(Color(0xFF5D676E), Color(0xFF2E363C), Color(0xFF12171B)),
    val powerOn: List<Color> = listOf(Color(0xFFF57770), Color(0xFFB5383B), Color(0xFF49171D)),
    val powerGlow: Color = Color(0xFFF57770),
)
