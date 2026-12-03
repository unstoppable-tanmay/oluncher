package app.olaunchercf.ui

import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Vibrator
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.core.view.size
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.MarginPageTransformer
import androidx.viewpager2.widget.ViewPager2
import app.olaunchercf.MainViewModel
import app.olaunchercf.R
import app.olaunchercf.data.AppModel
import app.olaunchercf.data.Constants
import app.olaunchercf.data.Constants.Action
import app.olaunchercf.data.Constants.AppDrawerFlag
import app.olaunchercf.data.HomeWidgetItem
import app.olaunchercf.data.Prefs
import app.olaunchercf.databinding.FragmentHomeBinding
import app.olaunchercf.databinding.PageHomeMainBinding
import app.olaunchercf.helper.*
import app.olaunchercf.listener.OnSwipeTouchListener
import app.olaunchercf.listener.ViewSwipeTouchListener
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt


class HomeFragment : Fragment(), View.OnClickListener, View.OnLongClickListener {

    private lateinit var prefs: Prefs
    private lateinit var viewModel: MainViewModel
    private lateinit var deviceManager: DevicePolicyManager
    private lateinit var vibrator: Vibrator
    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var appWidgetHost: AppWidgetHost

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private val pageBindings = mutableMapOf<Int, PageHomeMainBinding>()
    private lateinit var pagerAdapter: HomePagerAdapter

    private var isEditMode: Boolean = false
    private var resizingWidgetId: Int = -1

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        val view = binding.root
        prefs = Prefs(requireContext())

        if (prefs.firstSettingsOpen()) {
            binding.firstRunTips.visibility = View.VISIBLE
            binding.setDefaultLauncher.visibility = View.GONE
        }

        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        viewModel = activity?.run {
            ViewModelProvider(this)[MainViewModel::class.java]
        } ?: throw Exception("Invalid Activity")

        deviceManager = context?.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        vibrator = context?.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        appWidgetManager = AppWidgetManager.getInstance(requireContext())
        appWidgetHost = AppWidgetHostHolder.get(requireContext())

