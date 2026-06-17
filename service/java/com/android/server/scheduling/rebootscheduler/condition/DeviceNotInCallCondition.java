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

/** Condition to check if the device is NOT in an active phone call. */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public class DeviceNotInCallCondition implements Condition {

    /** The unique identifier for this condition. */
    public static final String ID = "DeviceNotInCallCondition";

    private static final List<String> INTENT_ACTIONS = List.of(
            TelephonyManager.ACTION_PHONE_STATE_CHANGED);

    private final TelephonyManager mTelephonyManager;
    private final AtomicBoolean mIsNotInCall;

    private DeviceNotInCallCondition(TelephonyManager telephonyManager) {
        mTelephonyManager = telephonyManager;
        mIsNotInCall = new AtomicBoolean(evaluateCallState());
    }

    /**
     * Factory method to create a new DeviceNotInCallCondition.
     */
    public static Condition create(Context context) {
        TelephonyManager telephonyManager = context.getSystemService(TelephonyManager.class);
        return new DeviceNotInCallCondition(telephonyManager);
    }

    private boolean evaluateCallState() {
        if (mTelephonyManager == null) {
            return true;
        }
        return mTelephonyManager.getCallState() == TelephonyManager.CALL_STATE_IDLE;
    }

    @Override
    public boolean isMet() {
        return mIsNotInCall.get();
    }

    @Override
    public List<String> getIntentActions() {
        return INTENT_ACTIONS;
    }

    @Override
    public void updateState(Intent intent) {
        if (TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(intent.getAction())) {
            String stateExtra = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
            boolean isIdle = TelephonyManager.EXTRA_STATE_IDLE.equals(stateExtra);
            mIsNotInCall.set(isIdle);
        }
    }

    @Override
    public ConditionIdentifier getId() {
        return ConditionIdentifier.DEVICE_NOT_IN_CALL;
    }
}
