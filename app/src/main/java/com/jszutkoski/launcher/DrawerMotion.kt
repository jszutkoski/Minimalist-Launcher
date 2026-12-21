package com.jszutkoski.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.View
import android.view.animation.PathInterpolator
import kotlin.math.abs

/** Home and the app list trading places: following the finger, or on their own from there. */
class DrawerMotion(private val root: SwipeLayout, private val home: View, private val drawer: AppDrawerView) {
    /** 0 shows home, 1 shows the app list. */
    var progress = 0f
        private set
    private var animator: ValueAnimator? = null
    private val emphasized = PathInterpolator(0.2f, 0f, 0f, 1f)

    /** Part way, under the finger. */
    fun drag(value: Float) {
        animator?.cancel()
        set(value)
    }

    fun open(keyboard: Boolean) {
        if (keyboard) drawer.showKeyboard()
        settle(1f)
    }

    fun close(animate: Boolean) {
        drawer.hideKeyboard()
        if (animate) {
            settle(0f) { drawer.reset() }
        } else {
            animator?.cancel()
            set(0f)
            drawer.reset()
        }
    }

    /** The two cross-fade with a short slide. */
    private fun set(value: Float) {
        progress = value
        val shift = root.context.dp(48f)
        home.alpha = (1f - value * 1.6f).coerceIn(0f, 1f)
        home.translationY = -value * shift
        drawer.alpha = value
        drawer.translationY = (1f - value) * shift * 2f
        drawer.visibility = if (value > 0f) View.VISIBLE else View.INVISIBLE
        root.gesturesEnabled = value == 0f
    }

    /** The rest of the way to [target], from wherever it is. */
    fun settle(target: Float, onEnd: (() -> Unit)? = null) {
        animator?.cancel()
        val distance = abs(target - progress)
        if (distance == 0f) {
            onEnd?.invoke()
            return
        }
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = (140 + 200 * distance).toLong()
            interpolator = emphasized
            addUpdateListener { set(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) onEnd?.invoke()
                }
            })
            start()
        }
    }
}
