package com.example.limbuszhcn

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.ui.theme.LauncherColors as C

internal enum class Tone(val light: Color, val dark: Color) {
    Pine(Color(0xFF246451), Color(0xFF90D2B9)),
    Slate(Color(0xFF41668D), Color(0xFFA7CAEC)),
    Amber(Color(0xFF99621A), Color(0xFFEFC588)),
    Indigo(Color(0xFF605699), Color(0xFFC4B9F4)),
    Clay(Color(0xFFA14B3B), Color(0xFFF0B3A7)),
    Stone(Color(0xFF505F5A), Color(0xFFB7C9C2))
}

internal data class InkPath(val path: Path, val style: DrawStyle, val alpha: Float,
    val cut: Boolean, val angle: Float, val pivot: Offset)

private fun ink(d: String, width: Float = 0f, alpha: Float = 1f, cut: Boolean = false,
                angle: Float = 0f, pivot: Offset = Offset.Zero, dash: FloatArray? = null): InkPath {
    val style = if (width == 0f) Fill else Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round,
        pathEffect = dash?.let { PathEffect.dashPathEffect(it) })
    return InkPath(androidx.core.graphics.PathParser.createPathFromPathData(d)!!.asComposePath(),
        style,alpha,cut,angle,pivot)
}

// Artwork uses a 24-unit grid. Decode each glyph once; cutouts reveal the actual surface below.
internal enum class CraftIcon(val tone: Tone, paths: () -> List<InkPath>) {
    Letter(Tone.Pine, { listOf(
        ink("M2.5 7Q2.5 4.5 5 4.5H19Q21.5 4.5 21.5 7V17Q21.5 19.5 19 19.5H5Q2.5 19.5 2.5 17Z",alpha=.11f),
        ink("M3.2 6L10.5 12Q12 13.2 13.5 12L20.8 6L19 4.5H5Z",alpha=.18f),
        ink("M2.5 7Q2.5 4.5 5 4.5H19Q21.5 4.5 21.5 7V17Q21.5 19.5 19 19.5H5Q2.5 19.5 2.5 17Z",1.9f),
        ink("M3.2 6.2L10.5 12Q12 13.2 13.5 12L20.8 6.2",1.9f)
    ) }),
    Bell(Tone.Amber, { listOf(
        ink("M4 16Q6 14 6 9C6 1 18 1 18 9Q18 14 20 16V17H4Z",alpha=.17f),
        ink("M4 16Q6 14 6 9C6 1 18 1 18 9Q18 14 20 16V17H4ZM10 20Q12 22 14 20",1.85f)
    ) }),
    QuietBell(Tone.Stone, { listOf(
        ink("M6 10Q6 14 4 16V17H16M9 4Q17.5 1 18 9L18.4 13M10 20Q12 22 14 20M3 3L21 21",1.8f)
    ) }),
    Heart(Tone.Clay, { listOf(
        ink("M12 21C9 18 2 14 2 8.5C2 3 9 1 12 6C15 1 22 3 22 8.5C22 14 15 18 12 21Z",alpha=.16f),
        ink("M12 21C9 18 2 14 2 8.5C2 3 9 1 12 6C15 1 22 3 22 8.5C22 14 15 18 12 21Z",1.85f)
    ) }),
    Send(Tone.Pine, { listOf(
        ink("M2.5 10.2L21 3L14 21L10.5 13.5ZM10.5 13.5L20.5 3.5",1.9f),
        ink("M2.5 10.2L21 3L10.5 13.5Z",alpha=.28f)
    ) }),
    Settings(Tone.Stone, { listOf(
        ink("M5.4,5.6h13.2a2.4,2.4 0 0 1 2.4,2.4v0a2.4,2.4 0 0 1 -2.4,2.4h-13.2a2.4,2.4 0 0 1 -2.4,-2.4v-0a2.4,2.4 0 0 1 2.4,-2.4Z", alpha=0.22f),
        ink("M5.4,13.6h13.2a2.4,2.4 0 0 1 2.4,2.4v0a2.4,2.4 0 0 1 -2.4,2.4h-13.2a2.4,2.4 0 0 1 -2.4,-2.4v-0a2.4,2.4 0 0 1 2.4,-2.4Z", alpha=0.22f),
        ink("M4.2,6.8h7.8a1.2,1.2 0 0 1 1.2,1.2v0a1.2,1.2 0 0 1 -1.2,1.2h-7.8a1.2,1.2 0 0 1 -1.2,-1.2v-0a1.2,1.2 0 0 1 1.2,-1.2Z", alpha=0.34f),
        ink("M12,14.8h7.8a1.2,1.2 0 0 1 1.2,1.2v0a1.2,1.2 0 0 1 -1.2,1.2h-7.8a1.2,1.2 0 0 1 -1.2,-1.2v-0a1.2,1.2 0 0 1 1.2,-1.2Z", alpha=0.34f),
        ink("M11.2,8A3.6,3.6 0 1 0 18.4,8A3.6,3.6 0 1 0 11.2,8Z"),
        ink("M13.4,8A1.4,1.4 0 1 0 16.2,8A1.4,1.4 0 1 0 13.4,8Z", cut=true),
        ink("M5.6,16A3.6,3.6 0 1 0 12.8,16A3.6,3.6 0 1 0 5.6,16Z"),
        ink("M7.8,16A1.4,1.4 0 1 0 10.6,16A1.4,1.4 0 1 0 7.8,16Z", cut=true)
    ) }),
    Progress(Tone.Pine, { listOf(
        ink("M4.2 16.8A8.6 8.6 0 1 1 19.8 16.8Z", alpha=0.22f),
        ink("M5.6 15.8A7.2 7.2 0 1 1 18.4 15.8", width=1.5f, alpha=0.45f),
        ink("M5.6 15.8A7.2 7.2 0 0 1 15.8 7.5", width=2.1f),
        ink("M12 15.2L15.6 9.8", width=1.8f),
        ink("M9.8,15.2A2.2,2.2 0 1 0 14.2,15.2A2.2,2.2 0 1 0 9.8,15.2Z"),
        ink("M11.2,15.2A0.8,0.8 0 1 0 12.8,15.2A0.8,0.8 0 1 0 11.2,15.2Z", cut=true),
        ink("M6.8 18.8H17.2", width=1.5f, alpha=0.55f)
    ) }),
    Bus(Tone.Pine, { listOf(
        ink("M5.2 21L8.4 17.5M18.8 21L15.6 17.5M6.8 19.6H17.2", width=1.5f, alpha=0.5f),
        ink("M6.2 7.5C6.2 4.6 8.6 2.8 12 2.8C15.4 2.8 17.8 4.6 17.8 7.5L18.8 14.2C19 16.1 17.5 17.8 15.6 17.8H8.4C6.5 17.8 5 16.1 5.2 14.2Z"),
        ink("M7.6 7.4C7.6 6.1 8.9 5.4 12 5.4C15.1 5.4 16.4 6.1 16.4 7.4L16.7 10.6C16.7 11.4 16 12 15.2 12H8.8C8 12 7.3 11.4 7.3 10.6Z", alpha=0.88f, cut=true),
        ink("M8.8 8.2L11.4 6.6", width=1.4f, alpha=0.24f),
        ink("M8.2,14.2h1.4a0.8,0.8 0 0 1 0.8,0.8v0a0.8,0.8 0 0 1 -0.8,0.8h-1.4a0.8,0.8 0 0 1 -0.8,-0.8v-0a0.8,0.8 0 0 1 0.8,-0.8Z", alpha=0.9f, cut=true),
        ink("M14.4,14.2h1.4a0.8,0.8 0 0 1 0.8,0.8v0a0.8,0.8 0 0 1 -0.8,0.8h-1.4a0.8,0.8 0 0 1 -0.8,-0.8v-0a0.8,0.8 0 0 1 0.8,-0.8Z", alpha=0.9f, cut=true),
        ink("M10.9,3.8h2.2a0.5,0.5 0 0 1 0.5,0.5v0a0.5,0.5 0 0 1 -0.5,0.5h-2.2a0.5,0.5 0 0 1 -0.5,-0.5v-0a0.5,0.5 0 0 1 0.5,-0.5Z", alpha=0.55f, cut=true)
    ) }),
    Translation(Tone.Slate, { listOf(
        ink("M13.2,9.6h4.8a3,3 0 0 1 3,3v5a3,3 0 0 1 -3,3h-4.8a3,3 0 0 1 -3,-3v-5a3,3 0 0 1 3,-3Z", alpha=0.34f),
        ink("M13.8 18.2L15.7 13.1L17.6 18.2M14.5 16.5H16.9", width=1.55f),
        ink("M6,3.2h5.6a3.2,3.2 0 0 1 3.2,3.2v5.8a3.2,3.2 0 0 1 -3.2,3.2h-5.6a3.2,3.2 0 0 1 -3.2,-3.2v-5.8a3.2,3.2 0 0 1 3.2,-3.2Z"),
        ink("M5.6 6.7H12M8.8 5.2V6.7M10.6 6.7C10 9.4 8.2 11.2 5.9 12.4M7.2 8.7C8 10 9.4 11.2 11.1 11.9", width=1.5f, cut=true),
        ink("M16.8 4.8C18.7 5 19.8 6.2 19.8 7.8", width=1.5f, alpha=0.55f)
    ) }),
    Ai(Tone.Indigo, { listOf(
        ink("M2.5,12A9,4.4 0 1 0 20.5,12A9,4.4 0 1 0 2.5,12Z", width=1.2f, alpha=0.34f, angle=-24f, pivot=Offset(11.5f,12f)),
        ink("M11.5 3.4C12.4 8.2 14.3 10.2 19 11.2C14.3 12.2 12.4 14.2 11.5 19C10.6 14.2 8.7 12.2 4 11.2C8.7 10.2 10.6 8.2 11.5 3.4Z"),
        ink("M11.5 7.4L13.3 11.2L11.5 15L9.7 11.2Z", alpha=0.72f, cut=true),
        ink("M17.1,5.4A1.5,1.5 0 1 0 20.1,5.4A1.5,1.5 0 1 0 17.1,5.4Z", alpha=0.82f),
        ink("M17.75,17.8A1.05,1.05 0 1 0 19.85,17.8A1.05,1.05 0 1 0 17.75,17.8Z", alpha=0.34f)
    ) }),
    Search(Tone.Slate, { listOf(
        ink("M3.6,10.4A6.8,6.8 0 1 0 17.2,10.4A6.8,6.8 0 1 0 3.6,10.4Z", alpha=0.22f),
        ink("M3.6,10.4A6.8,6.8 0 1 0 17.2,10.4A6.8,6.8 0 1 0 3.6,10.4Z", width=1.8f),
        ink("M7.1 9.6A3.8 3.8 0 0 1 11.2 6.6", width=1.5f, alpha=0.85f, cut=true),
        ink("M15.4 15.4L19.9 19.9", width=2.6f),
        ink("M16.2 16.2L17.4 17.4", width=1f, alpha=0.5f, cut=true)
    ) }),
    Globe(Tone.Slate, { listOf(
        ink("M3.9,12.5A7.6,7.6 0 1 0 19.1,12.5A7.6,7.6 0 1 0 3.9,12.5Z", alpha=0.22f),
        ink("M3.9,12.5A7.6,7.6 0 1 0 19.1,12.5A7.6,7.6 0 1 0 3.9,12.5Z", width=1.5f),
        ink("M4.2 11.2C6.8 9.2 10.2 9.2 12.6 11.2C14.8 13 17 13.4 18.8 12.2", alpha=0.34f),
        ink("M8.1,12.5A3.4,7.6 0 1 0 14.9,12.5A3.4,7.6 0 1 0 8.1,12.5Z", width=1.35f),
        ink("M2,11.8A10,3.2 0 1 0 22,11.8A10,3.2 0 1 0 2,11.8Z", width=1.35f, angle=-22f, pivot=Offset(12f,11.8f), dash=floatArrayOf(12f,4f)),
        ink("M17.8,8.2A1.8,1.8 0 1 0 21.4,8.2A1.8,1.8 0 1 0 17.8,8.2Z")
    ) }),
    Gamepad(Tone.Indigo, { listOf(
        ink("M4.6,12A7.4,7.4 0 1 0 19.4,12A7.4,7.4 0 1 0 4.6,12Z", alpha=0.22f),
        ink("M5.6,12A6.4,6.4 0 1 0 18.4,12A6.4,6.4 0 1 0 5.6,12Z", width=1.8f),
        ink("M12 2.8V6.2M12 17.8V21.2M2.8 12H6.2M17.8 12H21.2", width=2f),
        ink("M6.4 6.4L8.2 8.2M15.8 15.8L17.6 17.6M17.6 6.4L15.8 8.2M8.2 15.8L6.4 17.6", width=1.4f, alpha=0.55f),
        ink("M9.3,12A2.7,2.7 0 1 0 14.7,12A2.7,2.7 0 1 0 9.3,12Z"),
        ink("M11.05,12A0.95,0.95 0 1 0 12.95,12A0.95,0.95 0 1 0 11.05,12Z", cut=true)
    ) }),
    Rotate(Tone.Stone, { listOf(
        ink("M6.5,9.6h11a3,3 0 0 1 3,3v4.2a3,3 0 0 1 -3,3h-11a3,3 0 0 1 -3,-3v-4.2a3,3 0 0 1 3,-3Z"),
        ink("M6.2 19.8L11.4 9.6H14.4L9.2 19.8Z", alpha=0.28f, cut=true),
        ink("M17.67,13.1h0.01a0.57,0.57 0 0 1 0.57,0.57v2.06a0.57,0.57 0 0 1 -0.57,0.57h-0.01a0.57,0.57 0 0 1 -0.57,-0.57v-2.06a0.57,0.57 0 0 1 0.57,-0.57Z", alpha=0.82f, cut=true),
        ink("M6.4 6.6A7.8 7.8 0 0 1 16.4 5.8", width=1.7f),
        ink("M14.1 3.4L17 6L13.9 7.6", width=1.65f)
    ) }),
    Account(Tone.Stone, { listOf(
        ink("M3,12A9,9 0 1 0 21,12A9,9 0 1 0 3,12Z", alpha=0.22f),
        ink("M5.6 18.4C6.8 15 9.1 13.6 12 13.6C14.9 13.6 17.2 15 18.4 18.4A9 9 0 0 1 5.6 18.4Z"),
        ink("M8.6,8.9A3.4,3.4 0 1 0 15.4,8.9A3.4,3.4 0 1 0 8.6,8.9Z"),
        ink("M3.4,12A8.6,8.6 0 1 0 20.6,12A8.6,8.6 0 1 0 3.4,12Z", width=1.5f, alpha=0.55f)
    ) }),
    Battery(Tone.Amber, { listOf(
        ink("M5.6,6.8h10.4a3,3 0 0 1 3,3v4.4a3,3 0 0 1 -3,3h-10.4a3,3 0 0 1 -3,-3v-4.4a3,3 0 0 1 3,-3Z", alpha=0.22f),
        ink("M5.6,6.8h10.4a3,3 0 0 1 3,3v4.4a3,3 0 0 1 -3,3h-10.4a3,3 0 0 1 -3,-3v-4.4a3,3 0 0 1 3,-3Z", width=1.5f),
        ink("M6.2,9.2h1.2a1,1 0 0 1 1,1v3.6a1,1 0 0 1 -1,1h-1.2a1,1 0 0 1 -1,-1v-3.6a1,1 0 0 1 1,-1Z"),
        ink("M10.3,9.2h1.2a1,1 0 0 1 1,1v3.6a1,1 0 0 1 -1,1h-1.2a1,1 0 0 1 -1,-1v-3.6a1,1 0 0 1 1,-1Z"),
        ink("M14.4,9.2h1.2a1,1 0 0 1 1,1v3.6a1,1 0 0 1 -1,1h-1.2a1,1 0 0 1 -1,-1v-3.6a1,1 0 0 1 1,-1Z", alpha=0.34f),
        ink("M20.8 10.1V13.9", width=2f)
    ) }),
    Import(Tone.Slate, { listOf(
        ink("M4 13.5C4 12.7 4.7 12 5.5 12H7.6C8.1 12 8.6 12.3 8.9 12.8L9.6 14C9.9 14.5 10.4 14.8 11 14.8H13C13.6 14.8 14.1 14.5 14.4 14L15.1 12.8C15.4 12.3 15.9 12 16.4 12H18.5C19.3 12 20 12.7 20 13.5V17.2C20 19 18.6 20.4 16.8 20.4H7.2C5.4 20.4 4 19 4 17.2Z"),
        ink("M12 3.5V10.6", width=2f),
        ink("M8.6 7.8L12 11.2L15.4 7.8", width=2f)
    ) }),
    Export(Tone.Slate, { listOf(
        ink("M4 13.5C4 12.7 4.7 12 5.5 12H7.6C8.1 12 8.6 12.3 8.9 12.8L9.6 14C9.9 14.5 10.4 14.8 11 14.8H13C13.6 14.8 14.1 14.5 14.4 14L15.1 12.8C15.4 12.3 15.9 12 16.4 12H18.5C19.3 12 20 12.7 20 13.5V17.2C20 19 18.6 20.4 16.8 20.4H7.2C5.4 20.4 4 19 4 17.2Z", alpha=0.22f),
        ink("M4 13.5V17.2C4 19 5.4 20.4 7.2 20.4H16.8C18.6 20.4 20 19 20 17.2V13.5", width=1.5f),
        ink("M12 14.2V4.2", width=2f),
        ink("M8.6 7.4L12 4L15.4 7.4", width=2f)
    ) }),
    Apps(Tone.Stone, { listOf(
        ink("M6.1,3.5h2.6a2.6,2.6 0 0 1 2.6,2.6v5a2.6,2.6 0 0 1 -2.6,2.6h-2.6a2.6,2.6 0 0 1 -2.6,-2.6v-5a2.6,2.6 0 0 1 2.6,-2.6Z"),
        ink("M15.3,3.5h2.9a2.3,2.3 0 0 1 2.3,2.3v1.6a2.3,2.3 0 0 1 -2.3,2.3h-2.9a2.3,2.3 0 0 1 -2.3,-2.3v-1.6a2.3,2.3 0 0 1 2.3,-2.3Z", alpha=0.34f),
        ink("M5.6,15.4h3.6a2.1,2.1 0 0 1 2.1,2.1v0.9a2.1,2.1 0 0 1 -2.1,2.1h-3.6a2.1,2.1 0 0 1 -2.1,-2.1v-0.9a2.1,2.1 0 0 1 2.1,-2.1Z", alpha=0.34f),
        ink("M15.6,11.4h2.3a2.6,2.6 0 0 1 2.6,2.6v3.9a2.6,2.6 0 0 1 -2.6,2.6h-2.3a2.6,2.6 0 0 1 -2.6,-2.6v-3.9a2.6,2.6 0 0 1 2.6,-2.6Z", alpha=0.72f)
    ) }),
    Music(Tone.Indigo, { listOf(
        ink("M8,12A6.6,6.6 0 1 0 21.2,12A6.6,6.6 0 1 0 8,12Z"),
        ink("M10.5,12A4.1,4.1 0 1 0 18.7,12A4.1,4.1 0 1 0 10.5,12Z", width=1f, alpha=0.35f, cut=true, dash=floatArrayOf(4f,3f)),
        ink("M12.5,12A2.1,2.1 0 1 0 16.7,12A2.1,2.1 0 1 0 12.5,12Z", cut=true),
        ink("M13.8,12A0.8,0.8 0 1 0 15.4,12A0.8,0.8 0 1 0 13.8,12Z"),
        ink("M5.6,4.5h6.4a2.4,2.4 0 0 1 2.4,2.4v10.2a2.4,2.4 0 0 1 -2.4,2.4h-6.4a2.4,2.4 0 0 1 -2.4,-2.4v-10.2a2.4,2.4 0 0 1 2.4,-2.4Z", alpha=0.34f),
        ink("M5.6,4.5h6.4a2.4,2.4 0 0 1 2.4,2.4v10.2a2.4,2.4 0 0 1 -2.4,2.4h-6.4a2.4,2.4 0 0 1 -2.4,-2.4v-10.2a2.4,2.4 0 0 1 2.4,-2.4Z", alpha=0.78f),
        ink("M6.4 9.5H10.6M6.4 13H9.2", width=1.25f, alpha=0.62f, cut=true)
    ) }),
    Image(Tone.Stone, { listOf(
        ink("M9.4,3.2h7.4a4,4 0 0 1 4,4v6.4a4,4 0 0 1 -4,4h-7.4a4,4 0 0 1 -4,-4v-6.4a4,4 0 0 1 4,-4Z", alpha=0.22f),
        ink("M7.2,6h7.4a4,4 0 0 1 4,4v6.8a4,4 0 0 1 -4,4h-7.4a4,4 0 0 1 -4,-4v-6.8a4,4 0 0 1 4,-4Z"),
        ink("M6.2,10.4A1.8,1.8 0 1 0 9.8,10.4A1.8,1.8 0 1 0 6.2,10.4Z", alpha=0.9f, cut=true),
        ink("M3.2 17.2C6.4 14 9 13.8 11.4 15.8C13.6 14 15.8 13.2 18.6 14.8V16.8C18.6 19 16.8 20.8 14.6 20.8H7.2C5 20.8 3.2 19 3.2 16.8Z", alpha=0.38f, cut=true)
    ) }),
    Upgrade(Tone.Amber, { listOf(
        ink("M8.8,3.2h6.4a5.6,5.6 0 0 1 5.6,5.6v6.4a5.6,5.6 0 0 1 -5.6,5.6h-6.4a5.6,5.6 0 0 1 -5.6,-5.6v-6.4a5.6,5.6 0 0 1 5.6,-5.6Z"),
        ink("M7.8 11.4L12 7.2L16.2 11.4", width=2.1f, cut=true),
        ink("M8.6 15.8L12 12.4L15.4 15.8", width=1.95f, alpha=0.62f, cut=true)
    ) }),
    Repair(Tone.Amber, { listOf(
        ink("M19.8 8.3A5.9 5.9 0 0 1 12.1 15L7.2 19.9A2.35 2.35 0 0 1 3.9 16.6L8.8 11.7A5.9 5.9 0 0 1 15.5 4L12 7.5L12.9 10.5L16.1 11.4Z",alpha=.16f),
        ink("M19.8 8.3A5.9 5.9 0 0 1 12.1 15L7.2 19.9A2.35 2.35 0 0 1 3.9 16.6L8.8 11.7A5.9 5.9 0 0 1 15.5 4L12 7.5L12.9 10.5L16.1 11.4Z",width=1.9f),
        ink("M6 17.8L6.3 17.5",width=1.65f)
    ) }),
    Del(Tone.Clay, { listOf(
        ink("M6.2 7.8L7.2 18.3C7.3 19.8 8.5 21 10 21H14C15.5 21 16.7 19.8 16.8 18.3L17.8 7.8Z"),
        ink("M5.8,4.8h12.4a1.2,1.2 0 0 1 1.2,1.2v0a1.2,1.2 0 0 1 -1.2,1.2h-12.4a1.2,1.2 0 0 1 -1.2,-1.2v-0a1.2,1.2 0 0 1 1.2,-1.2Z", alpha=0.88f, angle=-4f, pivot=Offset(12f,6f)),
        ink("M10.5,2.8h3a0.9,0.9 0 0 1 0.9,0.9v0a0.9,0.9 0 0 1 -0.9,0.9h-3a0.9,0.9 0 0 1 -0.9,-0.9v-0a0.9,0.9 0 0 1 0.9,-0.9Z", alpha=0.34f, angle=-4f, pivot=Offset(12f,3.7f)),
        ink("M10.2 11.4V17.2M13.8 11.4V17.2", width=1.35f, alpha=0.72f, cut=true)
    ) }),
    File(Tone.Stone, { listOf(
        ink("M6.8 3.2H14L18.8 8V18.4C18.8 19.8 17.6 21 16.2 21H6.8C5.4 21 4.2 19.8 4.2 18.4V5.8C4.2 4.4 5.4 3.2 6.8 3.2Z", alpha=0.22f),
        ink("M6.8 3.2H14L18.8 8V18.4C18.8 19.8 17.6 21 16.2 21H6.8C5.4 21 4.2 19.8 4.2 18.4V5.8C4.2 4.4 5.4 3.2 6.8 3.2Z", width=1.5f, alpha=0.65f),
        ink("M13.8 3.3V8.2H18.7", alpha=0.4f),
        ink("M8.2,13.8h0.6a0.8,0.8 0 0 1 0.8,0.8v2.6a0.8,0.8 0 0 1 -0.8,0.8h-0.6a0.8,0.8 0 0 1 -0.8,-0.8v-2.6a0.8,0.8 0 0 1 0.8,-0.8Z"),
        ink("M11.5,11.2h0.6a0.8,0.8 0 0 1 0.8,0.8v5.2a0.8,0.8 0 0 1 -0.8,0.8h-0.6a0.8,0.8 0 0 1 -0.8,-0.8v-5.2a0.8,0.8 0 0 1 0.8,-0.8Z"),
        ink("M14.8,12.6h0.6a0.8,0.8 0 0 1 0.8,0.8v3.8a0.8,0.8 0 0 1 -0.8,0.8h-0.6a0.8,0.8 0 0 1 -0.8,-0.8v-3.8a0.8,0.8 0 0 1 0.8,-0.8Z", alpha=0.34f)
    ) }),
    Info(Tone.Slate, { listOf(
        ink("M3.2,12A8.8,8.8 0 1 0 20.8,12A8.8,8.8 0 1 0 3.2,12Z"),
        ink("M10.85,8.1A1.15,1.15 0 1 0 13.15,8.1A1.15,1.15 0 1 0 10.85,8.1Z", cut=true),
        ink("M12 11.4V16.4", width=1.9f, cut=true)
    ) }),
    Chevron(Tone.Stone, { listOf(
        ink("M9.6 6.8L14.8 12L9.6 17.2", width=1.9f)
    ) }),
    Close(Tone.Stone, { listOf(
        ink("M7.2 7.2L16.8 16.8M16.8 7.2L7.2 16.8", width=1.9f)
    ) }),
    Check(Tone.Stone, { listOf(
        ink("M5.6 12.6L9.8 16.8L18.4 7.6", width=2.1f)
    ) }),
    More(Tone.Stone, { listOf(
        ink("M4.6,12A1.6,1.6 0 1 0 7.8,12A1.6,1.6 0 1 0 4.6,12Z"),
        ink("M10.4,12A1.6,1.6 0 1 0 13.6,12A1.6,1.6 0 1 0 10.4,12Z"),
        ink("M16.2,12A1.6,1.6 0 1 0 19.4,12A1.6,1.6 0 1 0 16.2,12Z")
    ) }),
    Sync(Tone.Pine, { listOf(
        ink("M4 9.4V9A2 2 0 0 1 6 7H20M16.5 3.5L20 7L16.5 10.5",width=2.1f),
        ink("M20 14.6V15A2 2 0 0 1 18 17H4M7.5 20.5L4 17L7.5 13.5",width=2.1f,alpha=.78f)
    ) }),
    Refresh(Tone.Pine, { listOf(
        ink("M20 9A8.3 8.3 0 1 0 19.8 15.6",width=2.15f),
        ink("M20 3.9V9.2H14.7",width=2.15f)
    ) }),
    Pin(Tone.Slate, { listOf(
        ink("M8.5 3.6H15.5L14.5 10L17.4 13H6.6L9.5 10Z", angle=28f, pivot=Offset(12f,12f)),
        ink("M10.2 5.4H13.8", width=1.1f, alpha=0.55f, cut=true, angle=28f, pivot=Offset(12f,12f)),
        ink("M12 13V20.6", width=2f, angle=28f, pivot=Offset(12f,12f))
    ) }),
    External(Tone.Slate, { listOf(
        ink("M7.4,6.6h6.6a3.4,3.4 0 0 1 3.4,3.4v6.6a3.4,3.4 0 0 1 -3.4,3.4h-6.6a3.4,3.4 0 0 1 -3.4,-3.4v-6.6a3.4,3.4 0 0 1 3.4,-3.4Z", alpha=0.22f),
        ink("M7.4,6.6h6.6a3.4,3.4 0 0 1 3.4,3.4v6.6a3.4,3.4 0 0 1 -3.4,3.4h-6.6a3.4,3.4 0 0 1 -3.4,-3.4v-6.6a3.4,3.4 0 0 1 3.4,-3.4Z", width=1.5f, alpha=0.6f),
        ink("M13 4H20V11", width=1.9f),
        ink("M10.4 13.6L19.6 4.4", width=1.9f)
    ) }),
    Folder(Tone.Slate, { listOf(
        ink("M3.8 7C3.8 5.4 5 4.2 6.6 4.2H9.6L11.6 6.4H17.6C19.2 6.4 20.4 7.6 20.4 9.2V11.2H3.8Z", alpha=0.34f),
        ink("M7,6.8h10a1.2,1.2 0 0 1 1.2,1.2v1.8a1.2,1.2 0 0 1 -1.2,1.2h-10a1.2,1.2 0 0 1 -1.2,-1.2v-1.8a1.2,1.2 0 0 1 1.2,-1.2Z", alpha=0.72f, cut=true),
        ink("M6.4,8.8h11.2a3.2,3.2 0 0 1 3.2,3.2v5a3.2,3.2 0 0 1 -3.2,3.2h-11.2a3.2,3.2 0 0 1 -3.2,-3.2v-5a3.2,3.2 0 0 1 3.2,-3.2Z"),
        ink("M7.6 13.8H11.6", width=1.3f, alpha=0.65f, cut=true)
    ) }),
    Book(Tone.Slate, { listOf(
        ink("M5.6 3.5H17.6C18.9 3.5 20 4.6 20 5.9V18.8C20 19.7 19.3 20.5 18.4 20.5H6.4C4.9 20.5 3.6 19.2 3.6 17.7V5.5C3.6 4.4 4.5 3.5 5.6 3.5Z"),
        ink("M5.2,3.5h2.2v17h-2.2Z", alpha=0.22f, cut=true),
        ink("M13 3.5V10.6L15 9.2L17 10.6V3.5Z", alpha=0.88f, cut=true),
        ink("M5.8 18.1H18.4", width=1.3f, alpha=0.75f, cut=true)
    ) }),
    Store(Tone.Amber, { listOf(
        ink("M5 10.6H19V18.4C19 19.7 18 20.6 16.7 20.6H7.3C6 20.6 5 19.7 5 18.4Z", alpha=0.22f),
        ink("M4.4 3.8H19.6L21 9.2C21 10.8 19.6 12 17.9 12C16.2 12 15 11 14.8 9.6C14.5 11 13.4 12 12 12C10.6 12 9.5 11 9.2 9.6C9 11 7.8 12 6.1 12C4.4 12 3 10.8 3 9.2Z"),
        ink("M9.6 20.6V16.4C9.6 15.1 10.7 14 12 14C13.3 14 14.4 15.1 14.4 16.4V20.6Z"),
        ink("M5.8 12.2V19C5.8 19.8 6.4 20.4 7.2 20.4H16.8C17.6 20.4 18.2 19.8 18.2 19V12.2", width=1.5f, alpha=0.6f)
    ) }),
    Edit(Tone.Stone, { listOf(
        ink("M14.8 4.4L19.6 9.2L10.4 18.4L4.4 19.6L5.6 13.6Z"),
        ink("M12.6 6.6L17.4 11.4", width=1.35f, alpha=0.72f, cut=true),
        ink("M6.2 14.4L9.6 17.8", width=1.15f, alpha=0.45f, cut=true),
        ink("M13 20H19.6", width=1.5f, alpha=0.5f)
    ) }),
    Compass(Tone.Pine, { listOf(
        ink("M3,12A9,9 0 1 0 21,12A9,9 0 1 0 3,12Z", alpha=0.22f),
        ink("M3,12A9,9 0 1 0 21,12A9,9 0 1 0 3,12Z", width=1.5f, alpha=0.7f),
        ink("M12 4.6V6.2M12 17.8V19.4M4.6 12H6.2M17.8 12H19.4", width=1.4f, alpha=0.55f),
        ink("M16.4,7.6 13.4,13.4 10.6,10.6Z"),
        ink("M7.6,16.4 13.4,13.4 10.6,10.6Z", alpha=0.34f),
        ink("M10.75,12A1.25,1.25 0 1 0 13.25,12A1.25,1.25 0 1 0 10.75,12Z", cut=true)
    ) }),
    Plans(Tone.Pine, { listOf(
        ink("M8,4.6h8a3.4,3.4 0 0 1 3.4,3.4v9.6a3.4,3.4 0 0 1 -3.4,3.4h-8a3.4,3.4 0 0 1 -3.4,-3.4v-9.6a3.4,3.4 0 0 1 3.4,-3.4Z"),
        ink("M10,2.6h4a1.8,1.8 0 0 1 1.8,1.8v0.4a1.8,1.8 0 0 1 -1.8,1.8h-4a1.8,1.8 0 0 1 -1.8,-1.8v-0.4a1.8,1.8 0 0 1 1.8,-1.8Z", alpha=0.34f),
        ink("M10.1,3.2h3.8a1.3,1.3 0 0 1 1.3,1.3v0.2a1.3,1.3 0 0 1 -1.3,1.3h-3.8a1.3,1.3 0 0 1 -1.3,-1.3v-0.2a1.3,1.3 0 0 1 1.3,-1.3Z"),
        ink("M11.15,4.6A0.85,0.85 0 1 0 12.85,4.6A0.85,0.85 0 1 0 11.15,4.6Z", cut=true),
        ink("M7.6 11.4L9.3 13.1L12.3 10.1", width=1.65f, cut=true),
        ink("M14 11.6H16.6", width=1.45f, alpha=0.85f, cut=true),
        ink("M7.6 16.2H16.4", width=1.5f, alpha=0.65f, cut=true)
    ) }),
    Crew(Tone.Pine, { listOf(
        ink("M4.6 7.4L9 5.6V12.8C9 15.8 7 17.6 4.6 18.5C3.6 18 2.6 16.5 2.6 14.5V8.4Z", alpha=0.34f),
        ink("M19.4 7.4L15 5.6V12.8C15 15.8 17 17.6 19.4 18.5C20.4 18 21.4 16.5 21.4 14.5V8.4Z", alpha=0.34f),
        ink("M12 3.2L17.4 5.4V11.8C17.4 16.2 15 19.4 12 20.8C9 19.4 6.6 16.2 6.6 11.8V5.4Z"),
        ink("M9.8,9.6A2.2,2.2 0 1 0 14.2,9.6A2.2,2.2 0 1 0 9.8,9.6Z", alpha=0.92f, cut=true),
        ink("M8.8 15.6C9.4 13.6 10.6 12.8 12 12.8C13.4 12.8 14.6 13.6 15.2 15.6", alpha=0.92f, cut=true)
    ) }),
    Signal(Tone.Pine, { listOf(
        ink("M3,12A9,9 0 1 0 21,12A9,9 0 1 0 3,12Z", alpha=0.22f),
        ink("M6.4,12A5.6,5.6 0 1 0 17.6,12A5.6,5.6 0 1 0 6.4,12Z", width=1.5f, alpha=0.5f),
        ink("M12 12L18.4 5.8A9 9 0 0 0 12 3Z", alpha=0.34f),
        ink("M9.8,12A2.2,2.2 0 1 0 14.2,12A2.2,2.2 0 1 0 9.8,12Z"),
        ink("M14.35,8.2A1.45,1.45 0 1 0 17.25,8.2A1.45,1.45 0 1 0 14.35,8.2Z")
    ) }),
    Daily(Tone.Amber, { listOf(
        ink("M12 4.2V6.4M6.4 6.5L7.9 8M17.6 6.5L16.1 8M3.8 12.2H6M18 12.2H20.2", width=1.7f),
        ink("M7.2 14.8A4.8 4.8 0 0 1 16.8 14.8Z"),
        ink("M4.55,15.4h14.9a1.05,1.05 0 0 1 1.05,1.05v0a1.05,1.05 0 0 1 -1.05,1.05h-14.9a1.05,1.05 0 0 1 -1.05,-1.05v-0a1.05,1.05 0 0 1 1.05,-1.05Z"),
        ink("M7.5,18.6h9a0.9,0.9 0 0 1 0.9,0.9v0a0.9,0.9 0 0 1 -0.9,0.9h-9a0.9,0.9 0 0 1 -0.9,-0.9v-0a0.9,0.9 0 0 1 0.9,-0.9Z", alpha=0.34f)
    ) }),
    Maze(Tone.Indigo, { listOf(
        ink("M12,2.8 21.2,12 12,21.2 2.8,12Z", alpha=0.22f),
        ink("M12,2.8 21.2,12 12,21.2 2.8,12Z", width=1.5f, alpha=0.72f),
        ink("M12,6.4 17.6,12 12,17.6 6.4,12Z", alpha=0.34f),
        ink("M12,8.4 15.6,12 12,15.6 8.4,12Z"),
        ink("M12 9.6L14 12L12 14.4", width=1.2f, alpha=0.78f, cut=true)
    ) }),
    Energy(Tone.Amber, { listOf(
        ink("M10.1,2.8h3.8a1.1,1.1 0 0 1 1.1,1.1v0.3a1.1,1.1 0 0 1 -1.1,1.1h-3.8a1.1,1.1 0 0 1 -1.1,-1.1v-0.3a1.1,1.1 0 0 1 1.1,-1.1Z"),
        ink("M9.6 5.3V8.2L5.6 15.6C4.6 17.5 6 20.2 8.2 20.2H15.8C18 20.2 19.4 17.5 18.4 15.6L14.4 8.2V5.3Z", alpha=0.22f),
        ink("M9.6 5.3V8.2L5.6 15.6C4.6 17.5 6 20.2 8.2 20.2H15.8C18 20.2 19.4 17.5 18.4 15.6L14.4 8.2V5.3Z", width=1.5f, alpha=0.65f),
        ink("M7.2 13.8C9 12.6 11 14.8 13 13.8C14.8 12.8 16 13.2 17 13.8L18 16.2C18.6 17.7 17.5 19.4 15.8 19.4H8.2C6.5 19.4 5.4 17.7 6 16.2Z"),
        ink("M9.1,16.2A1.1,1.1 0 1 0 11.3,16.2A1.1,1.1 0 1 0 9.1,16.2Z", alpha=0.72f, cut=true),
        ink("M13.05,17.2A0.75,0.75 0 1 0 14.55,17.2A0.75,0.75 0 1 0 13.05,17.2Z", alpha=0.55f, cut=true)
    ) }),
    Rewards(Tone.Amber, { listOf(
        ink("M7.4,4.2 16.6,4.2 21,9.4 12,20.4 3,9.4Z"),
        ink("M7.4,4.2 16.6,4.2 15,9.4 9,9.4Z", alpha=0.32f, cut=true),
        ink("M9,9.4 15,9.4 12,20.4Z", alpha=0.18f, cut=true),
        ink("M3.2 9.4H20.8M7.4 4.2L9 9.4M16.6 4.2L15 9.4", width=1.1f, alpha=0.55f, cut=true),
        ink("M17.1,5.2A1.1,1.1 0 1 0 19.3,5.2A1.1,1.1 0 1 0 17.1,5.2Z", alpha=0.34f)
    ) }),
    Library(Tone.Indigo, { listOf(
        ink("M3.4 15.8L12 20.2L20.6 15.8L18 14.4L12 17.4L6 14.4Z", alpha=0.34f),
        ink("M3.4 12L12 16.4L20.6 12L18 10.6L12 13.6L6 10.6Z", alpha=0.72f),
        ink("M12,3.4 20.8,8 12,12.6 3.2,8Z"),
        ink("M12,6.2 15.4,8 12,9.8 8.6,8Z", alpha=0.75f, cut=true)
    ) }),
    CruiseSync(Tone.Pine, { listOf(
        ink("M3.7 10A8.5 8.5 0 0 1 19.6 8M19.6 3.6V8.3H15",width=2f),
        ink("M20.3 14A8.5 8.5 0 0 1 4.4 16M4.4 20.4V15.7H9",width=2f,alpha=.78f)
    ) }),
    Play(Tone.Pine, { listOf(
        ink("M3,12A9,9 0 1 0 21,12A9,9 0 1 0 3,12Z", alpha=0.22f),
        ink("M9.8 8.2L16.8 12L9.8 15.8Z")
    ) }),
    Pause(Tone.Amber, { listOf(
        ink("M3,12A9,9 0 1 0 21,12A9,9 0 1 0 3,12Z", alpha=0.22f),
        ink("M9.6,7.8h0.2a1.2,1.2 0 0 1 1.2,1.2v6a1.2,1.2 0 0 1 -1.2,1.2h-0.2a1.2,1.2 0 0 1 -1.2,-1.2v-6a1.2,1.2 0 0 1 1.2,-1.2Z"),
        ink("M14.2,7.8h0.2a1.2,1.2 0 0 1 1.2,1.2v6a1.2,1.2 0 0 1 -1.2,1.2h-0.2a1.2,1.2 0 0 1 -1.2,-1.2v-6a1.2,1.2 0 0 1 1.2,-1.2Z")
    ) }),
    StopSq(Tone.Clay, { listOf(
        ink("M3,12A9,9 0 1 0 21,12A9,9 0 1 0 3,12Z", alpha=0.22f),
        ink("M10.3,8.2h3.4a2.1,2.1 0 0 1 2.1,2.1v3.4a2.1,2.1 0 0 1 -2.1,2.1h-3.4a2.1,2.1 0 0 1 -2.1,-2.1v-3.4a2.1,2.1 0 0 1 2.1,-2.1Z")
    ) }),
    Scan(Tone.Pine, { listOf(
        ink("M9.5,6.5h5a3,3 0 0 1 3,3v5a3,3 0 0 1 -3,3h-5a3,3 0 0 1 -3,-3v-5a3,3 0 0 1 3,-3Z", alpha=0.22f),
        ink("M4.2 8.6V6.2C4.2 5 5 4.2 6.2 4.2H8.6M15.4 4.2H17.8C19 4.2 19.8 5 19.8 6.2V8.6M19.8 15.4V17.8C19.8 19 19 19.8 17.8 19.8H15.4M8.6 19.8H6.2C5 19.8 4.2 19 4.2 17.8V15.4", width=1.85f),
        ink("M7.8,11h8.4a1,1 0 0 1 1,1v0a1,1 0 0 1 -1,1h-8.4a1,1 0 0 1 -1,-1v-0a1,1 0 0 1 1,-1Z")
    ) }),
    Ready(Tone.Pine, { listOf(
        ink("M3.4,12A8.6,8.6 0 1 0 20.6,12A8.6,8.6 0 1 0 3.4,12Z", alpha=0.22f),
        ink("M16.8 6.8A7.2 7.2 0 1 1 7.2 6.8", width=2f),
        ink("M12,3.2h0a1.1,1.1 0 0 1 1.1,1.1v6a1.1,1.1 0 0 1 -1.1,1.1h-0a1.1,1.1 0 0 1 -1.1,-1.1v-6a1.1,1.1 0 0 1 1.1,-1.1Z")
    ) }),
    Prepare(Tone.Indigo, { listOf(
        ink("M10.7,2.4h2.6a1.1,1.1 0 0 1 1.1,1.1v0a1.1,1.1 0 0 1 -1.1,1.1h-2.6a1.1,1.1 0 0 1 -1.1,-1.1v-0a1.1,1.1 0 0 1 1.1,-1.1Z"),
        ink("M17.2 5.4L19.1 7.3", width=2f),
        ink("M4,13A8,8 0 1 0 20,13A8,8 0 1 0 4,13Z", alpha=0.22f),
        ink("M4.5,13A7.5,7.5 0 1 0 19.5,13A7.5,7.5 0 1 0 4.5,13Z", width=1.65f, alpha=0.68f),
        ink("M12 13V7.2A5.8 5.8 0 0 1 17.8 13Z"),
        ink("M10.2,13A1.8,1.8 0 1 0 13.8,13A1.8,1.8 0 1 0 10.2,13Z"),
        ink("M11.25,13A0.75,0.75 0 1 0 12.75,13A0.75,0.75 0 1 0 11.25,13Z", cut=true)
    ) }),
    Depart(Tone.Pine, { listOf(
        ink("M3,12A9,9 0 1 0 21,12A9,9 0 1 0 3,12Z", alpha=0.22f),
        ink("M6.4 8.8L9.6 12L6.4 15.2", width=1.9f, alpha=0.46f),
        ink("M11.7 7.6L17.9 12L11.7 16.4L13.5 12Z"),
        ink("M11.7 7.6L17.9 12L11.7 16.4L13.5 12Z", width=0.9f)
    ) }),
    Attention(Tone.Amber, { listOf(
        ink("M12 3L19.6 6.4V11.6C19.6 16.2 16 19.6 12 21.2C8 19.6 4.4 16.2 4.4 11.6V6.4Z"),
        ink("M12 7.8V12.6", width=2f, cut=true),
        ink("M10.85,16.2A1.15,1.15 0 1 0 13.15,16.2A1.15,1.15 0 1 0 10.85,16.2Z", cut=true)
    ) }),
    Retry(Tone.Clay, { listOf(
        ink("M3.8,12A8.2,8.2 0 1 0 20.2,12A8.2,8.2 0 1 0 3.8,12Z", alpha=0.22f),
        ink("M16.4 6.2A7.2 7.2 0 1 1 7.6 6.2", width=2f),
        ink("M14.2,6.2A2.2,2.2 0 1 0 18.6,6.2A2.2,2.2 0 1 0 14.2,6.2Z")
    ) });

