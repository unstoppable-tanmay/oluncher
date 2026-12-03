package app.olaunchercf.ui

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.viewpager2.widget.ViewPager2
import kotlin.math.abs

/**
 * Prevents ViewPager2 from stealing vertical swipe gestures (swipe up/down)
 * by requiring a clear horizontal angle and larger horizontal slop before paging.
 */
class DirectionalViewPagerHost @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var gestureLocked = false

    private val viewPager: ViewPager2?
        get() = if (childCount > 0) getChildAt(0) as? ViewPager2 else null

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val pager = viewPager ?: return super.onInterceptTouchEvent(ev)

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = ev.x
                startY = ev.y
                gestureLocked = false
                pager.isUserInputEnabled = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!gestureLocked) {
                    val dx = abs(ev.x - startX)
                    val dy = abs(ev.y - startY)
                    if (dy > touchSlop && dy > dx * 0.8f) {
                        pager.isUserInputEnabled = false
                        gestureLocked = true
                    } else if (dx > touchSlop * 2.2f && dx > dy * 1.5f) {
                        pager.isUserInputEnabled = true
                        gestureLocked = true
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pager.isUserInputEnabled = true
                gestureLocked = false
            }
        }
        return super.onInterceptTouchEvent(ev)
    }
}
