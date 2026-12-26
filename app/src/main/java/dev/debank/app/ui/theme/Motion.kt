package dev.debank.app.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf

/** Motion tokens: short, transform/alpha only. */
object Motion {
    /** Press, reveal/mask crossfade. */
    const val Fast = 120

    /** Tab/content fade, banners. */
    const val Short = 160

    /** Step slide, pushed flow. */
    const val Medium = 220

    const val FastMs = Fast
    const val ShortMs = Short
    const val MediumMs = Medium

    /** Emphasized decelerate for enter transitions. */
    val enterEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** Fast accelerate for exit transitions. */
    val exitEasing: Easing = CubicBezierEasing(0.4f, 0f, 1f, 1f)
}

const val MotionFastMs = Motion.Fast
const val MotionShortMs = Motion.Short
const val MotionMediumMs = Motion.Medium

/** Lowercase aliases matching the token names in design guidelines */
const val motionFast = Motion.Fast
const val motionShort = Motion.Short
const val motionMedium = Motion.Medium

val MotionEnterEasing: Easing = Motion.enterEasing
val MotionExitEasing: Easing = Motion.exitEasing

/**
 * Reduced-motion flag. Provide `true` from the root when the system animator
 * scale is 0 or the app preference is "уменьшенные".
 */
val LocalReduceMotion = compositionLocalOf { false }

/** Pure duration resolver, useful when a boolean is already hoisted. */
fun motionDuration(baseMs: Int, reduceMotion: Boolean): Int =
    if (reduceMotion) 0 else baseMs

/**
 * Returns 0 ms when reduced motion is active, otherwise [baseMs].
 * Use with `tween(motionDuration(Motion.Short))` or `animate*AsState`.
 */
@Composable
@ReadOnlyComposable
fun motionDuration(baseMs: Int): Int =
    if (LocalReduceMotion.current) 0 else baseMs

/** [TweenSpec] whose duration/delay collapse to 0 when reduced motion is active. */
@Composable
@ReadOnlyComposable
fun <T> motionTween(
    durationMs: Int = Motion.Short,
    delayMs: Int = 0,
    easing: Easing = Motion.enterEasing,
): TweenSpec<T> {
    val reduce = LocalReduceMotion.current
    return tween(
        durationMillis = motionDuration(durationMs, reduce),
        delayMillis = if (reduce) 0 else delayMs,
        easing = easing,
    )
}
