package wtf.raz.noctu.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Minimal monochrome stroke icons (zero Material icons dependency). */
object NoctuIcons {
    val More: ImageVector by lazy {
        strokeIcon("More") {
            moveTo(5.5f, 12f)
            lineTo(6.5f, 12f)
            moveTo(11.5f, 12f)
            lineTo(12.5f, 12f)
            moveTo(17.5f, 12f)
            lineTo(18.5f, 12f)
        }
    }

    val BookOpen: ImageVector by lazy {
        strokeIcon("BookOpen") {
            moveTo(2f, 3f); lineTo(8f, 3f); arcTo(4f, 4f, 0f, false, true, 12f, 7f)
            lineTo(12f, 21f); arcTo(3f, 3f, 0f, false, false, 9f, 18f); lineTo(2f, 18f); close()
            moveTo(22f, 3f); lineTo(16f, 3f); arcTo(4f, 4f, 0f, false, false, 12f, 7f)
            lineTo(12f, 21f); arcTo(3f, 3f, 0f, false, true, 15f, 18f); lineTo(22f, 18f); close()
        }
    }

    val Globe: ImageVector by lazy {
        strokeIcon("Globe") {
            moveTo(12f, 2f); arcTo(10f, 10f, 0f, true, true, 11.99f, 2f); close()
            moveTo(2f, 12f); lineTo(22f, 12f)
            moveTo(12f, 2f); curveTo(14.5f, 4.7f, 16f, 8.3f, 16f, 12f); curveTo(16f, 15.7f, 14.5f, 19.3f, 12f, 22f)
            curveTo(9.5f, 19.3f, 8f, 15.7f, 8f, 12f); curveTo(8f, 8.3f, 9.5f, 4.7f, 12f, 2f); close()
        }
    }

