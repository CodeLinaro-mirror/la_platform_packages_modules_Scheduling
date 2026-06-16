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

package com.android.server.scheduling.rebootscheduler.condition;

import android.annotation.RequiresFlag;
import android.content.Context;
import android.content.Intent;
import android.telephony.TelephonyManager;

import com.android.scheduling.flags.Flags;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Condition to check if the device is NOT in SOS (Emergency Callback) mode. */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public class DeviceNotInSosModeCondition implements Condition {

    private static final List<String> INTENT_ACTIONS = List.of(
            TelephonyManager.ACTION_EMERGENCY_CALLBACK_MODE_CHANGED);

    private final TelephonyManager mTelephonyManager;
    private final AtomicBoolean mIsNotInSosMode;

    private DeviceNotInSosModeCondition(TelephonyManager telephonyManager) {
        mTelephonyManager = telephonyManager;
        mIsNotInSosMode = new AtomicBoolean(evaluateSosModeState());
    }

    /**
     * Factory method to create a new DeviceNotInSosModeCondition.
     */
    public static Condition create(Context context) {
        TelephonyManager telephonyManager = context.getSystemService(TelephonyManager.class);
        return new DeviceNotInSosModeCondition(telephonyManager);
    }

    private boolean evaluateSosModeState() {
        if (mTelephonyManager == null) {
            return true;
        }
        // We satisfy the condition if the device is NOT in emergency callback mode
        return !mTelephonyManager.getEmergencyCallbackMode();
    }

    @Override
    public boolean isMet() {
        return mIsNotInSosMode.get();
    }

    @Override
    public List<String> getIntentActions() {
        return INTENT_ACTIONS;
    }

    @Override
    public void updateState(Intent intent) {
        if (TelephonyManager.ACTION_EMERGENCY_CALLBACK_MODE_CHANGED.equals(intent.getAction())) {
            boolean inEcm = intent.getBooleanExtra(TelephonyManager.EXTRA_PHONE_IN_ECM_STATE,
                false);
            mIsNotInSosMode.set(!inEcm);
        }
    }

    @Override
    public ConditionIdentifier getId() {
        return ConditionIdentifier.DEVICE_NOT_IN_SOS_MODE;
    }
}
