package ds.cooltool.metrics

import kotlinx.coroutines.flow.Flow
import kotlin.math.hypot

enum class PanelOrientation { Portrait, Landscape }

/** Fraction of the space the whole panel can travel, measured from top left. */
data class PanelPosition private constructor(val x: Double, val y: Double) {
    fun move(dxDp: Double, dyDp: Double, travel: PositionTravel) = of(
        if (travel.widthDp > 0) x + dxDp / travel.widthDp else x,
        if (travel.heightDp > 0) y + dyDp / travel.heightDp else y,
    )

    companion object {
        val TopRight = PanelPosition(1.0, 0.0)
        /** Default for new profiles and Reset: horizontally centred at the bottom edge. */
        val BottomCenter = PanelPosition(0.5, 1.0)
        fun of(x: Double, y: Double) = PanelPosition(
            if (x.isFinite()) x.coerceIn(0.0, 1.0) else 1.0,
            if (y.isFinite()) y.coerceIn(0.0, 1.0) else 0.0,
        )
    }
}

data class PanelPositions(
    val portrait: PanelPosition = PanelPosition.BottomCenter,
    val landscape: PanelPosition = PanelPosition.BottomCenter,
) {
    operator fun get(orientation: PanelOrientation) = when (orientation) {
        PanelOrientation.Portrait -> portrait
        PanelOrientation.Landscape -> landscape
    }

    fun with(orientation: PanelOrientation, position: PanelPosition) = when (orientation) {
        PanelOrientation.Portrait -> copy(portrait = position)
        PanelOrientation.Landscape -> copy(landscape = position)
    }
}

data class PositionTravel(val widthDp: Double, val heightDp: Double) {
    companion object {
        fun within(widthDp: Double, heightDp: Double, panelWidthDp: Double, panelHeightDp: Double) =
            PositionTravel((widthDp - panelWidthDp).coerceAtLeast(0.0), (heightDp - panelHeightDp).coerceAtLeast(0.0))
    }
}

data class PositionVector(val x: Double, val y: Double) {
    fun unitDisk(): PositionVector {
        val radius = hypot(x, y)
        return when {
            !radius.isFinite() -> Zero
            radius > 1.0 -> PositionVector(x / radius, y / radius)
            else -> this
        }
    }

    fun displacement(elapsedSeconds: Double): PositionVector {
        val vector = unitDisk()
        val radius = hypot(vector.x, vector.y)
        if (radius <= 0.12 || !elapsedSeconds.isFinite()) return Zero
        val effort = (radius - 0.12) / 0.88
        // Keep the current fine-control speed through half deflection. Only the
        // outer half eases from the 3x boost to 2x, with no abrupt speed change.
        val gain = 0.7 + 1.3 * radius * radius
        val outer = ((radius - 0.5) / 0.5).coerceIn(0.0, 1.0)
        val boost = 3.0 - outer * outer * (3.0 - 2.0 * outer)
        val distance = 240 * effort * effort * gain * boost * elapsedSeconds.coerceIn(0.0, 0.05)
        return PositionVector(vector.x / radius * distance, vector.y / radius * distance)
    }

    companion object {
        val Zero = PositionVector(0.0, 0.0)
    }
}

interface PositionStore {
    val positions: Flow<PanelPositions>
    suspend fun save(positions: PanelPositions)
}
