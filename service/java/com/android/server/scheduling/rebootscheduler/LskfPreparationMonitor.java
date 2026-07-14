/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.server.scheduling.rebootscheduler;

import android.annotation.IntDef;
import android.annotation.RequiresApi;
import android.annotation.RequiresFlag;
import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.RecoverySystem;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.ArraySet;
import android.util.Log;

import com.android.scheduling.flags.Flags;

import java.io.IOException;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Monitors the preparation of Lock Screen Knowledge Factor (LSKF) for unattended reboots.
 *
 * <p>Ensures that the LSKF is properly captured for the necessary users in preparation for a
 * seamless Resume on Reboot (Unattended Reboot).
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public class LskfPreparationMonitor {
    private static final String TAG = "RebootScheduler";

    @IntDef({
        USER_EVENT_SWITCHED,
        USER_EVENT_UNLOCKED_SCREEN,
    })
    @Retention(RetentionPolicy.SOURCE)
    private @interface UserEvent {}

    private static final int USER_EVENT_SWITCHED = 1;
    private static final int USER_EVENT_UNLOCKED_SCREEN = 2;

    private final Context mContext;

    private final AtomicBoolean mPreparationLaunched = new AtomicBoolean(false);
    private final AtomicBoolean mPreparationPerformed = new AtomicBoolean(false);

    private final ArraySet<Integer> mUsersWithCapturedLskf = new ArraySet<>();

    private final BroadcastReceiver mUserSwitchedReceiver =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (Intent.ACTION_USER_SWITCHED.equals(intent.getAction())) {
                        handleUserEvent(USER_EVENT_SWITCHED);
                    }
                }
            };

    private final BroadcastReceiver mUserPresentReceiver =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (Intent.ACTION_USER_PRESENT.equals(intent.getAction())) {
                        handleUserEvent(USER_EVENT_UNLOCKED_SCREEN);
                    }
                }
            };

    private final AtomicBoolean mUserSwitchReceiverRegistered = new AtomicBoolean(false);

    public LskfPreparationMonitor(Context context) {
        mContext = context;
    }

    /** Initiates the LSKF preparation process if it hasn't been launched yet. */
    public void launchPreparationIfNeeded() {
        if (mPreparationLaunched.getAndSet(true)) {
            Log.d(TAG, "Resume on reboot preparation has beend already triggered");
            return;
        }

        if (!prepareForUnattendedReboot()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerUserSwitchedReceiver();
            }
        }
        registerUserPresentReceiver();
    }

    public boolean isResumeOnRebootNecessary() {
        int currentUserId = getCurrentUserId();
        int systemUserId = getSystemUserId();

        if (!UserManager.isHeadlessSystemUserMode()) {
            if (currentUserId != systemUserId) {
                return isDeviceSecure(systemUserId) || isDeviceSecure(currentUserId);
            } else {
                return isDeviceSecure(systemUserId);
            }
        }
        return isDeviceSecure(currentUserId);
    }

    /**
     * Checks if the LSKF has been successfully captured for the necessary users.
     *
     * @return {@code true} if LSKF is successfully prepared for Resume on Reboot, {@code false}
     *     otherwise.
     */
    public boolean isLsfkPrepared() {
        int currentUserId = getCurrentUserId();
        int systemUserId = getSystemUserId();

        if (!UserManager.isHeadlessSystemUserMode()) {
            if (currentUserId != systemUserId) {
                return isLskfPreparedOrNotNeeded(systemUserId)
                        && isLskfPreparedOrNotNeeded(currentUserId);
            } else {
                return isLskfPreparedOrNotNeeded(systemUserId);
            }
        }
        return isLskfPreparedOrNotNeeded(currentUserId);
    }

    private boolean prepareForUnattendedReboot() {
        if (mPreparationPerformed.get()) {
            Log.d(TAG, "Resume on reboot preparation was already performed");
            return true;
        }

        Context currentUserContext = createContextForCurrentUser();
        if (!isDeviceSecure(currentUserContext)) {
            Log.i(
                    TAG,
                    "Current user does not have a secure keyguard. Skipping unattended reboot"
                            + " preparation");
            return false;
        }

        try {
            RecoverySystem.prepareForUnattendedUpdate(currentUserContext, "", null);
            mPreparationPerformed.set(true);
            Log.i(TAG, "Successfully requested resume on reboot preparation");
            return true;
        } catch (IOException e) {
            Log.e(TAG, "Failed to prepare for resume on reboot", e);
            return false;
        }
    }

    private boolean isLskfPreparedOrNotNeeded(int usedId) {
        return !isDeviceSecure(usedId) || mUsersWithCapturedLskf.contains(usedId);
    }

    private void handleUserEvent(@UserEvent int event) {
        if (!mPreparationPerformed.get()) {
            if (prepareForUnattendedReboot()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    unregisterUserSwitchedReceiver();
                }
            }
            return;
        }

        if (event == USER_EVENT_SWITCHED) {
            return;
        }

        Context currentUserContext = createContextForCurrentUser();
        int currentUserId = currentUserContext.getUser().getIdentifier();

        if (mUsersWithCapturedLskf.contains(currentUserId)) {
            Log.d(TAG, "LSFK for current user was already captured");
            return;
        }

        if (!isDeviceSecure(currentUserContext)) {
            Log.d(TAG, "Current user doesn't have a secure keyguard");
            return;
        }

        mUsersWithCapturedLskf.add(currentUserId);
        Log.i(TAG, "LSKF successfully captured for user: " + currentUserId);
    }

    private boolean isDeviceSecure(int userId) {
        Context context = mContext.createContextAsUser(UserHandle.of(userId), 0);
        return isDeviceSecure(context);
    }

    private boolean isDeviceSecure(Context context) {
        KeyguardManager keyguardManager = context.getSystemService(KeyguardManager.class);
        return keyguardManager != null && keyguardManager.isDeviceSecure();
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private void registerUserSwitchedReceiver() {
        if (mUserSwitchReceiverRegistered.getAndSet(true)) {
            return;
        }

        IntentFilter filter = new IntentFilter(Intent.ACTION_USER_SWITCHED);
        mContext.registerReceiverForAllUsers(mUserSwitchedReceiver, filter, null, null);
    }

    private void registerUserPresentReceiver() {
        IntentFilter filter = new IntentFilter(Intent.ACTION_USER_PRESENT);
        mContext.registerReceiverForAllUsers(mUserPresentReceiver, filter, null, null);
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private void unregisterUserSwitchedReceiver() {
        if (!mUserSwitchReceiverRegistered.getAndSet(false)) {
            return;
        }

        mContext.unregisterReceiver(mUserSwitchedReceiver);
    }

    private Context createContextForCurrentUser() {
        return mContext.createContextAsUser(UserHandle.of(getCurrentUserId()), 0);
    }

    private int getSystemUserId() {
        return UserHandle.SYSTEM.getIdentifier();
    }

    private int getCurrentUserId() {
        return ActivityManager.getCurrentUser();
    }
}
