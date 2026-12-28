package com.angulus.goniometer.ui.theme

import androidx.compose.ui.graphics.Color

// Clinical precision dark palette (primary studio mode)
val SlateBgDark = Color(0xFF0A0F1A)
val SlateSurfaceDark = Color(0xFF111827)
val SlateSurfaceVariantDark = Color(0xFF1E293B)
val SlateBorderDark = Color(0xFF334155)

val CyanPrimaryDark = Color(0xFF38BDF8)
val CyanOnPrimaryDark = Color(0xFF041C2C)
val CyanContainerDark = Color(0xFF0C4A6E)
val CyanOnContainerDark = Color(0xFFE0F2FE)

val AmberSecondaryDark = Color(0xFFF59E0B)
val AmberOnSecondaryDark = Color(0xFF2B1800)
val AmberContainerDark = Color(0xFF451A03)
val AmberOnContainerDark = Color(0xFFFEF3C7)

val EmeraldTertiaryDark = Color(0xFF34D399)
val EmeraldOnTertiaryDark = Color(0xFF022C22)

val TextPrimaryDark = Color(0xFFF8FAFC)
val TextSecondaryDark = Color(0xFF94A3B8)
val ErrorDark = Color(0xFFF87171)

// Light palette fallback
val SlateBgLight = Color(0xFFF8FAFC)
val SlateSurfaceLight = Color(0xFFFFFFFF)
val SlateSurfaceVariantLight = Color(0xFFE2E8F0)
val CyanPrimaryLight = Color(0xFF0284C7)
val CyanContainerLight = Color(0xFFE0F2FE)
val AmberSecondaryLight = Color(0xFFD97706)
val EmeraldTertiaryLight = Color(0xFF059669)

// High-contrast measurement overlay palette
object MeasurementPalette {
    val Cyan = 0xFF38BDF8L
    val Amber = 0xFFF59E0BL
    val Emerald = 0xFF34D399L
    val Rose = 0xFFFB7185L
    val Violet = 0xFFA78BFAL
    val PureWhite = 0xFFF8FAFCL

    val all: List<Long> = listOf(Cyan, Amber, Emerald, Rose, Violet, PureWhite)

    fun colorOf(argb: Long): Color = Color(argb.toInt())
}
