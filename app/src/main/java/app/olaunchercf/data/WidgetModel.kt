package app.olaunchercf.data

data class HomeWidgetItem(
    val widgetId: Int,
    val page: Int = 0,
    val spanWidth: Int = 2, // 1 = half width (2 per row), 2 = full width
    val heightDp: Int = 140
)
