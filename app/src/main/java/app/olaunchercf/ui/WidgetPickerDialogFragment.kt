package app.olaunchercf.ui

import android.app.Activity
import android.app.Dialog
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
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
import app.olaunchercf.helper.dp2px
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
        val widgetLabel: String,
        val cellsLabel: String,
        val preview: Drawable?,
        val info: AppWidgetProviderInfo
    )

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
        appWidgetHost = AppWidgetHost(ctx, Constants.APPWIDGET_HOST_ID)
        viewModel = ViewModelProvider(requireActivity())[MainViewModel::class.java]

        val allEntries = loadWidgetEntries()
        val filteredEntries = allEntries.toMutableList()

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121212"))
            val pad = dp2px(resources, 16)
            setPadding(pad, dp2px(resources, 24), pad, pad)
        }

        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(ctx).apply {
            text = getString(R.string.add_widget)
            textSize = 20f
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
            hint = "Search widgets…"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1E1E1E"))
            val padH = dp2px(resources, 12)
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
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val card = LinearLayout(parent.context).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundColor(Color.parseColor("#1C1C1C"))
                    val pad = dp2px(resources, 12)
                    setPadding(pad, pad, pad, pad)
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = dp2px(resources, 10)
                    }
                }
                val title = TextView(parent.context).apply {
                    id = android.R.id.text1
                    textSize = 15f
                    setTextColor(Color.WHITE)
                }
                val subtitle = TextView(parent.context).apply {
                    id = android.R.id.text2
                    textSize = 12f
                    setTextColor(Color.LTGRAY)
                }
                val previewImg = ImageView(parent.context).apply {
                    id = android.R.id.icon
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp2px(resources, 110)
                    ).apply {
                        topMargin = dp2px(resources, 8)
                    }
                }
                card.addView(title)
                card.addView(subtitle)
                card.addView(previewImg)
                return object : RecyclerView.ViewHolder(card) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val entry = filteredEntries[position]
                val card = holder.itemView as LinearLayout
                val title = card.findViewById<TextView>(android.R.id.text1)
                val subtitle = card.findViewById<TextView>(android.R.id.text2)
                val previewImg = card.findViewById<ImageView>(android.R.id.icon)

                title.text = "${entry.appName} — ${entry.widgetLabel}"
                subtitle.text = entry.cellsLabel
                previewImg.setImageDrawable(entry.preview)
                card.setOnClickListener { onWidgetSelected(entry.info) }
            }

            override fun getItemCount(): Int = filteredEntries.size
        }

        recyclerView.adapter = adapter
        root.addView(recyclerView)

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString()?.trim().orEmpty()
                filteredEntries.clear()
                if (q.isEmpty()) {
                    filteredEntries.addAll(allEntries)
                } else {
                    filteredEntries.addAll(allEntries.filter {
                        it.appName.contains(q, ignoreCase = true) ||
                            it.widgetLabel.contains(q, ignoreCase = true)
                    })
                }
                adapter.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        return Dialog(ctx, android.R.style.Theme_Material_NoActionBar).apply {
            setContentView(root)
        }
    }

    private fun loadWidgetEntries(): List<WidgetEntry> {
        val ctx = requireContext()
        val pm = ctx.packageManager
        return appWidgetManager.installedProviders.mapNotNull { info ->
            try {
                val appInfo = pm.getApplicationInfo(info.provider.packageName, 0)
                val appName = pm.getApplicationLabel(appInfo).toString()
                val widgetLabel = info.loadLabel(pm).ifEmpty { appName }
                val cols = ((info.minWidth + 30) / 70).coerceAtLeast(1)
                val rows = ((info.minHeight + 30) / 70).coerceAtLeast(1)
                val preview = info.loadPreviewImage(ctx, 0) ?: info.loadIcon(ctx, 0)
                WidgetEntry(
                    appName = appName,
                    widgetLabel = widgetLabel,
                    cellsLabel = "${cols}×${rows}",
                    preview = preview,
                    info = info
                )
            } catch (_: Exception) {
                null
            }
        }.sortedWith(compareBy({ it.appName.lowercase() }, { it.widgetLabel.lowercase() }))
    }

    private fun onWidgetSelected(info: AppWidgetProviderInfo) {
        val widgetId = appWidgetHost.allocateAppWidgetId()
        pendingWidgetId = widgetId
        pendingInfo = info

        if (appWidgetManager.bindAppWidgetIdIfAllowed(widgetId, info.provider)) {
            launchConfigureOrFinalize(widgetId, info)
        } else {
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            }
            bindLauncher.launch(intent)
        }
    }

    private fun launchConfigureOrFinalize(widgetId: Int, info: AppWidgetProviderInfo) {
        if (info.configure != null) {
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
                component = info.configure
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            }
            try {
                configureLauncher.launch(intent)
            } catch (_: Exception) {
                finalizeWidget(widgetId, info)
            }
        } else {
            finalizeWidget(widgetId, info)
        }
    }

    private fun finalizeWidget(widgetId: Int, info: AppWidgetProviderInfo) {
        val cols = ((info.minWidth + 30) / 70).coerceAtLeast(1)
        val spanWidth = if (cols <= 2) 1 else 2
        val heightDp = info.minHeight.coerceIn(100, 260)

        val current = prefs.homeWidgets
        current.add(
            HomeWidgetItem(
                widgetId = widgetId,
                page = targetPage,
                spanWidth = spanWidth,
                heightDp = heightDp
            )
        )
        prefs.homeWidgets = current
        if (targetPage + 1 > prefs.homePageCount) {
            prefs.homePageCount = targetPage + 1
        }
        viewModel.notifyWidgetsChanged()
        showToastShort(requireContext(), "Widget added to page ${targetPage + 1}")
        dismiss()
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
