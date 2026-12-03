package app.olaunchercf.ui

import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Bundle
import android.os.Vibrator
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.core.view.children
import androidx.core.view.size
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.RecyclerView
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
import app.olaunchercf.databinding.PageHomeWidgetsBinding
import app.olaunchercf.helper.*
import app.olaunchercf.listener.OnSwipeTouchListener
import app.olaunchercf.listener.ViewSwipeTouchListener
import kotlinx.coroutines.launch


class HomeFragment : Fragment(), View.OnClickListener, View.OnLongClickListener {

    private lateinit var prefs: Prefs
    private lateinit var viewModel: MainViewModel
    private lateinit var deviceManager: DevicePolicyManager
    private lateinit var vibrator: Vibrator
    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var appWidgetHost: AppWidgetHost

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private var mainPageBinding: PageHomeMainBinding? = null
    private val widgetPageBindings = mutableMapOf<Int, PageHomeWidgetsBinding>()
    private lateinit var pagerAdapter: HomePagerAdapter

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
        appWidgetHost = AppWidgetHost(requireContext(), Constants.APPWIDGET_HOST_ID)

        setupPager()
        initObservers()
        binding.setDefaultLauncher.setOnClickListener(this)
    }

    private fun setupPager() {
        pagerAdapter = HomePagerAdapter()
        binding.homePager.adapter = pagerAdapter
        binding.homePager.offscreenPageLimit = 1
        binding.homePager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updatePageIndicator(position)
            }
        })
        updatePageIndicator(binding.homePager.currentItem)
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

        mainPageBinding?.let {
            it.clock.textSize = prefs.textSize * 2.5f
            it.date.textSize = prefs.textSize.toFloat()
        }

        try {
            appWidgetHost.startListening()
        } catch (_: Exception) {}
        refreshAllWidgets()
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
        mainPageBinding = null
        widgetPageBindings.clear()
        _binding = null
        super.onDestroyView()
    }

    override fun onClick(view: View) {
        when (view.id) {
            R.id.clock -> {
                when (val action = prefs.clickClockAction) {
                    Action.OpenApp -> openClickClockApp()
                    else -> handleOtherAction(action)
                }
            }
            R.id.date -> {
                when (val action = prefs.clickDateAction) {
                    Action.OpenApp -> openClickDateApp()
                    else -> handleOtherAction(action)
                }
            }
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
            clockAlignment.observe(viewLifecycleOwner) { gravity ->
                mainPageBinding?.dateTimeLayout?.gravity = gravity.value()
            }
            homeAppsAlignment.observe(viewLifecycleOwner) { (gravity, onBottom) ->
                mainPageBinding?.let { page ->
                    val verticalAlignment = if (onBottom) Gravity.BOTTOM else Gravity.CENTER_VERTICAL
                    page.homeAppsLayout.gravity = gravity.value() or verticalAlignment
                    page.homeAppsLayout.children.forEach { v ->
                        (v as TextView).gravity = gravity.value()
                    }
                }
            }
            homeAppsCount.observe(viewLifecycleOwner) {
                updateAppCount(it)
            }
            showTime.observe(viewLifecycleOwner) {
                mainPageBinding?.clock?.visibility = if (it) View.VISIBLE else View.GONE
            }
            showDate.observe(viewLifecycleOwner) {
                mainPageBinding?.date?.visibility = if (it) View.VISIBLE else View.GONE
            }
            homeWidgetsVersion.observe(viewLifecycleOwner) {
                pagerAdapter.notifyDataSetChanged()
                updatePageIndicator(binding.homePager.currentItem)
                refreshAllWidgets()
            }
        }
    }

    private fun refreshAllWidgets() {
        mainPageBinding?.let { page ->
            renderWidgetGrid(page.topWidgetGrid, pageIndex = 0, hideWhenEmpty = true)
        }
        widgetPageBindings.forEach { (pageIdx, pageBinding) ->
            renderWidgetGrid(pageBinding.pageWidgetGrid, pageIndex = pageIdx, hideWhenEmpty = false)
        }
    }

    private fun renderWidgetGrid(container: LinearLayout, pageIndex: Int, hideWhenEmpty: Boolean) {
        container.removeAllViews()
        val allWidgets = prefs.homeWidgets
        val pageWidgets = allWidgets.filter { it.page == pageIndex }

        if (pageWidgets.isEmpty()) {
            container.visibility = if (hideWhenEmpty) View.GONE else View.VISIBLE
            return
        }
        container.visibility = View.VISIBLE

        val gapPx = dp2px(resources, 8)
        var i = 0
        while (i < pageWidgets.size) {
            val current = pageWidgets[i]
            val next = pageWidgets.getOrNull(i + 1)

            if (current.spanWidth == 1 && next != null && next.spanWidth == 1) {
                val row = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = gapPx }
                }
                val leftView = buildWidgetView(current, isHalfWidth = true)
                val rightView = buildWidgetView(next, isHalfWidth = true)
                if (leftView != null) {
                    row.addView(leftView, LinearLayout.LayoutParams(0, dp2px(resources, current.heightDp), 1f).apply {
                        marginEnd = gapPx / 2
                    })
                }
                if (rightView != null) {
                    row.addView(rightView, LinearLayout.LayoutParams(0, dp2px(resources, next.heightDp), 1f).apply {
                        marginStart = gapPx / 2
                    })
                }
                container.addView(row)
                i += 2
            } else {
                val widgetView = buildWidgetView(current, isHalfWidth = false)
                if (widgetView != null) {
                    container.addView(widgetView, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp2px(resources, current.heightDp)
                    ).apply { bottomMargin = gapPx })
                }
                i += 1
            }
        }
    }

    private fun buildWidgetView(item: HomeWidgetItem, isHalfWidth: Boolean): View? {
        val info = appWidgetManager.getAppWidgetInfo(item.widgetId)
        if (info == null) {
            val updated = prefs.homeWidgets.filterNot { it.widgetId == item.widgetId }.toMutableList()
            prefs.homeWidgets = updated
            return null
        }

        val hostView = appWidgetHost.createView(requireContext(), item.widgetId, info)
        hostView.setAppWidget(item.widgetId, info)

        val screenWidthDp = (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt() - 40
        val widthDp = if (isHalfWidth) (screenWidthDp / 2) else screenWidthDp
        hostView.updateAppWidgetSize(null, widthDp, item.heightDp, widthDp, item.heightDp)

        val wrapper = FrameLayout(requireContext())
        wrapper.addView(hostView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        val onLongPress = View.OnLongClickListener {
            showWidgetOptionsDialog(item)
            true
        }
        wrapper.setOnLongClickListener(onLongPress)
        hostView.setOnLongClickListener(onLongPress)
        return wrapper
    }

    private fun showWidgetOptionsDialog(item: HomeWidgetItem) {
        val widthLabel = if (item.spanWidth == 1) "Switch to Full Width" else "Switch to Half Width (2 per row)"
        val options = arrayOf(
            widthLabel,
            "Height: Compact (100dp)",
            "Height: Medium (150dp)",
            "Height: Large (220dp)",
            "Height: Tall (300dp)",
            "Move to Page ${if (item.page == 0) 2 else 1}",
            "Remove Widget"
        )
        AlertDialog.Builder(requireContext())
            .setTitle("Widget Options")
            .setItems(options) { _, which ->
                val list = prefs.homeWidgets
                val idx = list.indexOfFirst { it.widgetId == item.widgetId }
                if (idx == -1) return@setItems
                when (which) {
                    0 -> list[idx] = item.copy(spanWidth = if (item.spanWidth == 1) 2 else 1)
                    1 -> list[idx] = item.copy(heightDp = 100)
                    2 -> list[idx] = item.copy(heightDp = 150)
                    3 -> list[idx] = item.copy(heightDp = 220)
                    4 -> list[idx] = item.copy(heightDp = 300)
                    5 -> {
                        val targetPage = if (item.page == 0) 1 else 0
                        list[idx] = item.copy(page = targetPage)
                        if (targetPage + 1 > prefs.homePageCount) prefs.homePageCount = targetPage + 1
                    }
                    6 -> {
                        list.removeAt(idx)
                        appWidgetHost.deleteAppWidgetId(item.widgetId)
                    }
                }
                prefs.homeWidgets = list
                viewModel.notifyWidgetsChanged()
            }
            .show()
    }

    private inner class HomePagerAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount(): Int = prefs.homePageCount

        override fun getItemViewType(position: Int): Int = if (position == 0) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == 0) {
                val pageBinding = PageHomeMainBinding.inflate(inflater, parent, false)
                mainPageBinding = pageBinding
                MainPageViewHolder(pageBinding)
            } else {
                val pageBinding = PageHomeWidgetsBinding.inflate(inflater, parent, false)
                WidgetPageViewHolder(pageBinding)
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            if (holder is MainPageViewHolder) {
                holder.bind()
            } else if (holder is WidgetPageViewHolder) {
                widgetPageBindings[position] = holder.pageBinding
                holder.bind(position)
            }
        }
    }

    private inner class MainPageViewHolder(
        private val page: PageHomeMainBinding
    ) : RecyclerView.ViewHolder(page.root) {
        fun bind() {
            page.touchArea.setOnTouchListener(getHomeScreenGestureListener(requireContext()))
            page.clock.setOnClickListener(this@HomeFragment)
            page.date.setOnClickListener(this@HomeFragment)
            page.clock.textSize = prefs.textSize * 2.5f
            page.date.textSize = prefs.textSize.toFloat()
            page.clock.visibility = if (viewModel.showTime.value == true) View.VISIBLE else View.GONE
            page.date.visibility = if (viewModel.showDate.value == true) View.VISIBLE else View.GONE
            page.dateTimeLayout.gravity = (viewModel.clockAlignment.value ?: prefs.clockAlignment).value()

            val (gravity, onBottom) = viewModel.homeAppsAlignment.value ?: Pair(prefs.homeAlignment, prefs.homeAlignmentBottom)
            val verticalAlignment = if (onBottom) Gravity.BOTTOM else Gravity.CENTER_VERTICAL
            page.homeAppsLayout.gravity = gravity.value() or verticalAlignment

            page.homeAppsLayout.removeAllViews()
            updateAppCount(viewModel.homeAppsCount.value ?: prefs.homeAppsNum)
            renderWidgetGrid(page.topWidgetGrid, pageIndex = 0, hideWhenEmpty = true)
        }
    }

    private inner class WidgetPageViewHolder(
        val pageBinding: PageHomeWidgetsBinding
    ) : RecyclerView.ViewHolder(pageBinding.root) {
        fun bind(pageIndex: Int) {
            pageBinding.widgetPageRoot.setOnTouchListener(getHomeScreenGestureListener(requireContext()))
            pageBinding.addWidgetButton.setOnClickListener {
                WidgetPickerDialogFragment.newInstance(pageIndex)
                    .show(parentFragmentManager, "widget_picker")
            }
            renderWidgetGrid(pageBinding.pageWidgetGrid, pageIndex = pageIndex, hideWhenEmpty = false)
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

    private fun openSwipeRightApp() {
        if (prefs.appSwipeRight.appPackage.isNotEmpty())
            launchApp(prefs.appSwipeRight)
        else openDialerApp(requireContext())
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

    private fun openClickClockApp() {
        if (prefs.appClickClock.appPackage.isNotEmpty())
            launchApp(prefs.appClickClock)
        else openAlarmApp(requireContext())
    }

    private fun openClickDateApp() {
        if (prefs.appClickDate.appPackage.isNotEmpty())
            launchApp(prefs.appClickDate)
        else openCalendar(requireContext())
    }

    private fun openSwipeLeftApp() {
        if (prefs.appSwipeLeft.appPackage.isNotEmpty())
            launchApp(prefs.appSwipeLeft)
        else openCameraApp(requireContext())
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
                when (val action = prefs.swipeUpAction) {
                    Action.OpenApp -> openSwipeUpApp()
                    else -> handleOtherAction(action)
                }
            }

            override fun onSwipeDown() {
                super.onSwipeDown()
                when (val action = prefs.swipeDownAction) {
                    Action.OpenApp -> openSwipeDownApp()
                    else -> handleOtherAction(action)
                }
            }

            override fun onLongClick() {
                super.onLongClick()
                try {
                    findNavController().navigate(R.id.action_mainFragment_to_settingsFragment)
                } catch (_: Exception) {}
            }

            override fun onDoubleClick() {
                super.onDoubleClick()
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
                textOnLongClick(view)
            }

            override fun onClick(view: View) {
                super.onClick(view)
                textOnClick(view)
            }

            override fun onSwipeUp() {
                super.onSwipeUp()
                when (val action = prefs.swipeUpAction) {
                    Action.OpenApp -> openSwipeUpApp()
                    else -> handleOtherAction(action)
                }
            }

            override fun onSwipeDown() {
                super.onSwipeDown()
                when (val action = prefs.swipeDownAction) {
                    Action.OpenApp -> openSwipeDownApp()
                    else -> handleOtherAction(action)
                }
            }
        }
    }

    private fun updateAppCount(newAppsNum: Int) {
        val homeAppsLayout = mainPageBinding?.homeAppsLayout ?: return
        val oldAppsNum = homeAppsLayout.size
        val diff = oldAppsNum - newAppsNum

        if (diff in 1 until oldAppsNum) {
            while (homeAppsLayout.size > newAppsNum) {
                homeAppsLayout.removeViewAt(homeAppsLayout.size - 1)
            }
        } else if (diff < 0) {
            val alignment = prefs.homeAlignment.value()
            for (i in oldAppsNum until newAppsNum) {
                val view = layoutInflater.inflate(R.layout.home_app_button, null) as TextView
                view.apply {
                    textSize = prefs.textSize.toFloat()
                    id = i
                    text = prefs.getHomeAppModel(i).appLabel
                    setOnTouchListener(getHomeAppsGestureListener(context, this))
                    if (!prefs.extendHomeAppsArea) {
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
