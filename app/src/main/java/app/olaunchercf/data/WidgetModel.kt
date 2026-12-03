package app.olaunchercf.data

data class HomeWidgetItem(
    val widgetId: Int,
    val page: Int = 0,
    val colSpan: Int = 4, // 1..4 columns (4 = full width, 2 = half width)
    val rowSpan: Int = 2, // 1..6 rows (~80dp per row)
    // Legacy fields kept for backwards-compatible Gson deserialization
    val spanWidth: Int = 2,
    val heightDp: Int = 140
) {
    fun effectiveColSpan(): Int = colSpan.coerceIn(1, 4)
    fun effectiveRowSpan(): Int = rowSpan.coerceIn(1, 6)
}

data class PageConfig(
    val appsNum: Int = 6,
    val alignment: Constants.Gravity = Constants.Gravity.Left,
    val alignTop: Boolean = false,
    val alignBottom: Boolean = false,
    val extendArea: Boolean = false
)
