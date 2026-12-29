package com.local.simpletimetable.domain

import kotlin.math.abs

object CoursePalette {
    // 16 balanced, clean Morandi / Material-inspired tones (ARGB Int)
    val colors: List<Int> = listOf(
        0xFF4A78D6.toInt(), // Cobalt Blue
        0xFF2E9B8C.toInt(), // Jade Teal
        0xFFE07A5F.toInt(), // Terracotta Coral
        0xFF7B61C8.toInt(), // Soft Iris
        0xFFD98E32.toInt(), // Warm Amber
        0xFF4B9E5F.toInt(), // Sage Green
        0xFFC95E84.toInt(), // Rose Berry
        0xFF3E8EB5.toInt(), // Cerulean
        0xFF9C66B8.toInt(), // Lavender Plum
        0xFF5D76A9.toInt(), // Slate Indigo
        0xFF2E8B6E.toInt(), // Forest Mint
        0xFFCB6D51.toInt(), // Burnt Sienna
        0xFF6A8D4D.toInt(), // Olive Leaf
        0xFFB85D72.toInt(), // Dusty Crimson
        0xFF4F8E9B.toInt(), // Steel Cyan
        0xFF8C7355.toInt(), // Warm Taupe
    )

    fun colorForName(name: String, existingColors: Collection<Int> = emptyList()): Int {
        if (name.isBlank()) return colors.first()
        val hash = abs(name.trim().hashCode())
        val baseIndex = hash % colors.size
        // Prefer an unused color if possible to avoid visual clashes
        val unused = colors.filterNot { it in existingColors }
        if (unused.isNotEmpty() && colors[baseIndex] in existingColors) {
            return unused[hash % unused.size]
        }
        return colors[baseIndex]
    }
}
