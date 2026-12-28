/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.wm.shell.transition;

import static android.app.ActivityOptions.ANIM_CLIP_REVEAL;
import static android.app.ActivityOptions.ANIM_DEFAULT;
import static android.app.ActivityOptions.ANIM_FROM_STYLE;
import static android.app.ActivityOptions.ANIM_NONE;
import static android.app.ActivityOptions.ANIM_REMOTE_ANIMATION;
import static android.app.ActivityOptions.ANIM_SCALE_UP;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_HOME;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.view.WindowManager.KEYGUARD_VISIBILITY_TRANSIT_FLAGS;
import static android.view.WindowManager.TRANSIT_CLOSE;
import static android.view.WindowManager.TRANSIT_FLAG_APP_CRASHED;
import static android.view.WindowManager.TRANSIT_FLAG_DISPLAY_LEVEL_TRANSITION;
import static android.view.WindowManager.TRANSIT_FLAG_INVISIBLE;
import static android.view.WindowManager.TRANSIT_FLAG_IS_RECENTS;
import static android.view.WindowManager.TRANSIT_FLAG_KEYGUARD_LOCKED;
import static android.view.WindowManager.TRANSIT_FLAG_OPEN_BEHIND;
import static android.view.WindowManager.TRANSIT_OPEN;
import static android.view.WindowManager.TRANSIT_TO_BACK;
import static android.view.WindowManager.TRANSIT_TO_FRONT;

import android.annotation.Nullable;
import android.app.ActivityManager.RunningTaskInfo;
import android.content.ComponentName;
import android.window.RemoteTransition;
import android.window.TransitionInfo;

import com.android.wm.shell.shared.TransitionUtil;

import java.util.function.Predicate;

/** Identifies a normal fullscreen app <-> Home exchange, not a Recents gesture. */
final class RrHomeTransition {
    final TransitionInfo.Change home;
    final TransitionInfo.Change app;
    final boolean opening;

    private RrHomeTransition(TransitionInfo.Change home, TransitionInfo.Change app,
            boolean opening) {
        this.home = home;
        this.app = app;
        this.opening = opening;
    }

    static boolean hasHomeParticipant(TransitionInfo info) {
        for (TransitionInfo.Change change : info.getChanges()) {
            RunningTaskInfo task = change.getTaskInfo();
            if (task != null && task.getActivityType() == ACTIVITY_TYPE_HOME) return true;
        }
        return false;
    }

    @Nullable
    static RrHomeTransition find(TransitionInfo info) {
        return find(info, change -> isOrdinaryOption(change.getAnimationOptions()));
    }

    @Nullable
    static RrHomeTransition find(TransitionInfo info,
            Predicate<TransitionInfo.Change> acceptsWindowOptions) {
        final int type = info.getType();
        if (type != TRANSIT_OPEN && type != TRANSIT_CLOSE && type != TRANSIT_TO_FRONT
                && type != TRANSIT_TO_BACK) return null;
        if (info.getRootCount() != 1 || (info.getFlags() & (KEYGUARD_VISIBILITY_TRANSIT_FLAGS
                | TRANSIT_FLAG_KEYGUARD_LOCKED | TRANSIT_FLAG_IS_RECENTS
                | TRANSIT_FLAG_OPEN_BEHIND | TRANSIT_FLAG_INVISIBLE
                | TRANSIT_FLAG_APP_CRASHED | TRANSIT_FLAG_DISPLAY_LEVEL_TRANSITION)) != 0
                || info.isKeyguardGoingAway()) return null;

        TransitionInfo.Change home = null;
        TransitionInfo.Change app = null;
        for (TransitionInfo.Change change : info.getChanges()) {
            // A nested activity can own predictive back even when the tasks look ordinary.
            if (change.hasFlags(TransitionInfo.FLAG_BACK_GESTURE_ANIMATED)) return null;
            // Wallpaper is allowed, but do not capture or animate system surfaces.
            if (change.hasFlags(TransitionInfo.FLAG_IS_DISPLAY
                    | TransitionInfo.FLAG_IS_TASK_DISPLAY_AREA)) return null;
            if (change.hasFlags(TransitionInfo.FLAGS_IS_NON_APP_WINDOW)) continue;
            if (!TransitionInfo.isIndependent(change, info)) continue;
            final RunningTaskInfo task = change.getTaskInfo();
            if (task == null || task.getWindowingMode() != WINDOWING_MODE_FULLSCREEN
                    || !RrTransitionGeometry.canAnimate(info, change)
                    || change.hasFlags(TransitionInfo.FLAG_IN_TASK_WITH_EMBEDDED_ACTIVITY
                            | TransitionInfo.FLAG_IS_VOICE_INTERACTION
                            | TransitionInfo.FLAG_STARTING_WINDOW_TRANSFER_RECIPIENT
                            | TransitionInfo.FLAG_NO_ANIMATION
                            | TransitionInfo.FLAG_TASK_LAUNCHING_BEHIND
                            | TransitionInfo.FLAG_ALWAYS_ON_TOP)
                    || !TransitionUtil.isOpenOrCloseMode(change.getMode())
                    || !acceptsWindowOptions.test(change)) return null;

            if (task.getActivityType() == ACTIVITY_TYPE_HOME) {
                // The launcher may be translucent because its wallpaper is separate.
                if (home != null) return null;
                home = change;
            } else if (task.getActivityType() == ACTIVITY_TYPE_STANDARD) {
                if (app != null || change.hasFlags(TransitionInfo.FLAG_TRANSLUCENT)
                        || (TransitionUtil.isClosingType(change.getMode())
                                && change.isAllowEnterPip())) return null;
                app = change;
            } else {
                return null;
            }
        }

        if (home == null || app == null
                || home.getEndDisplayId() != app.getEndDisplayId()) return null;
        final boolean opening = TransitionUtil.isOpeningType(app.getMode());
        if (opening == TransitionUtil.isOpeningType(home.getMode())) return null;
        // TO_FRONT can mean returning to the launcher; use the APP's direction, never the
        // overall transit type, to select the independent appear/disappear preference.
        return new RrHomeTransition(home, app, opening);
    }

    private static boolean isOrdinaryOption(@Nullable TransitionInfo.AnimationOptions options) {
        if (options == null) return true;
        final int type = options.getType();
        // Explicit app-owned custom/scene/thumbnail transitions are not launcher animations.
        return (type == ANIM_NONE || type == ANIM_DEFAULT || type == ANIM_FROM_STYLE
                || type == ANIM_SCALE_UP || type == ANIM_CLIP_REVEAL
                || type == ANIM_REMOTE_ANIMATION)
                && options.getCustomActivityTransition(true) == null
                && options.getCustomActivityTransition(false) == null;
    }

    boolean isLauncherRemote(RemoteTransition remote, boolean explicitlyRequested) {
        if (!(opening ? "QuickstepLaunch" : "QuickstepLaunchHome")
                .equals(remote.getDebugName())) return false;
        if (remote.getAppThread() != null) return true;

        // Shell can receive Quickstep without an app thread. Never rely on the debug
        // name alone. Only accept the launcher's normal dispatch path after find()
        // validated both fullscreen tasks, their options and the gesture exclusions.
        // Icon launches request a remote directly. Normal returns match the Home filter.
        if (opening != explicitlyRequested) return false;
        final RunningTaskInfo task = home.getTaskInfo();
        if (task == null) return false;
        final ComponentName launcher = task.topActivity != null
                ? task.topActivity : task.baseActivity;
        return launcher != null && "com.android.launcher3".equals(launcher.getPackageName());
    }
}
