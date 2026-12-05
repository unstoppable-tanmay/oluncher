package app.olaunchercf.ui

import android.app.Activity
import android.app.Dialog
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.olaunchercf.MainViewModel
import app.olaunchercf.R
import app.olaunchercf.data.Constants
import app.olaunchercf.data.HomeWidgetItem
import app.olaunchercf.data.Prefs
import app.olaunchercf.helper.AppWidgetHostHolder
import app.olaunchercf.helper.dp2px
import app.olaunchercf.helper.maxWidgetRowsForPage
import app.olaunchercf.helper.showToastShort

class WidgetPickerDialogFragment : DialogFragment() {

    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var appWidgetHost: AppWidgetHost
    private lateinit var prefs: Prefs
    private lateinit var viewModel: MainViewModel

    private var targetPage: Int = 0
    private var pendingWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    private var pendingInfo: AppWidgetProviderInfo? = null

    private data class WidgetEntry(
        val appName: String,
        val packageName: String,
        val widgetLabel: String,
        val cols: Int,
        val rows: Int,
        val preview: Drawable?,
        val info: AppWidgetProviderInfo
    )

    private sealed class PickerRow {
        data class AppHeader(
            val packageName: String,
            val appName: String,
            val appIcon: Drawable?,
            val count: Int,
            val expanded: Boolean
        ) : PickerRow()

        data class WidgetItem(val entry: WidgetEntry) : PickerRow()
    }

