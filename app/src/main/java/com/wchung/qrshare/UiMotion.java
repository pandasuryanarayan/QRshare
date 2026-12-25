package com.wchung.qrshare;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.os.Build;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;

/** Lightweight ViewPropertyAnimator helpers for smooth, interruption-safe transitions. */
final class UiMotion {

    private static final Interpolator FAST_OUT_SLOW_IN =
            new PathInterpolator(0.4f, 0f, 0.2f, 1f);
    private static final DecelerateInterpolator DECELERATE = new DecelerateInterpolator();
    private static final OvershootInterpolator OVERSHOOT_SOFT = new OvershootInterpolator(0.75f);

    private UiMotion() {
    }

    static void popIn(View view) {
        if (view == null) {
            return;
        }
        view.animate().cancel();
        view.setTag(Boolean.TRUE);
        boolean wasHidden = view.getVisibility() != View.VISIBLE || view.getAlpha() < 0.1f;
        view.setVisibility(View.VISIBLE);
        if (wasHidden) {
            view.setAlpha(0f);
            view.setScaleX(0.92f);
            view.setScaleY(0.92f);
            view.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(220L)
                    .setInterpolator(OVERSHOOT_SOFT)
                    .start();
        } else {
            view.setAlpha(0.76f);
            view.setScaleX(0.985f);
            view.setScaleY(0.985f);
            view.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(140L)
                    .setInterpolator(DECELERATE)
                    .start();
        }
    }

    static void showPill(View view) {
        if (view == null) {
            return;
        }
        if (view.getVisibility() == View.VISIBLE && view.getAlpha() >= 0.99f) {
            return;
        }
        view.animate().cancel();
        view.setTag(Boolean.TRUE);
        if (view.getVisibility() != View.VISIBLE) {
            view.setAlpha(0f);
            view.setScaleX(0.92f);
            view.setScaleY(0.92f);
            view.setVisibility(View.VISIBLE);
        }
        view.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(180L)
                .setInterpolator(FAST_OUT_SLOW_IN)
                .start();
    }

    static void hidePill(View view) {
        if (view == null || view.getVisibility() != View.VISIBLE) {
            return;
        }
        view.animate().cancel();
        view.setTag(Boolean.FALSE);
        view.animate()
                .alpha(0f)
                .scaleX(0.92f)
                .scaleY(0.92f)
                .setDuration(140L)
                .setInterpolator(FAST_OUT_SLOW_IN)
                .withEndAction(() -> {
                    if (Boolean.FALSE.equals(view.getTag())) {
                        view.setVisibility(View.GONE);
                        view.setAlpha(1f);
                        view.setScaleX(1f);
                        view.setScaleY(1f);
                        view.setTranslationY(0f);
                    }
                })
                .start();
    }

    static void fadeInUp(View view, long delayMs, float distanceDp) {
        if (view == null) {
            return;
        }
        float px = view.getResources().getDisplayMetrics().density * distanceDp;
        view.animate().cancel();
        view.setTag(Boolean.TRUE);
        view.setAlpha(0f);
        view.setTranslationY(px);
        view.setVisibility(View.VISIBLE);
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(delayMs)
                .setDuration(240L)
                .setInterpolator(FAST_OUT_SLOW_IN)
                .start();
    }

    static void tapPulse(View view) {
        if (view == null) {
            return;
        }
        view.animate().cancel();
        view.animate()
                .scaleX(0.95f)
                .scaleY(0.95f)
                .setDuration(70L)
                .setInterpolator(DECELERATE)
                .withEndAction(() -> view.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(150L)
                        .setInterpolator(OVERSHOOT_SOFT)
                        .start())
                .start();
    }

    static void shake(View view) {
        if (view == null) {
            return;
        }
        float d = view.getResources().getDisplayMetrics().density;
        ObjectAnimator.ofFloat(view, View.TRANSLATION_X,
                        0f, -6f * d, 6f * d, -4f * d, 4f * d, -2f * d, 0f)
                .setDuration(280L)
                .start();
    }

    static void configureCloseTransition(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE,
                    R.anim.fade_hold_in, R.anim.slide_down_fade_out);
        }
    }

    static void applyOpenTransition(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN,
                    R.anim.slide_up_fade_in, R.anim.fade_hold_out);
        } else {
            applyLegacyTransition(activity, R.anim.slide_up_fade_in, R.anim.fade_hold_out);
        }
    }

    static void applyFinishTransition(Activity activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            applyLegacyTransition(activity, R.anim.fade_hold_in, R.anim.slide_down_fade_out);
        }
    }

    @SuppressWarnings("deprecation")
    private static void applyLegacyTransition(Activity activity, int enterAnim, int exitAnim) {
        activity.overridePendingTransition(enterAnim, exitAnim);
    }
}
