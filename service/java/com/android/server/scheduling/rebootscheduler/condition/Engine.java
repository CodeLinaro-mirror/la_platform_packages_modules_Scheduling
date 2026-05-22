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
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestMode;

import android.util.ArraySet;

import com.android.internal.annotations.VisibleForTesting;
import com.android.scheduling.flags.Flags;

import java.util.List;
import java.util.Set;

/**
 * Engine class used by the RebootScheduler to evaluate reboot conditions and monitor requests.
 *
 * <p>This class is responsible for determining if the system state satisfies the requirements
 * for a reboot to occur. It can evaluate conditions for specific requests, check general
 * condition lists, and actively monitor the system state to trigger a callback when a
 * reboot becomes feasible.
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_INTERNAL_IMPLEMENTATION)
public class Engine {

    /**
     * Callback to notify the scheduler when a reboot is ready to be executed
     * for a list of requests.
     */
    private final RequestsMonitorCallback mCallback;

    /**
     * Set of conditions that must be met for a reboot to occur, regardless of the request options.
     */
    final Set<Condition> mMandatoryConditions = new ArraySet<>();

    /**
     * Set of conditions that client requests can configure to ensure the system is
     * in the correct state for a reboot to occur.
     */
    @VisibleForTesting
    final Set<Condition> mConfigurableConditions = new ArraySet<>();

    /**
     * Broadcast receiver to update the state of the conditions when an intent is received.
     */
    @VisibleForTesting
    final BroadcastReceiver mConditionReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) return;
            for (Condition condition : mMandatoryConditions) {
                if (condition.getIntentActions().contains(action)) {
                    condition.updateState(intent);
                }
            }
            for (Condition condition : mConfigurableConditions) {
                if (condition.getIntentActions().contains(action)) {
                    condition.updateState(intent);
                }
            }
        }
    };

    public Engine(Context context, RequestsMonitorCallback callback) {
        this.mCallback = callback;
        mConfigurableConditions.add(ChargingRequiredCondition.create(context));
    }

    /**
     * Checks if a {@link RebootRequest} satisfies all conditions (for
     * {@link RebootRequestMode#WITHIN_WINDOW} reboots).
     *
     * @param request The reboot request to check.
     * @return true if all conditions are satisfied, false otherwise.
     */
    public boolean satisfiesConditions(RebootRequest request) {
        return false;
    }

    /**
     * Monitors a {@link RebootRequestMode#IMMEDIATE_WHEN_READY} request and uses the callback to
     * notify Reboot Scheduler that a reboot can be performed.
     *
     * @param request The reboot request to monitor.
     */
    public void startRequestMonitoring(RebootRequest request) {
    }

    /**
     * Stops monitoring a {@link RebootRequestMode#IMMEDIATE_WHEN_READY} request.
     *
     * @param request The reboot request to stop monitoring.
     */
    public void stopRequestMonitoring(RebootRequest request) {
    }

    /**
     * Evaluates a list of conditions.
     *
     * @param conditions The list of conditions to evaluate.
     * @return true if all conditions in the list are satisfied, false otherwise.
     */
    public boolean evaluateConditions(List<Condition> conditions) {
        return false;
    }

    /** Callback interface to notify when a reboot can be performed for a list of requests. */
    public interface RequestsMonitorCallback {
        void onRebootReady(List<RebootRequest> requests);
    }
}
