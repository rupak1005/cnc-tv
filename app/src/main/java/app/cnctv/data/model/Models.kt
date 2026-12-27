package app.cnctv.data.model

data class RawStreamSpec(
    val url: String,
    val title: String,
    val poster: String,
    val nation: String,
    val licenseUrl: String,
    val userAgent: String,
    val cookie: String,
    val headers: Map<String, String>
)

data class StreamSource(
    val addonBase: String,
    val rawCncId: String,
    val provider: String,
    val streams: List<RawStreamSpec>
)

data class Channel(
    val number: Int,
    val name: String,
    val normalizedName: String,
    val category: String,
    val languages: List<String>,
    val isHd: Boolean,
    val poster: String,
    val sources: List<StreamSource>
)

enum class RefreshInterval(val label: String, val maxAgeMs: Long) {
    AUTO("Auto (6h)", 6L * 60L * 60L * 1000L),
    EVERY_DAY("Daily", 24L * 60L * 60L * 1000L),
    EVERY_WEEK("Weekly", 7L * 24L * 60L * 60L * 1000L),
    NEVER("Manual Only", Long.MAX_VALUE);

    companion object {
        fun fromName(name: String?): RefreshInterval =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class BufferPreset(
    val label: String,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val playbackBufferMs: Int,
    val rebufferMs: Int
) {
    LOW("Low (4s)", 4_000, 14_000, 1_200, 2_000),
    BALANCED("Balanced (12s)", 12_000, 30_000, 2_000, 3_000),
    HIGH("High (25s)", 25_000, 50_000, 3_500, 5_000),
    EXTRA_HIGH("Extra High (45s)", 45_000, 80_000, 5_000, 7_000);

    companion object {
        fun fromName(name: String?): BufferPreset =
            entries.firstOrNull { it.name == name } ?: BALANCED
    }
}

enum class AspectMode(val label: String) {
    FIT("Fit Screen"),
    FILL("Fill / Crop"),
    STRETCH("Stretch"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3");

    companion object {
        fun fromName(name: String?): AspectMode =
            entries.firstOrNull { it.name == name } ?: FIT
    }
}

enum class StreamFormatPriority(val label: String) {
    HLS_FIRST("Fast Start (HLS First)"),
    DASH_FIRST("Best Quality (DASH First)"),
    AUTO_FASTEST("Auto (Fastest Healthy)");

    companion object {
        fun fromName(name: String?): StreamFormatPriority =
            entries.firstOrNull { it.name == name } ?: HLS_FIRST
    }
}

sealed class FilterMode {
    data object All : FilterMode()
    data object RecentlyViewed : FilterMode()
    data object Favourites : FilterMode()
    data object HdChannels : FilterMode()
    data class Category(val category: String, val language: String?) : FilterMode()
    data class Search(val query: String) : FilterMode()
}
