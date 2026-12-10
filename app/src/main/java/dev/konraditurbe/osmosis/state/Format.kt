package dev.konraditurbe.osmosis.state

/** A byte count for people: 1.23 GB, 45.6 MB, 789 KB. Decimal units, as the camera reports sizes. */
fun fmtBytes(b: Long): String = when {
    b >= 1_000_000_000 -> "%.2f GB".format(b / 1e9)
    b >= 1_000_000 -> "%.1f MB".format(b / 1e6)
    b >= 1_000 -> "%.0f KB".format(b / 1e3)
    else -> "$b B"
}