    val layers by lazy(paths)
    val cutout by lazy { layers.any { it.cut } }
}

@Composable
internal fun CraftGlyph(icon: CraftIcon, color: Color, modifier: Modifier, description: String? = null) {
    val base = if (description == null) modifier else modifier.semantics { contentDescription=description; role=Role.Image }
    Canvas(if (icon.cutout) base.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen } else base) {
        inGlyphViewport {
            icon.layers.forEach { layer ->
                rotate(layer.angle,layer.pivot) {
                    drawPath(layer.path, if(layer.cut) Color.Black else color, alpha=layer.alpha,style=layer.style,
                        blendMode=if(layer.cut) BlendMode.DstOut else BlendMode.SrcOver)
                }
            }
        }
    }
}

@Composable
internal fun MineralTile(icon: CraftIcon, modifier: Modifier = Modifier, accent: Boolean = false) {
    val tone = if (accent) Tone.Pine else icon.tone
    val dark = C.Background.luminance()<.5f
    val ink = if (dark) tone.dark else tone.light
    val base = if(dark) .17f else .11f
    Box(modifier.background(Brush.verticalGradient(listOf(ink.copy(alpha=base*.61f),ink.copy(alpha=base))),
        RoundedCornerShape(12.dp)), contentAlignment=Alignment.Center) {
        CraftGlyph(icon, ink, Modifier.fillMaxSize(.59f))
    }
}
