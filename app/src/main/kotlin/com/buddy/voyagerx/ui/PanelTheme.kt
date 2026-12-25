package com.buddy.voyagerx.ui

import android.content.Context
import android.content.res.Configuration

/**
 * 跟随系统深浅色模式的配色方案，避免深色主题下打开侧栏刺眼。
 */
data class PanelTheme(
    val isDark: Boolean,
    val bg: Int,
    val cardBg: Int,
    val userCardBg: Int,
    val chipBg: Int,
    val border: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val accent: Int,
    val star: Int,
    val switchOn: Int
) {
    companion object {
        fun of(context: Context): PanelTheme {
            val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            return if (night) {
                PanelTheme(
                    isDark = true,
                    bg = 0xFF121417.toInt(),
                    cardBg = 0xFF1C1F24.toInt(),
                    userCardBg = 0xFF1A2942.toInt(),
                    chipBg = 0xFF23272E.toInt(),
                    border = 0xFF2D333B.toInt(),
                    textPrimary = 0xFFE6EDF3.toInt(),
                    textSecondary = 0xFF9CA3AF.toInt(),
                    textMuted = 0xFF7D8590.toInt(),
                    accent = 0xFF58A6FF.toInt(),
                    star = 0xFFFBBF24.toInt(),
                    switchOn = 0xFF3FB950.toInt()
                )
            } else {
                PanelTheme(
                    isDark = false,
                    bg = 0xFFFAFAFA.toInt(),
                    cardBg = 0xFFFFFFFF.toInt(),
                    userCardBg = 0xFFE8F0FE.toInt(),
                    chipBg = 0xFFF3F4F6.toInt(),
                    border = 0xFFE5E7EB.toInt(),
                    textPrimary = 0xFF1F2328.toInt(),
                    textSecondary = 0xFF4B5563.toInt(),
                    textMuted = 0xFF9CA3AF.toInt(),
                    accent = 0xFF337BD6.toInt(),
                    star = 0xFFF59E0B.toInt(),
                    switchOn = 0xFF16A34A.toInt()
                )
            }
        }
    }
}