    private val configureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val widgetId = pendingWidgetId
        val info = pendingInfo
        if (result.resultCode == Activity.RESULT_OK && widgetId > 0 && info != null) {
            finalizeWidget(widgetId, info)
        } else if (widgetId > 0) {
            appWidgetHost.deleteAppWidgetId(widgetId)
        }
        pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        pendingInfo = null
    }

    private val bindLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val widgetId = pendingWidgetId
        val info = pendingInfo
        if (result.resultCode == Activity.RESULT_OK && widgetId > 0 && info != null) {
            launchConfigureOrFinalize(widgetId, info)
        } else {
            if (widgetId > 0) appWidgetHost.deleteAppWidgetId(widgetId)
            pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
            pendingInfo = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, android.R.style.Theme_Material_NoActionBar)
        targetPage = arguments?.getInt(ARG_PAGE, 0) ?: 0
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val ctx = requireContext()
        prefs = Prefs(ctx)
        appWidgetManager = AppWidgetManager.getInstance(ctx)
        appWidgetHost = AppWidgetHostHolder.get(ctx)
        viewModel = ViewModelProvider(requireActivity())[MainViewModel::class.java]

        val grouped = loadGroupedWidgets()
        val expandedPackages = grouped.keys.toMutableSet()
        var currentQuery = ""
        val visibleRows = mutableListOf<PickerRow>()

        fun rebuildRows() {
            visibleRows.clear()
            val q = currentQuery.trim()
            for ((pkg, pair) in grouped) {
                val (appName, appIcon, entries) = pair
                val matching = if (q.isEmpty()) entries else entries.filter {
                    it.appName.contains(q, ignoreCase = true) ||
                        it.widgetLabel.contains(q, ignoreCase = true)
                }
                if (matching.isEmpty()) continue
                val isExpanded = q.isNotEmpty() || expandedPackages.contains(pkg)
                visibleRows.add(PickerRow.AppHeader(pkg, appName, appIcon, matching.size, isExpanded))
                if (isExpanded) {
                    matching.forEach { visibleRows.add(PickerRow.WidgetItem(it)) }
                }
            }
        }
        rebuildRows()

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#111111"))
            val pad = dp2px(resources, 16)
            setPadding(pad, dp2px(resources, 24), pad, pad)
        }

        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(ctx).apply {
            text = "Widgets • Page ${targetPage + 1}"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeButton = TextView(ctx).apply {
            text = getString(R.string.close)
            textSize = 15f
            setTextColor(Color.LTGRAY)
            setPadding(dp2px(resources, 12), dp2px(resources, 8), dp2px(resources, 4), dp2px(resources, 8))
            setOnClickListener { dismiss() }
        }
        headerRow.addView(titleView)
        headerRow.addView(closeButton)
        root.addView(headerRow)

        val searchBox = EditText(ctx).apply {
            hint = "Search apps or widgets…"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E1E1E"))
                cornerRadius = dp2px(resources, 12).toFloat()
            }
            val padH = dp2px(resources, 14)
            val padV = dp2px(resources, 10)
            setPadding(padH, padV, padH, padV)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp2px(resources, 12)
                bottomMargin = dp2px(resources, 12)
            }
        }
        root.addView(searchBox)

        val recyclerView = RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        lateinit var adapter: RecyclerView.Adapter<RecyclerView.ViewHolder>
        adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemViewType(position: Int): Int {
                return when (visibleRows[position]) {
                    is PickerRow.AppHeader -> 0
                    is PickerRow.WidgetItem -> 1
                }
            }

            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val pCtx = parent.context
                return if (viewType == 0) {
                    val row = LinearLayout(pCtx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        val padV = dp2px(resources, 12)
                        val padH = dp2px(resources, 8)
                        setPadding(padH, padV, padH, padV)
                        layoutParams = RecyclerView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    val icon = ImageView(pCtx).apply {
                        id = android.R.id.icon
                        val size = dp2px(resources, 28)
                        layoutParams = LinearLayout.LayoutParams(size, size).apply {
                            marginEnd = dp2px(resources, 12)
                        }
                    }
                    val name = TextView(pCtx).apply {
                        id = android.R.id.text1
                        textSize = 16f
                        setTextColor(Color.WHITE)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    val count = TextView(pCtx).apply {
                        id = android.R.id.text2
                        textSize = 13f
                        setTextColor(Color.GRAY)
                    }
                    row.addView(icon)
                    row.addView(name)
                    row.addView(count)
                    object : RecyclerView.ViewHolder(row) {}
                } else {
                    val card = LinearLayout(pCtx).apply {
                        orientation = LinearLayout.VERTICAL
                        background = GradientDrawable().apply {
                            setColor(Color.parseColor("#1B1B1B"))
                            cornerRadius = dp2px(resources, 14).toFloat()
                        }
                        val pad = dp2px(resources, 14)
                        setPadding(pad, pad, pad, pad)
                        layoutParams = RecyclerView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply {
                            marginStart = dp2px(resources, 8)
                            marginEnd = dp2px(resources, 8)
                            bottomMargin = dp2px(resources, 10)
                        }
                    }
                    val title = TextView(pCtx).apply {
                        id = android.R.id.text1
                        textSize = 14f
                        setTextColor(Color.WHITE)
                    }
                    val previewBox = FrameLayout(pCtx).apply {
                        id = android.R.id.custom
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            dp2px(resources, 120)
                        ).apply {
                            topMargin = dp2px(resources, 10)
                        }
                    }
                    card.addView(title)
                    card.addView(previewBox)
                    object : RecyclerView.ViewHolder(card) {}
                }
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                when (val row = visibleRows[position]) {
                    is PickerRow.AppHeader -> {
                        val v = holder.itemView as LinearLayout
                        v.findViewById<ImageView>(android.R.id.icon).setImageDrawable(row.appIcon)
                        v.findViewById<TextView>(android.R.id.text1).text = row.appName
                        v.findViewById<TextView>(android.R.id.text2).text =
                            "${row.count} ${if (row.expanded) "▲" else "▼"}"
                        v.setOnClickListener {
                            if (expandedPackages.contains(row.packageName)) {
                                expandedPackages.remove(row.packageName)
                            } else {
                                expandedPackages.add(row.packageName)
                            }
                            rebuildRows()
                            adapter.notifyDataSetChanged()
                        }
                    }
                    is PickerRow.WidgetItem -> {
                        val entry = row.entry
                        val card = holder.itemView as LinearLayout
                        card.findViewById<TextView>(android.R.id.text1).text =
                            "${entry.widgetLabel}  (${entry.cols}×${entry.rows})"

                        val previewBox = card.findViewById<FrameLayout>(android.R.id.custom)
                        previewBox.removeAllViews()

                        var rendered = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && entry.info.previewLayout != 0) {
                            try {
                                val pkgCtx = ctx.createPackageContext(entry.packageName, 0)
                                val rv = RemoteViews(entry.packageName, entry.info.previewLayout)
                                val previewView = rv.apply(pkgCtx, previewBox)
                                previewBox.addView(previewView)
                                rendered = true
                            } catch (_: Throwable) {}
                        }
                        if (!rendered) {
                            val img = ImageView(ctx).apply {
                                scaleType = ImageView.ScaleType.FIT_CENTER
                                setImageDrawable(entry.preview)
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                            previewBox.addView(img)
                        }

                        card.setOnClickListener { onWidgetSelected(entry.info) }
                    }
                }
            }

            override fun getItemCount(): Int = visibleRows.size
        }

        recyclerView.adapter = adapter
        root.addView(recyclerView)

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s?.toString().orEmpty()
                rebuildRows()
                adapter.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        return Dialog(ctx, android.R.style.Theme_Material_NoActionBar).apply {
            setContentView(root)
        }
    }

    private data class AppGroup(
        val appName: String,
        val appIcon: Drawable?,
        val entries: MutableList<WidgetEntry>
    )

    private fun loadGroupedWidgets(): Map<String, AppGroup> {
        val ctx = requireContext()
        val pm = ctx.packageManager
        val groups = linkedMapOf<String, AppGroup>()

        val sortedProviders = appWidgetManager.installedProviders.sortedBy {
            try {
                val appInfo = pm.getApplicationInfo(it.provider.packageName, 0)
                pm.getApplicationLabel(appInfo).toString().lowercase()
            } catch (_: Exception) {
                it.provider.packageName
            }
        }

        for (info in sortedProviders) {
            try {
                val pkg = info.provider.packageName
                val appInfo = pm.getApplicationInfo(pkg, 0)
                val appName = pm.getApplicationLabel(appInfo).toString()
                val appIcon = pm.getApplicationIcon(appInfo)
                val widgetLabel = info.loadLabel(pm).ifEmpty { appName }
                val cols = ((info.minWidth + 30) / 70).coerceIn(1, 4)
                val rows = ((info.minHeight + 30) / 70).coerceIn(1, 6)
                val preview = info.loadPreviewImage(ctx, 0) ?: info.loadIcon(ctx, 0)

                val group = groups.getOrPut(pkg) { AppGroup(appName, appIcon, mutableListOf()) }
                group.entries.add(
                    WidgetEntry(
                        appName = appName,
                        packageName = pkg,
                        widgetLabel = widgetLabel,
                        cols = cols,
                        rows = rows,
                        preview = preview,
                        info = info
                    )
                )
            } catch (_: Exception) {}
        }
        return groups
    }

    private fun onWidgetSelected(info: AppWidgetProviderInfo) {
        val widgetId = appWidgetHost.allocateAppWidgetId()
        pendingWidgetId = widgetId
        pendingInfo = info

        val bound = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            appWidgetManager.bindAppWidgetIdIfAllowed(widgetId, info.profile, info.provider, null)
        } else {
            appWidgetManager.bindAppWidgetIdIfAllowed(widgetId, info.provider)
        }

        if (bound) {
            launchConfigureOrFinalize(widgetId, info)
        } else {
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
                }
            }
            bindLauncher.launch(intent)
        }
    }

    private fun launchConfigureOrFinalize(widgetId: Int, info: AppWidgetProviderInfo) {
        if (info.configure != null) {
            val maxRows = maxWidgetRowsForPage(requireContext(), targetPage)
            viewModel.pendingConfigureWidgetId = widgetId
            viewModel.pendingConfigurePage = targetPage
            viewModel.pendingConfigureCols = ((info.minWidth + 30) / 70).coerceIn(1, 4)
            viewModel.pendingConfigureRows = ((info.minHeight + 30) / 70).coerceIn(1, maxRows)
            try {
                appWidgetHost.startAppWidgetConfigureActivityForResult(
                    requireActivity(),
                    widgetId,
                    0,
                    Constants.REQUEST_CODE_CONFIGURE_WIDGET,
                    null
                )
                dismissAllowingStateLoss()
            } catch (_: Throwable) {
                viewModel.pendingConfigureWidgetId = -1
                finalizeWidget(widgetId, info)
            }
        } else {
            finalizeWidget(widgetId, info)
        }
    }

    private fun finalizeWidget(widgetId: Int, info: AppWidgetProviderInfo) {
        if (!isAdded) return
        if (appWidgetManager.getAppWidgetInfo(widgetId) == null) {
            appWidgetHost.deleteAppWidgetId(widgetId)
            showToastShort(requireContext(), "Could not add this widget")
            return
        }

        val maxRows = maxWidgetRowsForPage(requireContext(), targetPage)
        val current = prefs.homeWidgets
        val usedRows = current.filter { it.page == targetPage }.sumOf { it.effectiveRowSpan() }
        val cols = ((info.minWidth + 30) / 70).coerceIn(1, 4)
        val rows = ((info.minHeight + 30) / 70).coerceIn(1, maxRows)

        if (usedRows + rows > maxRows && current.any { it.page == targetPage }) {
            appWidgetHost.deleteAppWidgetId(widgetId)
            showToastShort(requireContext(), "Not enough space on Page ${targetPage + 1}")
            return
        }

        current.add(
            HomeWidgetItem(
                widgetId = widgetId,
                page = targetPage,
                colSpan = cols,
                rowSpan = rows
            )
        )
        prefs.homeWidgets = current
        if (targetPage + 1 > prefs.homePageCount) {
            prefs.homePageCount = targetPage + 1
        }
        viewModel.notifyWidgetsChanged()
        showToastShort(requireContext(), "Widget added to page ${targetPage + 1}")
        dismissAllowingStateLoss()
    }

    companion object {
        private const val ARG_PAGE = "arg_page"

        fun newInstance(page: Int = 0): WidgetPickerDialogFragment {
            return WidgetPickerDialogFragment().apply {
                arguments = bundleOf(ARG_PAGE to page)
            }
        }
    }
}
