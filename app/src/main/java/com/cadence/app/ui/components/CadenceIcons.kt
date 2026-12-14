package com.cadence.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Ultra-lightweight inline vector icons (~3 KB) replacing the 14 MB
 * material-icons-extended library while preserving crisp 24dp Material Rounded geometry.
 */
object CadenceIcons {

    private fun icon(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.Black), pathBuilder = block)
        }.build()

    val BarChart: ImageVector by lazy {
        icon("BarChart") {
            // Left bar
            moveTo(5f, 12f); horizontalLineToRelative(3f); verticalLineToRelative(7f); horizontalLineTo(5f); close()
            // Center tall bar
            moveTo(10.5f, 5f); horizontalLineToRelative(3f); verticalLineToRelative(14f); horizontalLineTo(10.5f); close()
            // Right bar
            moveTo(16f, 9f); horizontalLineToRelative(3f); verticalLineToRelative(10f); horizontalLineTo(16f); close()
        }
    }

    val Timer: ImageVector by lazy {
        icon("Timer") {
            moveTo(9f, 2f); horizontalLineToRelative(6f); verticalLineToRelative(2f); horizontalLineTo(9f); close()
            moveTo(19.03f, 7.39f)
            lineToRelative(1.42f, -1.42f)
            curveToRelative(-0.43f, -0.51f, -0.9f, -0.99f, -1.41f, -1.41f)
            lineToRelative(-1.42f, 1.42f)
            curveTo(16.07f, 4.74f, 14.12f, 4f, 12f, 4f)
            curveToRelative(-4.97f, 0f, -9f, 4.03f, -9f, 9f)
            reflectiveCurveToRelative(4.02f, 9f, 9f, 9f)
            reflectiveCurveToRelative(9f, -4.03f, 9f, -9f)
            curveToRelative(0f, -2.12f, -0.74f, -4.07f, -1.97f, -5.61f)
            close()
            moveTo(12f, 20f)
            curveToRelative(-3.87f, 0f, -7f, -3.13f, -7f, -7f)
            reflectiveCurveToRelative(3.13f, -7f, 7f, -7f)
            reflectiveCurveToRelative(7f, 3.13f, 7f, 7f)
            reflectiveCurveToRelative(-3.13f, 7f, -7f, 7f)
            close()
            moveTo(11f, 8f); horizontalLineToRelative(2f); verticalLineToRelative(6f); horizontalLineTo(11f); close()
        }
    }

    val HourglassFilled: ImageVector by lazy {
        icon("HourglassFilled") {
            moveTo(6f, 2f); verticalLineToRelative(6f); lineToRelative(4f, 4f); lineToRelative(-4f, 4f); verticalLineToRelative(6f)
            horizontalLineToRelative(12f); verticalLineToRelative(-6f); lineToRelative(-4f, -4f); lineToRelative(4f, -4f); verticalLineTo(2f); close()
            moveTo(16f, 7.5f); lineToRelative(-4f, 4f); lineToRelative(-4f, -4f); verticalLineTo(4f); horizontalLineToRelative(8f); close()
        }
    }

    val HourglassEmpty: ImageVector by lazy {
        icon("HourglassEmpty") {
            moveTo(6f, 2f); verticalLineToRelative(6f); lineToRelative(4f, 4f); lineToRelative(-4f, 4f); verticalLineToRelative(6f)
            horizontalLineToRelative(12f); verticalLineToRelative(-6f); lineToRelative(-4f, -4f); lineToRelative(4f, -4f); verticalLineTo(2f); close()
            moveTo(16f, 16.5f); verticalLineTo(20f); horizontalLineTo(8f); verticalLineToRelative(-3.5f); lineToRelative(4f, -4f); close()
            moveTo(12f, 11.5f); lineToRelative(-4f, -4f); verticalLineTo(4f); horizontalLineToRelative(8f); verticalLineToRelative(3.5f); close()
        }
    }

    val LockOpen: ImageVector by lazy {
        icon("LockOpen") {
            moveTo(18f, 8f); horizontalLineToRelative(-1f); verticalLineTo(6f)
            curveToRelative(0f, -2.76f, -2.24f, -5f, -5f, -5f)
            curveToRelative(-2.28f, 0f, -4.27f, 1.54f, -4.84f, 3.75f)
            lineToRelative(1.94f, 0.5f)
            curveTo(9.44f, 3.92f, 10.62f, 3f, 12f, 3f)
            curveToRelative(1.66f, 0f, 3f, 1.34f, 3f, 3f)
            verticalLineToRelative(2f); horizontalLineTo(6f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f); verticalLineToRelative(10f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f); horizontalLineToRelative(12f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f); verticalLineTo(10f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f); close()
            moveTo(18f, 20f); horizontalLineTo(6f); verticalLineTo(10f); horizontalLineToRelative(12f); close()
            moveTo(12f, 17f); curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f); reflectiveCurveToRelative(-0.9f, -2f, -2f, -2f)
            reflectiveCurveToRelative(-2f, 0.9f, -2f, 2f); reflectiveCurveToRelative(0.9f, 2f, 2f, 2f); close()
        }
    }

    val Schedule: ImageVector by lazy {
        icon("Schedule") {
            moveTo(12f, 2f); curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12f); reflectiveCurveToRelative(4.48f, 10f, 10f, 10f)
            reflectiveCurveToRelative(10f, -4.48f, 10f, -10f); reflectiveCurveTo(17.52f, 2f, 12f, 2f); close()
            moveTo(12f, 20f); curveToRelative(-4.41f, 0f, -8f, -3.59f, -8f, -8f); reflectiveCurveToRelative(3.59f, -8f, 8f, -8f)
            reflectiveCurveToRelative(8f, 3.59f, 8f, 8f); reflectiveCurveToRelative(-3.59f, 8f, -8f, 8f); close()
            moveTo(12.5f, 7f); horizontalLineTo(11f); verticalLineToRelative(6f); lineToRelative(5.25f, 3.15f)
            lineToRelative(0.75f, -1.23f); lineToRelative(-4.5f, -2.67f); close()
        }
    }

    val Bedtime: ImageVector by lazy {
        icon("Bedtime") {
            moveTo(12.3f, 4.9f)
            curveToRelative(-0.3f, -0.4f, -0.9f, -0.4f, -1.2f, 0f)
            curveTo(9.3f, 6.7f, 8.5f, 9.2f, 9.1f, 11.8f)
            curveToRelative(0.7f, 3.1f, 3.2f, 5.5f, 6.3f, 6.1f)
            curveToRelative(1.1f, 0.2f, 2.2f, 0.2f, 3.2f, -0.1f)
            curveToRelative(0.4f, -0.1f, 0.7f, 0.3f, 0.4f, 0.7f)
            curveTo(17.4f, 20.7f, 14.9f, 22f, 12f, 22f)
            curveToRelative(-5.5f, 0f, -10f, -4.5f, -10f, -10f)
            curveToRelative(0f, -5.2f, 3.9f, -9.4f, 9f, -9.9f)
            curveToRelative(0.8f, -0.1f, 1.5f, 0.5f, 1.3f, 1.3f)
            close()
        }
    }

    val WorkOutline: ImageVector by lazy {
        icon("WorkOutline") {
            moveTo(14f, 6f); verticalLineTo(4f); horizontalLineToRelative(-4f); verticalLineToRelative(2f); close()
            moveTo(4f, 8f); verticalLineToRelative(11f); horizontalLineToRelative(16f); verticalLineTo(8f); close()
            moveTo(20f, 6f); curveToRelative(1.11f, 0f, 2f, 0.89f, 2f, 2f); verticalLineToRelative(11f)
            curveToRelative(0f, 1.11f, -0.89f, 2f, -2f, 2f); horizontalLineTo(4f)
            curveToRelative(-1.11f, 0f, -2f, -0.89f, -2f, -2f); verticalLineTo(8f)
            curveToRelative(0f, -1.11f, 0.89f, -2f, 2f, -2f); horizontalLineToRelative(4f); verticalLineTo(4f)
            curveToRelative(0f, -1.11f, 0.89f, -2f, 2f, -2f); horizontalLineToRelative(4f)
            curveToRelative(1.11f, 0f, 2f, 0.89f, 2f, 2f); verticalLineToRelative(2f); close()
        }
    }

    val Apps: ImageVector by lazy {
        icon("Apps") {
            moveTo(4f, 8f); horizontalLineToRelative(4f); verticalLineTo(4f); horizontalLineTo(4f); close()
            moveTo(10f, 20f); horizontalLineToRelative(4f); verticalLineToRelative(-4f); horizontalLineToRelative(-4f); close()
            moveTo(4f, 20f); horizontalLineToRelative(4f); verticalLineToRelative(-4f); horizontalLineTo(4f); close()
            moveTo(4f, 14f); horizontalLineToRelative(4f); verticalLineToRelative(-4f); horizontalLineTo(4f); close()
            moveTo(10f, 14f); horizontalLineToRelative(4f); verticalLineToRelative(-4f); horizontalLineToRelative(-4f); close()
            moveTo(16f, 4f); verticalLineToRelative(4f); horizontalLineToRelative(4f); verticalLineTo(4f); close()
            moveTo(10f, 8f); horizontalLineToRelative(4f); verticalLineTo(4f); horizontalLineToRelative(-4f); close()
            moveTo(16f, 14f); horizontalLineToRelative(4f); verticalLineToRelative(-4f); horizontalLineToRelative(-4f); close()
            moveTo(16f, 20f); horizontalLineToRelative(4f); verticalLineToRelative(-4f); horizontalLineToRelative(-4f); close()
        }
    }

    val ChevronRight: ImageVector by lazy {
        icon("ChevronRight") {
            moveTo(9.29f, 6.71f); curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0f, 1.41f)
            lineTo(13.17f, 12f); lineToRelative(-3.88f, 3.88f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0f, 1.41f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0f)
            lineToRelative(4.59f, -4.59f); curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0f, -1.41f)
            lineTo(10.7f, 6.7f); curveToRelative(-0.38f, -0.38f, -1.02f, -0.38f, -1.41f, 0.01f); close()
        }
    }

    val ExpandMore: ImageVector by lazy {
        icon("ExpandMore") {
            moveTo(15.88f, 9.29f); lineTo(12f, 13.17f); lineTo(8.12f, 9.29f)
            curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0f, 1.41f)
            lineToRelative(4.59f, 4.59f); curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0f)
            lineToRelative(4.59f, -4.59f); curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0f, -1.41f)
            curveToRelative(-0.39f, -0.38f, -1.03f, -0.39f, -1.42f, 0f); close()
        }
    }

    val ExpandLess: ImageVector by lazy {
        icon("ExpandLess") {
            moveTo(11.29f, 8.71f); lineTo(6.7f, 13.3f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0f, 1.41f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0f)
            lineTo(12f, 10.83f); lineToRelative(3.88f, 3.88f)
            curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0f, -1.41f)
            lineTo(12.7f, 8.71f); curveToRelative(-0.38f, -0.39f, -1.02f, -0.39f, -1.41f, 0f); close()
        }
    }

    val WarningAmber: ImageVector by lazy {
        icon("WarningAmber") {
            moveTo(12f, 5.99f); lineTo(19.53f, 19f); horizontalLineTo(4.47f); close()
            moveTo(12f, 2f); lineTo(1f, 21f); horizontalLineToRelative(22f); close()
            moveTo(13f, 16f); horizontalLineToRelative(-2f); verticalLineToRelative(2f); horizontalLineToRelative(2f); close()
            moveTo(13f, 10f); horizontalLineToRelative(-2f); verticalLineToRelative(4f); horizontalLineToRelative(2f); close()
        }
    }

    val QueryStats: ImageVector by lazy {
        icon("QueryStats") {
            moveTo(19.88f, 18.47f); curveToRelative(0.44f, -0.7f, 0.7f, -1.51f, 0.7f, -2.39f)
            curveToRelative(0f, -2.49f, -2.01f, -4.5f, -4.5f, -4.5f); reflectiveCurveToRelative(-4.5f, 2.01f, -4.5f, 4.5f)
            reflectiveCurveToRelative(2.01f, 4.5f, 4.49f, 4.5f); curveToRelative(0.88f, 0f, 1.7f, -0.26f, 2.39f, -0.7f)
            lineTo(21.58f, 23f); lineTo(23f, 21.58f); close()
            moveTo(16.08f, 18.58f); curveToRelative(-1.38f, 0f, -2.5f, -1.12f, -2.5f, -2.5f)
            reflectiveCurveToRelative(1.12f, -2.5f, 2.5f, -2.5f); reflectiveCurveToRelative(2.5f, 1.12f, 2.5f, 2.5f)
            reflectiveCurveToRelative(-1.12f, 2.5f, -2.5f, 2.5f); close()
            moveTo(15.72f, 10.08f); curveToRelative(-0.74f, 0.02f, -1.45f, 0.18f, -2.1f, 0.45f)
            lineToRelative(-0.55f, -0.83f); lineToRelative(-3.8f, 6.18f); lineToRelative(-3.01f, -3.52f)
            lineToRelative(-3.63f, 5.81f); lineTo(1f, 17f); lineToRelative(5f, -8f); lineToRelative(3f, 3.5f)
            lineTo(13f, 6f); close()
        }
    }

    val Accessibility: ImageVector by lazy {
        icon("Accessibility") {
            moveTo(12f, 2f); curveToRelative(1.1f, 0f, 2f, 0.9f, 2f, 2f); reflectiveCurveToRelative(-0.9f, 2f, -2f, 2f)
            reflectiveCurveToRelative(-2f, -0.9f, -2f, -2f); reflectiveCurveToRelative(0.9f, -2f, 2f, -2f); close()
            moveTo(21f, 9f); horizontalLineToRelative(-6f); verticalLineToRelative(13f); horizontalLineToRelative(-2f)
            verticalLineToRelative(-6f); horizontalLineToRelative(-2f); verticalLineToRelative(6f); horizontalLineTo(9f)
            verticalLineTo(9f); horizontalLineTo(3f); verticalLineTo(7f); horizontalLineToRelative(18f); close()
        }
    }

    val Layers: ImageVector by lazy {
        icon("Layers") {
            moveTo(11.99f, 18.54f); lineToRelative(-7.37f, -5.73f); lineTo(3f, 14.07f); lineToRelative(9f, 7f)
            lineToRelative(9f, -7f); lineToRelative(-1.63f, -1.27f); close()
            moveTo(12f, 16f); lineToRelative(7.36f, -5.73f); lineTo(21f, 9f); lineToRelative(-9f, -7f)
            lineToRelative(-9f, 7f); lineToRelative(1.63f, 1.27f); close()
        }
    }

    val BatterySaver: ImageVector by lazy {
        icon("BatterySaver") {
            moveTo(16f, 4f); horizontalLineToRelative(-2f); verticalLineTo(2f); horizontalLineToRelative(-4f)
            verticalLineToRelative(2f); horizontalLineTo(8f); curveTo(7.45f, 4f, 7f, 4.45f, 7f, 5f)
            verticalLineToRelative(16f); curveToRelative(0f, 0.55f, 0.45f, 1f, 1f, 1f); horizontalLineToRelative(8f)
            curveToRelative(0.55f, 0f, 1f, -0.45f, 1f, -1f); verticalLineTo(5f); curveToRelative(0f, -0.55f, -0.45f, -1f, -1f, -1f); close()
            moveTo(15f, 14f); horizontalLineToRelative(-2f); verticalLineToRelative(2f); horizontalLineToRelative(-2f)
            verticalLineToRelative(-2f); horizontalLineTo(9f); verticalLineToRelative(-2f); horizontalLineToRelative(2f)
            verticalLineToRelative(-2f); horizontalLineToRelative(2f); verticalLineToRelative(2f); horizontalLineToRelative(2f); close()
        }
    }

    val Alarm: ImageVector by lazy {
        icon("Alarm") {
            moveTo(22f, 5.72f); lineToRelative(-4.6f, -3.86f); lineToRelative(-1.29f, 1.53f); lineToRelative(4.6f, 3.86f); close()
            moveTo(7.88f, 3.39f); lineTo(6.6f, 1.86f); lineTo(2f, 5.71f); lineToRelative(1.29f, 1.53f); close()
            moveTo(12.5f, 8f); horizontalLineTo(11f); verticalLineToRelative(6f); lineToRelative(4.75f, 2.85f)
            lineToRelative(0.75f, -1.23f); lineToRelative(-4f, -2.37f); close()
            moveTo(12f, 4f); curveToRelative(-4.97f, 0f, -9f, 4.03f, -9f, 9f); reflectiveCurveToRelative(4.02f, 9f, 9f, 9f)
            reflectiveCurveToRelative(9f, -4.03f, 9f, -9f); reflectiveCurveToRelative(-4.03f, -9f, -9f, -9f); close()
            moveTo(12f, 20f); curveToRelative(-3.87f, 0f, -7f, -3.13f, -7f, -7f); reflectiveCurveToRelative(3.13f, -7f, 7f, -7f)
            reflectiveCurveToRelative(7f, 3.13f, 7f, 7f); reflectiveCurveToRelative(-3.13f, 7f, -7f, 7f); close()
        }
    }

    val NotificationsActive: ImageVector by lazy {
        icon("NotificationsActive") {
            moveTo(12f, 22f); curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f); horizontalLineToRelative(-4f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f); close()
            moveTo(18f, 16f); verticalLineToRelative(-5f); curveToRelative(0f, -3.07f, -1.63f, -5.64f, -4.5f, -6.32f)
            verticalLineTo(4f); curveToRelative(0f, -0.83f, -0.67f, -1.5f, -1.5f, -1.5f); reflectiveCurveToRelative(-1.5f, 0.67f, -1.5f, 1.5f)
            verticalLineToRelative(0.68f); curveTo(7.64f, 5.36f, 6f, 7.92f, 6f, 11f); verticalLineToRelative(5f)
            lineToRelative(-2f, 2f); verticalLineToRelative(1f); horizontalLineToRelative(16f); verticalLineToRelative(-1f); close()
        }
    }
}