        setupPager()
        setupEditModeBar()
        initObservers()
        binding.setDefaultLauncher.setOnClickListener(this)
    }

    private fun setupPager() {
        pagerAdapter = HomePagerAdapter()
        binding.homePager.adapter = pagerAdapter
        binding.homePager.offscreenPageLimit = 2
        binding.homePager.setPageTransformer(MarginPageTransformer(dp2px(resources, 16)))
        binding.homePager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updatePageIndicator(position)
            }
        })
        attachHorizontalEdgeSwipes()
        updatePageIndicator(binding.homePager.currentItem)
    }

    private fun setupEditModeBar() {
        binding.editWidgetsBtn.setOnClickListener {
            val page = binding.homePager.currentItem
            setEditMode(false)
            WidgetPickerDialogFragment.newInstance(page)
                .show(parentFragmentManager, "widget_picker")
        }
        binding.editSettingsBtn.setOnClickListener {
            val currentPage = binding.homePager.currentItem
            setEditMode(false)
            try {
                findNavController().navigate(
                    R.id.action_mainFragment_to_settingsFragment,
                    bundleOf("page" to currentPage)
                )
            } catch (_: Exception) {}
        }
    }

    private fun setEditMode(enabled: Boolean) {
        if (_binding == null || !isAdded) return
        isEditMode = enabled
        if (!enabled) resizingWidgetId = -1
        binding.editModeBar.visibility = if (enabled) View.VISIBLE else View.GONE

        val scale = if (enabled) 0.84f else 1.0f
        val transY = if (enabled) -dp2px(resources, 24).toFloat() else 0f
        binding.homePager.animate()
            .scaleX(scale)
            .scaleY(scale)
            .translationY(transY)
            .setDuration(180)
            .start()

        pageBindings.forEach { (pageIdx, page) ->
            page.root.background = if (enabled) {
                GradientDrawable().apply {
                    setColor(Color.parseColor("#14FFFFFF"))
                    setStroke(dp2px(resources, 1), Color.parseColor("#55FFFFFF"))
                    cornerRadius = dp2px(resources, 20).toFloat()
                }
            } else null

            updatePageDeleteBadge(page, pageIdx)
        }
        postRefreshAllPages()
    }

    private fun updatePageDeleteBadge(page: PageHomeMainBinding, pageIdx: Int) {
        val existing = page.root.findViewWithTag<View>("page_delete_badge")
        if (existing != null) {
            page.root.removeView(existing)
        }
        if (!isEditMode || pageIdx <= 0) return

        val size = dp2px(resources, 34)
        val pad = dp2px(resources, 7)
        val badge = ImageView(requireContext()).apply {
            tag = "page_delete_badge"
            setImageResource(android.R.drawable.ic_menu_delete)
            setColorFilter(Color.WHITE)
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC222222"))
                setStroke(dp2px(resources, 1), Color.WHITE)
            }
            setOnClickListener {
                confirmDeletePage(pageIdx)
            }
        }
        page.root.addView(badge, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.END).apply {
            topMargin = dp2px(resources, 12)
            marginEnd = dp2px(resources, 12)
        })
    }

    private fun confirmDeletePage(pageIndex: Int) {
        if (pageIndex <= 0 || prefs.homePageCount <= 1) return
        AlertDialog.Builder(requireContext())
            .setTitle("Delete Page ${pageIndex + 1}?")
            .setMessage("All widgets on this page will be removed.")
            .setPositiveButton("Delete") { _, _ ->
                val remaining = prefs.homeWidgets.mapNotNull { w ->
                    when {
                        w.page == pageIndex -> {
                            appWidgetHost.deleteAppWidgetId(w.widgetId)
                            null
                        }
                        w.page > pageIndex -> w.copy(page = w.page - 1)
                        else -> w
                    }
                }.toMutableList()
                prefs.homeWidgets = remaining
                prefs.homePageCount = (prefs.homePageCount - 1).coerceAtLeast(1)
                binding.homePager.setCurrentItem((pageIndex - 1).coerceAtLeast(0), true)
                viewModel.notifyWidgetsChanged()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun attachHorizontalEdgeSwipes() {
        val recyclerView = binding.homePager.getChildAt(0) as? RecyclerView ?: return
        val detector = GestureDetector(requireContext(), object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: MotionEvent,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (isEditMode || resizingWidgetId != -1) return false
                val diffX = e2.x - e1.x
                val diffY = e2.y - e1.y
                if (abs(diffX) <= abs(diffY) * 1.5f || abs(velocityX) <= 150) return false

                if (binding.homePager.currentItem == 0 && diffX > 120) {
                    triggerSwipeLeftAction()
                    return true
                }
                if (prefs.homePageCount == 1 && diffX < -120) {
                    triggerSwipeRightAction()
                    return true
                }
                return false
            }
        })
        recyclerView.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                detector.onTouchEvent(e)
                return false
            }
        })
    }

    private fun triggerSwipeLeftAction() {
        when (val action = prefs.swipeLeftAction) {
            Action.OpenApp -> openSwipeLeftApp()
            else -> handleOtherAction(action)
        }
    }

    private fun triggerSwipeRightAction() {
        when (val action = prefs.swipeRightAction) {
            Action.OpenApp -> openSwipeRightApp()
            else -> handleOtherAction(action)
        }
    }

    private fun updatePageIndicator(currentPage: Int) {
        val totalPages = prefs.homePageCount
        val indicator = binding.pageIndicator
        indicator.removeAllViews()
        if (totalPages <= 1) {
            indicator.visibility = View.GONE
            return
        }
        indicator.visibility = View.VISIBLE
        val dotSize = dp2px(resources, 6)
        val dotMargin = dp2px(resources, 4)
        for (i in 0 until totalPages) {
            val dot = View(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(dotSize, dotSize).apply {
                    marginStart = dotMargin
                    marginEnd = dotMargin
                }
                setBackgroundResource(android.R.drawable.presence_invisible)
                alpha = if (i == currentPage) 1.0f else 0.35f
            }
            indicator.addView(dot)
        }
    }

    override fun onStart() {
        super.onStart()
        if (prefs.showStatusBar) showStatusBar(requireActivity()) else hideStatusBar(requireActivity())

        try {
            appWidgetHost.startListening()
        } catch (_: Exception) {}
        postRefreshAllPages()
    }

    override fun onStop() {
        try {
            appWidgetHost.stopListening()
        } catch (_: Exception) {}
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (binding.firstRunTips.visibility == View.GONE) {
            binding.setDefaultLauncher.visibility =
                if (isOlauncherDefault(requireContext())) View.GONE else View.VISIBLE
        }
    }

    override fun onDestroyView() {
        pageBindings.clear()
        _binding = null
        super.onDestroyView()
    }

    override fun onClick(view: View) {
        if (isEditMode) {
            setEditMode(false)
            return
        }
        if (resizingWidgetId != -1) {
            resizingWidgetId = -1
            postRefreshAllPages()
            return
        }
        when (view.id) {
            R.id.setDefaultLauncher -> viewModel.resetDefaultLauncherApp(requireContext())
            else -> {
                try {
                    val appLocation = view.id.toString().toInt()
                    homeAppClicked(appLocation)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    override fun onLongClick(view: View): Boolean {
        if (prefs.homeLocked) return true

        val n = view.id
        val name = prefs.getHomeAppModel(n).appLabel
        showAppList(AppDrawerFlag.SetHomeApp, name.isNotEmpty(), n)
        return true
    }

    private fun initObservers() {
        with(viewModel) {
            homeWidgetsVersion.observe(viewLifecycleOwner) {
                binding.homePager.post {
                    if (_binding == null || !isAdded) return@post
                    pagerAdapter.notifyDataSetChanged()
                    updatePageIndicator(binding.homePager.currentItem)
                    refreshAllPages()
                }
            }
            pageConfigsVersion.observe(viewLifecycleOwner) {
                postRefreshAllPages()
            }
            exitHomeEditMode.observe(viewLifecycleOwner) {
                if (resizingWidgetId != -1) {
                    resizingWidgetId = -1
                    postRefreshAllPages()
                } else if (isEditMode) {
                    setEditMode(false)
                }
            }
            scrollToFirstPage.observe(viewLifecycleOwner) {
                if (_binding != null && isAdded) {
                    if (resizingWidgetId != -1) resizingWidgetId = -1
                    if (isEditMode) setEditMode(false)
                    if (binding.homePager.currentItem != 0) {
                        binding.homePager.setCurrentItem(0, true)
                    }
                }
            }
        }
    }

    private fun postRefreshAllPages() {
        if (_binding == null || !isAdded) return
        binding.homePager.post {
            if (_binding != null && isAdded) refreshAllPages()
        }
    }

    private fun refreshAllPages() {
        pageBindings.forEach { (pageIdx, page) ->
            renderPage(page, pageIdx)
        }
    }

    private fun renderPage(page: PageHomeMainBinding, pageIdx: Int) {
        val config = prefs.getPageConfig(pageIdx)
        val container = page.homeAppsContainer
        val existingPill = container.findViewWithTag<View>("pinned_apps_edit_pill")
        if (existingPill != null) container.removeView(existingPill)

        if (config.appsNum == 0 && !isEditMode) {
            container.visibility = View.GONE
            container.background = null
            page.homeAppsLayout.removeAllViews()
        } else {
            container.visibility = View.VISIBLE
            val verticalAlignment = when {
                config.alignTop -> Gravity.TOP
                config.alignBottom -> Gravity.BOTTOM
                else -> Gravity.CENTER_VERTICAL
            }
            page.homeAppsLayout.gravity = config.alignment.value() or verticalAlignment
            page.homeAppsLayout.removeAllViews()

            val lp = container.layoutParams as? ViewGroup.MarginLayoutParams
            if (isEditMode) {
                if (lp != null) {
                    val mh = dp2px(resources, 16)
                    val mv = dp2px(resources, 8)
                    lp.setMargins(mh, mv, mh, mv)
                    container.layoutParams = lp
                }
                val pad = dp2px(resources, 12)
                page.homeAppsLayout.setPadding(pad, pad, pad, pad)
                container.background = GradientDrawable().apply {
                    setColor(Color.parseColor("#12FFFFFF"))
                    setStroke(dp2px(resources, 1), Color.parseColor("#88FFFFFF"))
                    cornerRadius = dp2px(resources, 14).toFloat()
                }
                addPinnedAppsEditControls(container, pageIdx, config)
            } else {
                if (lp != null) {
                    lp.setMargins(0, 0, 0, 0)
                    container.layoutParams = lp
                }
                val padH = dp2px(resources, 20)
                val padTop = dp2px(resources, 12)
                page.homeAppsLayout.setPadding(padH, padTop, padH, 0)
                container.background = null
            }

            updateAppCount(page, pageIdx, config.appsNum)
        }
        renderWidgetGrid(page.topWidgetGrid, pageIdx)
        updatePageDeleteBadge(page, pageIdx)
    }

    private fun addPinnedAppsEditControls(
        container: FrameLayout,
        pageIdx: Int,
        config: app.olaunchercf.data.PageConfig
    ) {
        val ctx = requireContext()
        val bar = LinearLayout(ctx).apply {
            tag = "pinned_apps_edit_pill"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CC1A1A1A"))
                cornerRadius = dp2px(resources, 18).toFloat()
            }
            val padH = dp2px(resources, 14)
            val padV = dp2px(resources, 8)
            setPadding(padH, padV, padH, padV)
        }

        fun ctrlBtn(label: String, onClick: () -> Unit): TextView {
            return TextView(ctx).apply {
                text = label
                textSize = 16f
                setTextColor(Color.WHITE)
                setPadding(dp2px(resources, 12), dp2px(resources, 4), dp2px(resources, 12), dp2px(resources, 4))
                setOnClickListener { onClick() }
            }
        }

        val countView = TextView(ctx).apply {
            text = "${config.appsNum}"
            textSize = 15f
            setTextColor(Color.LTGRAY)
            setPadding(dp2px(resources, 6), 0, dp2px(resources, 6), 0)
        }
        bar.addView(ctrlBtn("-") {
            if (config.appsNum > 0) {
                prefs.setPageConfig(pageIdx, config.copy(appsNum = config.appsNum - 1))
                viewModel.notifyPageConfigChanged()
            }
        })
        bar.addView(countView)
        bar.addView(ctrlBtn("+") {
            if (config.appsNum < Constants.MAX_HOME_APPS) {
                prefs.setPageConfig(pageIdx, config.copy(appsNum = config.appsNum + 1))
                viewModel.notifyPageConfigChanged()
            }
        })
        val hLabel = when (config.alignment) {
            Constants.Gravity.Left -> "←"
            Constants.Gravity.Center -> "↔"
            Constants.Gravity.Right -> "→"
        }
        bar.addView(ctrlBtn(hLabel) {
            val next = when (config.alignment) {
                Constants.Gravity.Left -> Constants.Gravity.Center
                Constants.Gravity.Center -> Constants.Gravity.Right
                Constants.Gravity.Right -> Constants.Gravity.Left
            }
            prefs.setPageConfig(pageIdx, config.copy(alignment = next))
            viewModel.notifyPageConfigChanged()
        })
        val vLabel = when {
            config.alignTop -> "↑"
            config.alignBottom -> "↓"
            else -> "↕"
        }
        bar.addView(ctrlBtn(vLabel) {
            val next = when {
                config.alignTop -> config.copy(alignTop = false, alignBottom = false)
                !config.alignBottom -> config.copy(alignTop = false, alignBottom = true)
                else -> config.copy(alignTop = true, alignBottom = false)
            }
            prefs.setPageConfig(pageIdx, next)
            viewModel.notifyPageConfigChanged()
        })

        container.addView(bar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ))
    }

    private fun renderWidgetGrid(container: LinearLayout, pageIndex: Int) {
        container.removeAllViews()
        val pageWidgets = prefs.homeWidgets.filter { it.page == pageIndex }

        if (pageWidgets.isEmpty()) {
            container.visibility = View.GONE
            return
        }
        container.visibility = View.VISIBLE

        val gapPx = dp2px(resources, 8)
        val rowHeightPx = dp2px(resources, 80)

        var i = 0
        while (i < pageWidgets.size) {
            val rowItems = mutableListOf<HomeWidgetItem>()
            var usedCols = 0
            while (i < pageWidgets.size) {
                val item = pageWidgets[i]
                val cols = item.effectiveColSpan()
                if (rowItems.isEmpty() || usedCols + cols <= 4) {
                    rowItems.add(item)
                    usedCols += cols
                    i++
                    if (usedCols >= 4) break
                } else {
                    break
                }
            }

            if (rowItems.size == 1) {
                val item = rowItems[0]
                val wView = buildWidgetView(item, totalCols = 4)
                if (wView != null) {
                    container.addView(wView, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        item.effectiveRowSpan() * rowHeightPx
                    ).apply { bottomMargin = gapPx })
                }
            } else {
                val row = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = gapPx }
                }
                rowItems.forEachIndexed { idx, item ->
                    val wView = buildWidgetView(item, totalCols = item.effectiveColSpan())
                    if (wView != null) {
                        row.addView(wView, LinearLayout.LayoutParams(
                            0,
                            item.effectiveRowSpan() * rowHeightPx,
                            item.effectiveColSpan().toFloat()
                        ).apply {
                            if (idx > 0) marginStart = gapPx / 2
                            if (idx < rowItems.lastIndex) marginEnd = gapPx / 2
                        })
                    }
                }
                container.addView(row)
            }
        }
    }

    private fun removeBrokenWidget(widgetId: Int) {
        val updated = prefs.homeWidgets.filterNot { it.widgetId == widgetId }.toMutableList()
        prefs.homeWidgets = updated
        try {
            appWidgetHost.deleteAppWidgetId(widgetId)
        } catch (_: Throwable) {}
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildWidgetView(item: HomeWidgetItem, totalCols: Int): View? {
        val info = appWidgetManager.getAppWidgetInfo(item.widgetId)
        if (info == null) {
            removeBrokenWidget(item.widgetId)
            return null
        }

        val hostView: AppWidgetHostView = try {
            appWidgetHost.createView(requireContext(), item.widgetId, info).apply {
                setAppWidget(item.widgetId, info)
            }
        } catch (_: Throwable) {
            removeBrokenWidget(item.widgetId)
            return null
        }

        val screenWidthDp = (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt() - 40
        val widthDp = ((screenWidthDp * totalCols) / 4).coerceAtLeast(70)
        val heightDp = item.effectiveRowSpan() * 80
        try {
            hostView.updateAppWidgetSize(null, widthDp, heightDp, widthDp, heightDp)
        } catch (_: Throwable) {}

        val wrapper = FrameLayout(requireContext())
        wrapper.addView(hostView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        val isResizingThis = resizingWidgetId == item.widgetId
        if (isResizingThis || isEditMode) {
            attachResizeOverlay(wrapper, item)
        } else {
            val onLongPress = View.OnLongClickListener {
                resizingWidgetId = item.widgetId
                postRefreshAllPages()
                true
            }
            wrapper.setOnLongClickListener(onLongPress)
            hostView.setOnLongClickListener(onLongPress)
        }
        return wrapper
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachResizeOverlay(
        wrapper: FrameLayout,
        item: HomeWidgetItem
    ) {
        val ctx = requireContext()
        val border = View(ctx).apply {
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                setStroke(dp2px(resources, 2), Color.WHITE)
                cornerRadius = dp2px(resources, 12).toFloat()
            }
        }
        wrapper.addView(border, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        val trashSize = dp2px(resources, 30)
        val trashPad = dp2px(resources, 6)
        val trashBtn = ImageView(ctx).apply {
            setImageResource(android.R.drawable.ic_menu_delete)
            setColorFilter(Color.WHITE)
            setPadding(trashPad, trashPad, trashPad, trashPad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC1A1A1A"))
                setStroke(dp2px(resources, 1), Color.WHITE)
            }
            setOnClickListener {
                removeBrokenWidget(item.widgetId)
                resizingWidgetId = -1
                viewModel.notifyWidgetsChanged()
            }
        }

        wrapper.addView(trashBtn, FrameLayout.LayoutParams(
            trashSize,
            trashSize,
            Gravity.TOP or Gravity.END
        ).apply {
            topMargin = dp2px(resources, 6)
            marginEnd = dp2px(resources, 6)
        })

        val handleSize = dp2px(resources, 20)
        val handleColor = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
            setStroke(dp2px(resources, 2), Color.parseColor("#333333"))
        }

        fun createHandle(gravity: Int, isHorizontal: Boolean, sign: Int): View {
            return View(ctx).apply {
                background = handleColor
                var startX = 0f
                var startY = 0f
                var startCols = item.effectiveColSpan()
                var startRows = item.effectiveRowSpan()
                var pendingCols = startCols
                var pendingRows = startRows
                val maxRows = maxWidgetRowsForPage(ctx, item.page)

                setOnTouchListener { v, event ->
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> {
                            binding.homePager.isUserInputEnabled = false
                            startX = event.rawX
                            startY = event.rawY
                            startCols = item.effectiveColSpan()
                            startRows = item.effectiveRowSpan()
                            pendingCols = startCols
                            pendingRows = startRows
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            try {
                                if (isHorizontal) {
                                    val cellPx = ((resources.displayMetrics.widthPixels - dp2px(resources, 40)) / 4f).coerceAtLeast(1f)
                                    val deltaCols = ((event.rawX - startX) * sign / cellPx).roundToInt()
                                    pendingCols = (startCols + deltaCols).coerceIn(1, 4)
                                } else {
                                    val rowPx = dp2px(resources, 80).toFloat().coerceAtLeast(1f)
                                    val deltaRows = ((event.rawY - startY) * sign / rowPx).roundToInt()
                                    pendingRows = (startRows + deltaRows).coerceIn(1, maxRows)
                                    wrapper.layoutParams?.let { lp ->
                                        lp.height = pendingRows * dp2px(resources, 80)
                                        wrapper.layoutParams = lp
                                    }
                                }
                            } catch (_: Throwable) {}
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            binding.homePager.isUserInputEnabled = true
                            try {
                                updateWidgetItem(item.widgetId, refresh = false) {
                                    it.copy(colSpan = pendingCols, rowSpan = pendingRows)
                                }
                                postRefreshAllPages()
                            } catch (_: Throwable) {}
                            true
                        }
                        else -> false
                    }
                }
            }.also { handle ->
                wrapper.addView(handle, FrameLayout.LayoutParams(handleSize, handleSize, gravity))
            }
        }

        createHandle(Gravity.CENTER_VERTICAL or Gravity.START, isHorizontal = true, sign = -1)
        createHandle(Gravity.CENTER_VERTICAL or Gravity.END, isHorizontal = true, sign = 1)
        createHandle(Gravity.TOP or Gravity.CENTER_HORIZONTAL, isHorizontal = false, sign = -1)
        createHandle(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, isHorizontal = false, sign = 1)
    }

    private fun updateWidgetItem(
        widgetId: Int,
        refresh: Boolean = true,
        transform: (HomeWidgetItem) -> HomeWidgetItem
    ) {
        val list = prefs.homeWidgets
        val idx = list.indexOfFirst { it.widgetId == widgetId }
        if (idx != -1) {
            list[idx] = transform(list[idx])
            prefs.homeWidgets = list
            if (refresh) viewModel.notifyWidgetsChanged()
        }
    }

    private inner class HomePagerAdapter : RecyclerView.Adapter<MainPageViewHolder>() {
        override fun getItemCount(): Int = prefs.homePageCount

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MainPageViewHolder {
            val pageBinding = PageHomeMainBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return MainPageViewHolder(pageBinding)
        }

        override fun onBindViewHolder(holder: MainPageViewHolder, position: Int) {
            pageBindings[position] = holder.page
            holder.bind(position)
        }
    }

    private inner class MainPageViewHolder(
        val page: PageHomeMainBinding
    ) : RecyclerView.ViewHolder(page.root) {
        fun bind(pageIndex: Int) {
            page.touchArea.setOnTouchListener(getHomeScreenGestureListener(requireContext()))
            renderPage(page, pageIndex)
        }
    }

    private fun homeAppClicked(location: Int) {
        if (prefs.getAppName(location).isEmpty()) showLongPressToast()
        else launchApp(prefs.getHomeAppModel(location))
    }

    private fun launchApp(appModel: AppModel) {
        viewModel.selectedApp(appModel, AppDrawerFlag.LaunchApp)
    }

    private fun showAppList(flag: AppDrawerFlag, showHiddenApps: Boolean = false, n: Int = 0) {
        viewModel.getAppList(showHiddenApps)
        lifecycleScope.launch {
            try {
                findNavController().navigate(
                    R.id.action_mainFragment_to_appListFragment,
                    bundleOf("flag" to flag.toString(), "n" to n)
                )
            } catch (e: Exception) {
                findNavController().navigate(
                    R.id.appListFragment,
                    bundleOf("flag" to flag.toString())
                )
                e.printStackTrace()
            }
        }
    }

    private fun openSwipeDownApp() {
        if (prefs.appSwipeDown.appPackage.isNotEmpty())
            launchApp(prefs.appSwipeDown)
        else openDialerApp(requireContext())
    }

    private fun openSwipeUpApp() {
        if (prefs.appSwipeUp.appPackage.isNotEmpty())
            launchApp(prefs.appSwipeUp)
        else showAppList(AppDrawerFlag.LaunchApp)
    }

    private fun openSwipeLeftApp() {
        if (prefs.appSwipeLeft.appPackage.isNotEmpty())
            launchApp(prefs.appSwipeLeft)
        else openCameraApp(requireContext())
    }

    private fun openSwipeRightApp() {
        if (prefs.appSwipeRight.appPackage.isNotEmpty())
            launchApp(prefs.appSwipeRight)
        else openDialerApp(requireContext())
    }

    private fun openDoubleTapApp() {
        if (prefs.appDoubleTap.appPackage.isNotEmpty())
            launchApp(prefs.appDoubleTap)
        else openCameraApp(requireContext())
    }

    @SuppressLint("NewApi")
    private fun handleOtherAction(action: Action) {
        when (action) {
            Action.ShowNotification -> expandNotificationDrawer(requireContext())
            Action.LockScreen -> lockPhone()
            Action.ShowAppList -> showAppList(AppDrawerFlag.LaunchApp)
            Action.OpenApp -> {}
            Action.OpenQuickSettings -> expandQuickSettings(requireContext())
            Action.Disabled -> {}
        }
    }

    private fun lockPhone() {
        requireActivity().runOnUiThread {
            try {
                deviceManager.lockNow()
            } catch (e: SecurityException) {
                showToastLong(requireContext(), "App does not have the permission to lock the device")
            } catch (e: Exception) {
                showToastLong(requireContext(), "Olauncher failed to lock device.\nPlease check your app settings.")
                prefs.lockModeOn = false
            }
        }
    }

    private fun showLongPressToast() = showToastShort(requireContext(), "Long press to select app")

    private fun textOnClick(view: View) = onClick(view)

    private fun textOnLongClick(view: View) = onLongClick(view)

    private fun getHomeScreenGestureListener(context: Context): View.OnTouchListener {
        return object : OnSwipeTouchListener(context) {
            override fun onSwipeUp() {
                super.onSwipeUp()
                if (isEditMode || resizingWidgetId != -1) return
                when (val action = prefs.swipeUpAction) {
                    Action.OpenApp -> openSwipeUpApp()
                    else -> handleOtherAction(action)
                }
            }

            override fun onSwipeDown() {
                super.onSwipeDown()
                if (isEditMode || resizingWidgetId != -1) return
                when (val action = prefs.swipeDownAction) {
                    Action.OpenApp -> openSwipeDownApp()
                    else -> handleOtherAction(action)
                }
            }

            override fun onLongClick() {
                super.onLongClick()
                requireActivity().runOnUiThread {
                    if (resizingWidgetId != -1) {
                        resizingWidgetId = -1
                        postRefreshAllPages()
                    } else {
                        setEditMode(!isEditMode)
                    }
                }
            }

            override fun onDoubleClick() {
                super.onDoubleClick()
                if (isEditMode || resizingWidgetId != -1) return
                when (val action = prefs.doubleTapAction) {
                    Action.OpenApp -> openDoubleTapApp()
                    else -> handleOtherAction(action)
                }
            }
        }
    }

    private fun getHomeAppsGestureListener(context: Context, view: View): View.OnTouchListener {
        return object : ViewSwipeTouchListener(context, view) {
            override fun onLongClick(view: View) {
                super.onLongClick(view)
                if (isEditMode || resizingWidgetId != -1) return
                textOnLongClick(view)
            }

            override fun onClick(view: View) {
                super.onClick(view)
                if (isEditMode || resizingWidgetId != -1) return
                textOnClick(view)
            }

            override fun onSwipeUp() {
                super.onSwipeUp()
                if (isEditMode || resizingWidgetId != -1) return
                when (val action = prefs.swipeUpAction) {
                    Action.OpenApp -> openSwipeUpApp()
                    else -> handleOtherAction(action)
                }
            }

            override fun onSwipeDown() {
                super.onSwipeDown()
                if (isEditMode || resizingWidgetId != -1) return
                when (val action = prefs.swipeDownAction) {
                    Action.OpenApp -> openSwipeDownApp()
                    else -> handleOtherAction(action)
                }
            }
        }
    }

    private fun updateAppCount(page: PageHomeMainBinding, pageIndex: Int, newAppsNum: Int) {
        val homeAppsLayout = page.homeAppsLayout
        val config = prefs.getPageConfig(pageIndex)
        val appViewsCount = (0 until homeAppsLayout.childCount).count {
            homeAppsLayout.getChildAt(it) is TextView
        }
        val diff = appViewsCount - newAppsNum

        if (diff in 1 until appViewsCount) {
            var toRemove = diff
            while (toRemove > 0 && homeAppsLayout.childCount > 0) {
                val last = homeAppsLayout.getChildAt(homeAppsLayout.childCount - 1)
                if (last is TextView) {
                    homeAppsLayout.removeViewAt(homeAppsLayout.childCount - 1)
                    toRemove--
                } else break
            }
        } else if (diff < 0) {
            val alignment = config.alignment.value()
            val baseIndex = pageIndex * Constants.MAX_HOME_APPS
            for (i in appViewsCount until newAppsNum) {
                val slotId = baseIndex + i
                val view = layoutInflater.inflate(R.layout.home_app_button, null) as TextView
                view.apply {
                    textSize = prefs.textSize.toFloat()
                    id = slotId
                    text = prefs.getHomeAppModel(slotId).appLabel
                    setOnTouchListener(getHomeAppsGestureListener(context, this))
                    if (!config.extendArea) {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    gravity = alignment
                }
                homeAppsLayout.addView(view)
            }
        }
    }
}
