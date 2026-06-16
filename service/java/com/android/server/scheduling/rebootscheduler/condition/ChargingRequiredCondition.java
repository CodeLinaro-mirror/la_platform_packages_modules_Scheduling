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
import android.os.BatteryManager;

import com.android.scheduling.flags.Flags;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Condition to check if the device is currently charging. */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public class ChargingRequiredCondition implements Condition {

    private static final List<String> INTENT_ACTIONS = List.of(
            Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED);

    private final AtomicBoolean mIsCharging;

    private ChargingRequiredCondition(boolean initialChargingState) {
        mIsCharging = new AtomicBoolean(initialChargingState);
    }

    /**
     * Factory method to create a new ChargingRequiredCondition. Evaluates initial charging state
     * via BatteryManager.
     */
    public static Condition create(Context context) {
        BatteryManager batteryManager = context.getSystemService(BatteryManager.class);
        boolean isCharging = batteryManager != null && batteryManager.isCharging();
        return new ChargingRequiredCondition(isCharging);
    }

    @Override
    public boolean isMet() {
        return mIsCharging.get();
    }

    @Override
    public List<String> getIntentActions() {
        return INTENT_ACTIONS;
    }

    @Override
    public void updateState(Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_POWER_CONNECTED.equals(action)) {
            mIsCharging.set(true);
        } else if (Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
            mIsCharging.set(false);
        }
    }

    @Override
    public ConditionIdentifier getId() {
        return ConditionIdentifier.CHARGING_REQUIRED;
    }
}
