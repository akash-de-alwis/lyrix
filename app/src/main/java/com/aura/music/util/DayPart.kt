package com.aura.music.util

/** Part of the day, used for the Home greeting ("Good morning" etc.). */
enum class DayPart {
    Morning, Afternoon, Evening, Night;

    companion object {
        fun fromHour(hour: Int): DayPart = when (hour) {
            in 5..11 -> Morning
            in 12..16 -> Afternoon
            in 17..21 -> Evening
            else -> Night
        }
    }
}