    val Settings: ImageVector by lazy {
        strokeIcon("Settings") {
            moveTo(12.22f, 2f)
            horizontalLineToRelative(-0.44f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(0.18f)
            arcToRelative(2f, 2f, 0f, false, true, -1f, 1.73f)
            lineToRelative(-0.43f, 0.25f)
            arcToRelative(2f, 2f, 0f, false, true, -2f, 0f)
            lineToRelative(-0.15f, -0.08f)
            arcToRelative(2f, 2f, 0f, false, false, -2.73f, 0.73f)
            lineToRelative(-0.22f, 0.38f)
            arcToRelative(2f, 2f, 0f, false, false, 0.73f, 2.73f)
            lineToRelative(0.15f, 0.1f)
            arcToRelative(2f, 2f, 0f, false, true, 1f, 1.72f)
            verticalLineToRelative(0.51f)
            arcToRelative(2f, 2f, 0f, false, true, -1f, 1.74f)
            lineToRelative(-0.15f, 0.09f)
            arcToRelative(2f, 2f, 0f, false, false, -0.73f, 2.73f)
            lineToRelative(0.22f, 0.38f)
            arcToRelative(2f, 2f, 0f, false, false, 2.73f, 0.73f)
            lineToRelative(0.15f, -0.08f)
            arcToRelative(2f, 2f, 0f, false, true, 2f, 0f)
            lineToRelative(0.43f, 0.25f)
            arcToRelative(2f, 2f, 0f, false, true, 1f, 1.73f)
            verticalLineTo(20f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineToRelative(0.44f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineToRelative(-0.18f)
            arcToRelative(2f, 2f, 0f, false, true, 1f, -1.73f)
            lineToRelative(0.43f, -0.25f)
            arcToRelative(2f, 2f, 0f, false, true, 2f, 0f)
            lineToRelative(0.15f, 0.08f)
            arcToRelative(2f, 2f, 0f, false, false, 2.73f, -0.73f)
            lineToRelative(0.22f, -0.39f)
            arcToRelative(2f, 2f, 0f, false, false, -0.73f, -2.73f)
            lineToRelative(-0.15f, -0.08f)
            arcToRelative(2f, 2f, 0f, false, true, -1f, -1.74f)
            verticalLineToRelative(-0.5f)
            arcToRelative(2f, 2f, 0f, false, true, 1f, -1.74f)
            lineToRelative(0.15f, -0.09f)
            arcToRelative(2f, 2f, 0f, false, false, 0.73f, -2.73f)
            lineToRelative(-0.22f, -0.38f)
            arcToRelative(2f, 2f, 0f, false, false, -2.73f, -0.73f)
            lineToRelative(-0.15f, 0.08f)
            arcToRelative(2f, 2f, 0f, false, true, -2f, 0f)
            lineToRelative(-0.43f, -0.25f)
            arcToRelative(2f, 2f, 0f, false, true, -1f, -1.73f)
            verticalLineTo(4f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, -2f)
            close()
            moveTo(15f, 12f)
            arcTo(3f, 3f, 0f, true, true, 9f, 12f)
            arcTo(3f, 3f, 0f, true, true, 15f, 12f)
            close()
        }
    }

    val Search: ImageVector by lazy {
        strokeIcon("Search") {
            moveTo(11f, 3f); arcTo(8f, 8f, 0f, true, true, 10.99f, 3f); close()
            moveTo(21f, 21f); lineTo(16.65f, 16.65f)
        }
    }

    val Plus: ImageVector by lazy {
        strokeIcon("Plus") {
            moveTo(12f, 5f); lineTo(12f, 19f)
            moveTo(5f, 12f); lineTo(19f, 12f)
        }
    }

    val Minus: ImageVector by lazy {
        strokeIcon("Minus") {
            moveTo(5f, 12f); lineTo(19f, 12f)
        }
    }

    val ArrowBack: ImageVector by lazy {
        strokeIcon("ArrowBack") {
            moveTo(19f, 12f); lineTo(5f, 12f)
            moveTo(12f, 19f); lineTo(5f, 12f); lineTo(12f, 5f)
        }
    }

    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight") {
            moveTo(9f, 18f); lineTo(15f, 12f); lineTo(9f, 6f)
        }
    }

    val Close: ImageVector by lazy {
        strokeIcon("Close") {
            moveTo(18f, 6f); lineTo(6f, 18f)
            moveTo(6f, 6f); lineTo(18f, 18f)
        }
    }

    val BookmarkOutline: ImageVector by lazy {
        strokeIcon("BookmarkOutline") {
            moveTo(19f, 21f); lineTo(12f, 16f); lineTo(5f, 21f)
            lineTo(5f, 5f); arcTo(2f, 2f, 0f, false, true, 7f, 3f)
            lineTo(17f, 3f); arcTo(2f, 2f, 0f, false, true, 19f, 5f); close()
        }
    }

    val BookmarkFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "BookmarkFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).path(
            fill = SolidColor(Color.Black),
            pathFillType = PathFillType.NonZero,
        ) {
            moveTo(19f, 21f); lineTo(12f, 16f); lineTo(5f, 21f)
            lineTo(5f, 5f); arcTo(2f, 2f, 0f, false, true, 7f, 3f)
            lineTo(17f, 3f); arcTo(2f, 2f, 0f, false, true, 19f, 5f); close()
        }.build()
    }

    val ListToc: ImageVector by lazy {
        strokeIcon("ListToc") {
            moveTo(8f, 6f); lineTo(21f, 6f)
            moveTo(8f, 12f); lineTo(21f, 12f)
            moveTo(8f, 18f); lineTo(21f, 18f)
            moveTo(3f, 6f); lineTo(4f, 6f)
            moveTo(3f, 12f); lineTo(4f, 12f)
            moveTo(3f, 18f); lineTo(4f, 18f)
        }
    }

    val RefreshSync: ImageVector by lazy {
        strokeIcon("RefreshSync") {
            moveTo(23f, 4f); lineTo(23f, 10f); lineTo(17f, 10f)
            moveTo(20.49f, 15f); arcTo(9f, 9f, 0f, true, true, 18.37f, 5.64f); lineTo(23f, 10f)
        }
    }

    val Sliders: ImageVector by lazy {
        strokeIcon("Sliders") {
            moveTo(4f, 21f); lineTo(4f, 14f); moveTo(4f, 10f); lineTo(4f, 3f)
            moveTo(12f, 21f); lineTo(12f, 12f); moveTo(12f, 8f); lineTo(12f, 3f)
            moveTo(20f, 21f); lineTo(20f, 16f); moveTo(20f, 12f); lineTo(20f, 3f)
            moveTo(1f, 14f); lineTo(7f, 14f)
            moveTo(9f, 8f); lineTo(15f, 8f)
            moveTo(17f, 16f); lineTo(23f, 16f)
        }
    }

    val Sun: ImageVector by lazy {
        strokeIcon("Sun") {
            moveTo(12f, 8f); arcTo(4f, 4f, 0f, true, true, 11.99f, 8f); close()
            moveTo(12f, 2f); lineTo(12f, 4f)
            moveTo(12f, 20f); lineTo(12f, 22f)
            moveTo(4.93f, 4.93f); lineTo(6.34f, 6.34f)
            moveTo(17.66f, 17.66f); lineTo(19.07f, 19.07f)
            moveTo(2f, 12f); lineTo(4f, 12f)
            moveTo(20f, 12f); lineTo(22f, 12f)
            moveTo(6.34f, 17.66f); lineTo(4.93f, 19.07f)
            moveTo(19.07f, 4.93f); lineTo(17.66f, 6.34f)
        }
    }

    val Moon: ImageVector by lazy {
        strokeIcon("Moon") {
            moveTo(21f, 12.79f)
            arcTo(9f, 9f, 0f, true, true, 11.21f, 3f)
            arcTo(7f, 7f, 0f, false, false, 21f, 12.79f)
            close()
        }
    }

    val Check: ImageVector by lazy {
        strokeIcon("Check") {
            moveTo(20f, 6f); lineTo(9f, 17f); lineTo(4f, 12f)
        }
    }

    val ChevronDown: ImageVector by lazy {
        strokeIcon("ChevronDown") {
            moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f)
        }
    }

    val CheckCircle: ImageVector by lazy {
        strokeIcon("CheckCircle") {
            moveTo(22f, 11.08f); lineTo(22f, 12f)
            arcTo(10f, 10f, 0f, true, true, 16.07f, 2.86f)
            moveTo(22f, 4f); lineTo(12f, 14.01f); lineTo(9f, 11.01f)
        }
    }

    val Info: ImageVector by lazy {
        strokeIcon("Info") {
            moveTo(12f, 2f); arcTo(10f, 10f, 0f, true, true, 11.99f, 2f); close()
            moveTo(12f, 16f); lineTo(12f, 12f)
            moveTo(12f, 8f); lineTo(12.01f, 8f)
        }
    }

    val Trash: ImageVector by lazy {
        strokeIcon("Trash") {
            moveTo(3f, 6f); lineTo(5f, 6f); lineTo(21f, 6f)
            moveTo(19f, 6f); lineTo(18f, 20f); arcTo(2f, 2f, 0f, false, true, 16f, 22f)
            lineTo(8f, 22f); arcTo(2f, 2f, 0f, false, true, 6f, 20f); lineTo(5f, 6f)
            moveTo(10f, 11f); lineTo(10f, 17f)
            moveTo(14f, 11f); lineTo(14f, 17f)
        }
    }

    private fun strokeIcon(
        name: String,
        block: PathBuilder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.7f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = block,
    ).build()
}
