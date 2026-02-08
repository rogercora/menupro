package com.menupro.mesadigital.ui.theme

import androidx.compose.ui.graphics.Color

// Primary Brand Colors - Restaurant Theme (Orange/Red)
val Primary = Color(0xFFD84315)
val PrimaryVariant = Color(0xFFBF360C)
val OnPrimary = Color.White

// Secondary Colors
val Secondary = Color(0xFFFFA726)
val SecondaryVariant = Color(0xFFFF9800)
val OnSecondary = Color.Black

// Background Colors
val Background = Color(0xFFFAFAFA)
val Surface = Color.White
val OnBackground = Color(0xFF212121)
val OnSurface = Color(0xFF212121)

// Dark Theme Colors
val PrimaryDark = Color(0xFFFF7043)
val BackgroundDark = Color(0xFF121212)
val SurfaceDark = Color(0xFF1E1E1E)
val OnBackgroundDark = Color(0xFFE0E0E0)
val OnSurfaceDark = Color(0xFFE0E0E0)

// Status Colors
object StatusColors {
    val Pending = Color(0xFFFFC107)    // Yellow - Waiting
    val Preparing = Color(0xFF2196F3) // Blue - In progress
    val Ready = Color(0xFF4CAF50)     // Green - Done
    val Delivered = Color(0xFF8BC34A) // Light green - Completed
    val Cancelled = Color(0xFFF44336) // Red - Cancelled
}

// Queue Colors (for kitchen display)
object QueueColors {
    val Mesa = Color(0xFF4CAF50)      // Green - Table orders
    val Delivery = Color(0xFFFF9800)  // Orange - Delivery orders
    val ParaLevar = Color(0xFF9C27B0) // Purple - Takeaway
}

// Alert Colors (for security alerts)
object AlertColors {
    val Warning = Color(0xFFFFC107)    // Yellow - Minor
    val Attention = Color(0xFFFF9800)  // Orange - Moderate
    val Critical = Color(0xFFF44336)   // Red - Serious
    val Emergency = Color(0xFFB71C1C)  // Dark red - Urgent
}
