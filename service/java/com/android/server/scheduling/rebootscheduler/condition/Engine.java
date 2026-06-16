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
import android.content.IntentFilter;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestMode;
import android.scheduling.RebootRequestMechanism;

import android.util.ArrayMap;
import android.util.ArraySet;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.scheduling.flags.Flags;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Engine class used by the RebootScheduler to evaluate reboot conditions and monitor requests.
 *
 * <p>This class is responsible for determining if the system state satisfies the requirements
 * for a reboot to occur. It can evaluate conditions for specific requests, check general
 * condition lists, and actively monitor the system state to trigger a callback when a
 * reboot becomes feasible.
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public class Engine {
    /**
     * Callback to notify the scheduler when a reboot is ready to be executed
     * for a list of requests.
     */
    private final RequestsMonitorCallback mCallback;

    @VisibleForTesting
    final Object mLock = new Object();

    /**
     * Set of requests that are being monitored by the engine for
     * {@link RebootRequestMode#IMMEDIATE_WHEN_READY} reboots.
     */
    @VisibleForTesting
    @GuardedBy("mLock")
    final Set<RebootRequest> mMonitoredRequests = new ArraySet<>();

    /**
     * Set of conditions that must be met for a reboot to occur, regardless of the request options.
     * These conditions will be evaluated first when checking if a reboot can occur. Failure to
     * satisfy any mandatory condition will result in early return, avoiding unnecessary
     * evaluation of configurable conditions or monitored requests.
     */
    @VisibleForTesting
    @GuardedBy("mLock")
    final Set<Condition> mMandatoryConditions = new ArraySet<>();

    /**
     * Set of conditions that client requests can configure to ensure the system is
     * in the correct state for a reboot to occur. We use a map to allow for efficient lookup of
     * conditions by ID and we check against these conditions during request evaluation, based on
     * the request's RebootRequestConditions.
     */
    @VisibleForTesting
    @GuardedBy("mLock")
    final Map<ConditionIdentifier, Condition> mConfigurableConditions = new ArrayMap<>();

    /**
     * The minimum battery level monitor used to check the current battery level. This is kept
     * separate from the other conditions as it relies on external updates to the battery state
     * and cannot fully evaluate the condition on its own.
     */
    @VisibleForTesting
    final MinimumBatteryLevelMonitor mMinimumBatteryLevelMonitor;

    /**
     * The minimum storage space monitor used to check available storage.
     */
    @VisibleForTesting
    final MinimumStorageSpaceMonitor mMinimumStorageSpaceMonitor;

    /**
     * Broadcast receiver to update the state of the conditions when an intent is received.
     */
    @VisibleForTesting
    final BroadcastReceiver mConditionReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) return;
            synchronized (mLock) {
                if (MinimumBatteryLevelMonitor.BATTERY_CHANGED_ACTION.equals(action)) {
                    mMinimumBatteryLevelMonitor.onBatteryChanged(intent);
                }
                for (Condition condition : mMandatoryConditions) {
                    if (condition.getIntentActions().contains(action)) {
                        condition.updateState(intent);
                    }
                }
                for (Condition condition : mConfigurableConditions.values()) {
                    if (condition.getIntentActions().contains(action)) {
                        condition.updateState(intent);
                    }
                }
                evaluateRebootRequests();
            }
        }
    };

    public Engine(Context context, RequestsMonitorCallback callback) {
        this.mCallback = callback;
        mMinimumBatteryLevelMonitor = new MinimumBatteryLevelMonitor(context);
        mMinimumStorageSpaceMonitor = new MinimumStorageSpaceMonitor(context);

        Condition chargingRequired = ChargingRequiredCondition.create(context);
        mConfigurableConditions.put(chargingRequired.getId(), chargingRequired);

        Condition networkAvailability = NetworkAvailabilityCondition.create(context);
        mConfigurableConditions.put(networkAvailability.getId(), networkAvailability);

        mMandatoryConditions.add(
                NoAlarmInTenMinutesCondition.create(context));
        mMandatoryConditions.add(
                DeviceNotInSosModeCondition.create(context));
        mMandatoryConditions.add(
                DeviceNotInCallCondition.create(context));
        mMandatoryConditions.add(
                DeviceIdleCondition.create(context));

        IntentFilter filter = new IntentFilter();
        filter.addAction(MinimumBatteryLevelMonitor.BATTERY_CHANGED_ACTION);
        for (Condition condition : mMandatoryConditions) {
            for (String action : condition.getIntentActions()) {
                filter.addAction(action);
            }
        }
        for (Condition condition : mConfigurableConditions.values()) {
            for (String action : condition.getIntentActions()) {
                filter.addAction(action);
            }
        }
        context.registerReceiver(mConditionReceiver, filter);
    }

    /**
     * Filters a list of {@link RebootRequest}s to return only those that satisfy conditions
     * based on the request reboot mechanism. Requests with
     * {@link RebootRequestMechanism#REGULAR_REBOOT} will have all their conditions evaluated
     * except for network conditions. Requests with
     * {@link RebootRequestMechanis#RESUME_ON_REBOOT} will include network conditions checks.
     *
     * @param requests The list of reboot requests to filter.
     * @return A set of reboot requests that satisfy all conditions.
     */
    public Set<RebootRequest> filterEligibleRequests(List<RebootRequest> requests) {
        synchronized (mLock) {
            for (Condition condition : mMandatoryConditions) {
                if (!condition.isMet()) {
                    return new ArraySet<>();
                }
            }
        }

        Set<RebootRequest> eligibleRequests = new ArraySet<>();
        for (RebootRequest request : requests) {
            synchronized (mLock) {
                if (isRequestSatisfied(request)) {
                    eligibleRequests.add(request);
                }
            }
        }
        return eligibleRequests;
    }

    /**
     * Monitors a {@link RebootRequestMode#IMMEDIATE_WHEN_READY} request and uses the callback to
     * notify Reboot Scheduler that a reboot can be performed.
     *
     * @param request The reboot request to monitor.
     */
    public void startRequestMonitoring(RebootRequest request) {
        synchronized (mLock) {
            mMonitoredRequests.add(request);
            evaluateRebootRequests();
        }
    }

    /**
     * Stops monitoring a {@link RebootRequestMode#IMMEDIATE_WHEN_READY} request.
     *
     * @param request The reboot request to stop monitoring.
     */
    public void stopRequestMonitoring(RebootRequest request) {
        if (request == null || request.clientId == null) {
            return;
        }
        synchronized (mLock) {
            mMonitoredRequests.removeIf(
                    r -> r.clientId != null && r.clientId.equals(request.clientId));
        }
    }

    /**
     * Evaluates active monitored requests against reboot conditions.
     */
    @GuardedBy("mLock")
    private void evaluateRebootRequests() {
        List<RebootRequest> requestsToNotify = null;
        for (Condition condition : mMandatoryConditions) {
            if (!condition.isMet()) {
                return;
            }
        }
        for (RebootRequest request : mMonitoredRequests) {
            if (isRequestSatisfied(request)) {
                if (requestsToNotify == null) {
                    requestsToNotify = new ArrayList<>();
                }
                requestsToNotify.add(request);
            }
        }
        if (requestsToNotify != null) {
            mCallback.onRebootReady(requestsToNotify);
        }
    }

    @VisibleForTesting
    @GuardedBy("mLock")
    boolean isRequestSatisfied(RebootRequest request) {
        if (request == null) {
            return false;
        }

        if (request.mechanism == RebootRequestMechanism.RESUME_ON_REBOOT) {
            Condition condition = mConfigurableConditions.
                get(ConditionIdentifier.NETWORK_AVAILABILITY);
            if (condition == null || !condition.isMet()) {
                return false;
            }
        }

        if (request.conditions == null) {
            return true;
        }

        if (request.conditions.isChargingRequired) {
            Condition condition = mConfigurableConditions.
                get(ConditionIdentifier.CHARGING_REQUIRED);
            if (condition == null || !condition.isMet()) {
                return false;
            }
        }

        if (request.conditions.minimumBatteryPercentage > 0) {
            if (!mMinimumBatteryLevelMonitor.isMinimumBatteryMet(
                    request.conditions.minimumBatteryPercentage)) {
                return false;
            }
        }

        if (request.conditions.minimumSpaceBytes > 0) {
            if (!mMinimumStorageSpaceMonitor.isMinimumSpaceMet(
                    request.conditions.minimumSpaceBytes)) {
                return false;
            }
        }

        return true;
    }

    /** Callback interface to notify when a reboot can be performed for a list of requests. */
    public interface RequestsMonitorCallback {
        void onRebootReady(List<RebootRequest> requests);
    }
}
