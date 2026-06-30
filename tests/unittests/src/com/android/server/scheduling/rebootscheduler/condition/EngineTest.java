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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

import android.content.Context;
import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestConditions;
import android.scheduling.RebootRequestUrgency;
import android.content.Intent;
import android.os.BatteryManager;
import android.app.AlarmManager;
import android.telephony.TelephonyManager;
import android.os.PowerManager;
import android.app.usage.StorageStatsManager;
import android.os.storage.StorageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Set;

public class EngineTest {

    private Context mContext;
    private BatteryManager mBatteryManager;
    private AlarmManager mAlarmManager;
    private TelephonyManager mTelephonyManager;
    private PowerManager mPowerManager;
    private StorageStatsManager mStorageStatsManager;
    private StorageManager mStorageManager;
    private ConnectivityManager mConnectivityManager;
    private Engine mEngine;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mBatteryManager = mock(BatteryManager.class);
        mAlarmManager = mock(AlarmManager.class);
        mTelephonyManager = mock(TelephonyManager.class);
        mPowerManager = mock(PowerManager.class);
        mStorageStatsManager = mock(StorageStatsManager.class);
        mStorageManager = mock(StorageManager.class);
        mConnectivityManager = mock(ConnectivityManager.class);
        when(mContext.getSystemService(BatteryManager.class)).thenReturn(mBatteryManager);
        when(mContext.getSystemService(AlarmManager.class)).thenReturn(mAlarmManager);
        when(mContext.getSystemService(TelephonyManager.class)).thenReturn(mTelephonyManager);
        when(mContext.getSystemService(PowerManager.class)).thenReturn(mPowerManager);
        when(mContext.getSystemService(StorageStatsManager.class)).thenReturn(mStorageStatsManager);
        when(mContext.getSystemService(StorageManager.class)).thenReturn(mStorageManager);
        when(mContext.getSystemService(ConnectivityManager.class)).thenReturn(mConnectivityManager);

        Network mockNetwork = mock(Network.class);
        when(mConnectivityManager.getAllNetworks()).thenReturn(new Network[] { mockNetwork });
        NetworkCapabilities mockCaps = mock(NetworkCapabilities.class);
        when(mockCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)).thenReturn(true);
        when(mockCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)).thenReturn(true);
        when(mockCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)).thenReturn(true);
        when(mockCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)).
            thenReturn(true);
        when(mConnectivityManager.getNetworkCapabilities(mockNetwork)).thenReturn(mockCaps);

        when(mContext.registerReceiver(any(), any())).thenReturn(null);
        when(mBatteryManager.isCharging()).thenReturn(false);
        when(mAlarmManager.getNextAlarmClock()).thenReturn(null);
        when(mTelephonyManager.getEmergencyCallbackMode()).thenReturn(false);
        when(mTelephonyManager.getCallState()).thenReturn(TelephonyManager.CALL_STATE_IDLE);
        when(mPowerManager.isInteractive()).thenReturn(true);
        when(mPowerManager.isDeviceIdleMode()).thenReturn(false);

        mEngine = new Engine(mContext, requests -> {});
    }

    @Test
    public void testConditionReceiver_updatesMatchingCondition() {
        TestCondition condition = new TestCondition("TEST_ACTION");
        synchronized (mEngine.mLock) {
            mEngine.mConfigurableConditions.clear();
            mEngine.mConfigurableConditions.put(ConditionIdentifier.CHARGING_REQUIRED, condition);
        }

        Intent intent = new Intent("TEST_ACTION");
        mEngine.mConditionReceiver.onReceive(mContext, intent);

        assertTrue("Condition should be updated for matching action", condition.wasUpdated);
    }

    @Test
    public void testConditionReceiver_ignoresNonMatchingAction() {
        TestCondition condition = new TestCondition("TEST_ACTION");
        synchronized (mEngine.mLock) {
            mEngine.mConfigurableConditions.clear();
            mEngine.mConfigurableConditions.put(ConditionIdentifier.CHARGING_REQUIRED, condition);
        }

        Intent intent = new Intent("UNRELATED_ACTION");
        mEngine.mConditionReceiver.onReceive(mContext, intent);

        assertFalse("Condition should not be updated for non-matching action",
        condition.wasUpdated);
    }

    @Test
    public void testBatteryConditionUpdated() {
        // Engine should be initialized with ChargingRequiredCondition by default
        Condition batteryCondition;
        synchronized (mEngine.mLock) {
            batteryCondition = mEngine.mConfigurableConditions.
                get(ConditionIdentifier.CHARGING_REQUIRED);
        }
        assertTrue("ChargingRequiredCondition should be registered", batteryCondition != null);
        assertFalse("Charging condition should not be met initially", batteryCondition.isMet());

        Intent intent = new Intent(Intent.ACTION_POWER_CONNECTED);
        mEngine.mConditionReceiver.onReceive(mContext, intent);

        assertTrue("Charging condition should be met after ACTION_POWER_CONNECTED",
        batteryCondition.isMet());
    }

    @Test
    public void testConstructor_initializesChargingConditionState() {
        Context mockContext = mock(Context.class);
        BatteryManager mockBatteryManager = mock(BatteryManager.class);
        when(mockContext.getSystemService(BatteryManager.class)).thenReturn(mockBatteryManager);
        when(mockBatteryManager.isCharging()).thenReturn(true);

        Engine engine = new Engine(mockContext, requests -> {});

        Condition batteryCondition;
        synchronized (engine.mLock) {
            batteryCondition = engine.mConfigurableConditions.
                get(ConditionIdentifier.CHARGING_REQUIRED);
        }
        assertTrue("ChargingRequiredCondition should be registered", batteryCondition != null);
        assertTrue(
            "Charging condition should be met initially based on BatteryManager",
            batteryCondition.isMet());
    }

    @Test
    public void testStartRequestMonitoring_addsRequest() {
        RebootRequest request = new RebootRequest();
        RebootClientId clientId = new RebootClientId();
        clientId.packageName = "test.package";
        request.clientId = clientId;

        mEngine.startRequestMonitoring(request);

        synchronized (mEngine.mLock) {
            assertTrue(
                    "Request should be monitored after startRequestMonitoring",
                    mEngine.mMonitoredRequests.contains(request));
        }
    }

    @Test
    public void testStopRequestMonitoring_removesRequest() {
        RebootRequest request = new RebootRequest();
        RebootClientId clientId = new RebootClientId();
        clientId.packageName = "test.package";
        request.clientId = clientId;

        mEngine.startRequestMonitoring(request);
        mEngine.stopRequestMonitoring(request);

        synchronized (mEngine.mLock) {
            assertFalse(
                    "Request should not be monitored after stopRequestMonitoring",
                    mEngine.mMonitoredRequests.contains(request));
        }
    }

    @Test
    public void testStopRequestMonitoring_removesRequestByClientIdEquality() {
        RebootRequest request1 = new RebootRequest();
        RebootClientId clientId = new RebootClientId();
        clientId.packageName = "test.package";
        clientId.uid = 1001;
        request1.clientId = clientId;

        // Create a distinct request object but with equivalent clientId fields
        RebootRequest request2 = new RebootRequest();
        RebootClientId equivalentClientId = new RebootClientId();
        equivalentClientId.packageName = "test.package";
        equivalentClientId.uid = 1001;
        request2.clientId = equivalentClientId;

        mEngine.startRequestMonitoring(request1);
        mEngine.stopRequestMonitoring(request2);

        synchronized (mEngine.mLock) {
            assertFalse(
                    "Request should not be monitored when stopped using equivalent clientId",
                    mEngine.mMonitoredRequests.contains(request1));
        }
    }

    @Test
    public void testEvaluateRequests_returnsEarlyWhenMandatoryConditionNotMet() {
        Engine.RequestsMonitorCallback callback = mock(Engine.RequestsMonitorCallback.class);
        Engine engine = new Engine(mContext, callback);

        TestCondition mandatoryCondition = new TestCondition("MANDATORY_ACTION") {
            @Override
            public boolean isMet() {
                return false;
            }
        };
        synchronized (engine.mLock) {
            engine.mMandatoryConditions.add(mandatoryCondition);
        }

        RebootRequest request = new RebootRequest();
        RebootClientId clientId = new RebootClientId();
        clientId.packageName = "test.package";
        request.clientId = clientId;

        engine.startRequestMonitoring(request);

        verifyNoInteractions(callback);
    }

    @Test
    public void testEvaluateRequests_notifiesCallbackWhenMandatoryConditionsMet() {
        Engine.RequestsMonitorCallback callback = mock(Engine.RequestsMonitorCallback.class);
        Engine engine = new Engine(mContext, callback);

        // Mandatory condition returns true (is met)
        TestCondition mandatoryCondition = new TestCondition("MANDATORY_ACTION") {
            @Override
            public boolean isMet() {
                return true;
            }
        };

        // Create a request with a clientId
        RebootRequest request = new RebootRequest();
        RebootClientId clientId = new RebootClientId();
        clientId.packageName = "test.package";
        request.clientId = clientId;

        // Add the mandatory condition to the engine and start monitoring the request
        synchronized (engine.mLock) {
            engine.mMandatoryConditions.add(mandatoryCondition);
        }
        engine.startRequestMonitoring(request);

        // Verify callback is triggered with the registered monitored requests
        verify(callback).onRebootReady(List.of(request));
    }

    @Test
    public void testIsRequestSatisfied_returnsTrueWhenNoConditionsRequested() {
        RebootRequest request = new RebootRequest();
        request.conditions = null;

        synchronized (mEngine.mLock) {
            assertTrue("Request with null conditions should satisfy conditions",
                    mEngine.isRequestSatisfied(request));
        }
    }

    @Test
    public void testIsRequestSatisfied_returnsTrueWhenChargingRequiredAndChargingStateIsMet() {
        RebootRequest request = new RebootRequest();
        RebootRequestConditions conditions = new RebootRequestConditions();
        conditions.isChargingRequired = true;
        request.conditions = conditions;

        // Mark charging condition as met
        Intent intent = new Intent(Intent.ACTION_POWER_CONNECTED);
        mEngine.mConditionReceiver.onReceive(mContext, intent);

        synchronized (mEngine.mLock) {
            assertTrue("Request should satisfy conditions when charging is required and met",
                    mEngine.isRequestSatisfied(request));
        }
    }

    @Test
    public void testIsRequestSatisfied_returnsFalseWhenChargingRequiredAndChargingStateIsNotMet() {
        RebootRequest request = new RebootRequest();
        RebootRequestConditions conditions = new RebootRequestConditions();
        conditions.isChargingRequired = true;
        request.conditions = conditions;

        // Mark charging condition as NOT met
        Intent intent = new Intent(Intent.ACTION_POWER_DISCONNECTED);
        mEngine.mConditionReceiver.onReceive(mContext, intent);

        synchronized (mEngine.mLock) {
            assertFalse("Request should not satisfy conditions when charging is required but not met",
                    mEngine.isRequestSatisfied(request));
        }
    }

    @Test
    public void testEvaluateRebootRequests_filtersOutMonitoredRequestsWithUnmetConfigurableConditions() {
        Engine.RequestsMonitorCallback callback = mock(Engine.RequestsMonitorCallback.class);
        Engine engine = new Engine(mContext, callback);

        RebootRequest request = new RebootRequest();
        RebootClientId clientId = new RebootClientId();
        clientId.packageName = "test.package";
        request.clientId = clientId;

        RebootRequestConditions conditions = new RebootRequestConditions();
        conditions.isChargingRequired = true;
        request.conditions = conditions;

        // Charging is initially not met in test setUp (mBatteryManager isCharging returning false)
        engine.startRequestMonitoring(request);

        // Verify callback is not triggered since charging condition is not met
        verifyNoInteractions(callback);
    }
    @Test
    public void testFilterEligibleRequests_allSatisfied_returnsAll() {
        // Arrange
        RebootRequest request1 = new RebootRequest();
        RebootRequest request2 = new RebootRequest();
        request1.conditions = null; // satisfied by default
        request2.conditions = null; // satisfied by default
        List<RebootRequest> requests = List.of(request1, request2);

        // Act
        Set<RebootRequest> result = mEngine.filterEligibleRequests(requests);

        // Assert
        assertEquals(2, result.size());
        assertTrue(result.contains(request1));
        assertTrue(result.contains(request2));
    }

    @Test
    public void testFilterEligibleRequests_noneSatisfied_returnsEmpty() {
        // Arrange
        RebootRequest request1 = new RebootRequest();
        RebootRequest request2 = new RebootRequest();
        RebootRequestConditions conditions = new RebootRequestConditions();
        conditions.isChargingRequired = true; // required but initial state is NOT charging in setUp
        request1.conditions = conditions;
        request2.conditions = conditions;
        List<RebootRequest> requests = List.of(request1, request2);

        // Act
        Set<RebootRequest> result = mEngine.filterEligibleRequests(requests);

        // Assert
        assertTrue("No requests should be eligible because charging is required but they are not charging",
                result.isEmpty());
    }

    @Test
    public void testFilterEligibleRequests_mixedSatisfied_returnsOnlySatisfied() {
        // Arrange
        RebootRequest satisfiedRequest = new RebootRequest();
        RebootRequest unsatisfiedRequest = new RebootRequest();

        satisfiedRequest.conditions = null; // satisfied by default

        RebootRequestConditions conditions = new RebootRequestConditions();
        conditions.isChargingRequired = true; // unsatisfied because not charging
        unsatisfiedRequest.conditions = conditions;

        List<RebootRequest> requests = List.of(satisfiedRequest, unsatisfiedRequest);

        // Act
        Set<RebootRequest> result = mEngine.filterEligibleRequests(requests);

        // Assert
        assertEquals(1, result.size());
        assertTrue(result.contains(satisfiedRequest));
        assertFalse(result.contains(unsatisfiedRequest));
    }

    @Test
    public void testIsRequestSatisfied_minimumBatteryMet_returnsTrue() {
        // Arrange
        RebootRequest request = new RebootRequest();
        RebootRequestConditions conditions = new RebootRequestConditions();
        conditions.minimumBatteryPercentage = 20;
        request.conditions = conditions;

        Intent intent = new Intent(MinimumBatteryLevelMonitor.BATTERY_CHANGED_ACTION);
        intent.putExtra(BatteryManager.EXTRA_LEVEL, 30);
        intent.putExtra(BatteryManager.EXTRA_SCALE, 100);
        intent.putExtra(BatteryManager.EXTRA_PRESENT, true);
        mEngine.mConditionReceiver.onReceive(mContext, intent);

        // Act & Assert
        synchronized (mEngine.mLock) {
            assertTrue("Request should be satisfied when current battery (30) meets minimum required (20)",
                mEngine.isRequestSatisfied(request));
        }
    }

    @Test
    public void testIsRequestSatisfied_minimumBatteryNotMet_returnsFalse() {
        // Arrange
        RebootRequest request = new RebootRequest();
        RebootRequestConditions conditions = new RebootRequestConditions();
        conditions.minimumBatteryPercentage = 50;
        request.conditions = conditions;

        Intent intent = new Intent(MinimumBatteryLevelMonitor.BATTERY_CHANGED_ACTION);
        intent.putExtra(BatteryManager.EXTRA_LEVEL, 30);
        intent.putExtra(BatteryManager.EXTRA_SCALE, 100);
        intent.putExtra(BatteryManager.EXTRA_PRESENT, true);
        mEngine.mConditionReceiver.onReceive(mContext, intent);

        // Act & Assert
        synchronized (mEngine.mLock) {
            assertFalse("Request should not be satisfied when current battery (30) is below minimum required (50)",
                mEngine.isRequestSatisfied(request));
        }
    }

    @Test
    public void testIsRequestSatisfied_minimumBatteryNotPresent_returnsFalse() {
        // Arrange
        RebootRequest request = new RebootRequest();
        RebootRequestConditions conditions = new RebootRequestConditions();
        conditions.minimumBatteryPercentage = 30;
        request.conditions = conditions;

        Intent intent = new Intent(MinimumBatteryLevelMonitor.BATTERY_CHANGED_ACTION);
        intent.putExtra(BatteryManager.EXTRA_LEVEL, 50);
        intent.putExtra(BatteryManager.EXTRA_SCALE, 100);
        intent.putExtra(BatteryManager.EXTRA_PRESENT, false); // battery not present
        mEngine.mConditionReceiver.onReceive(mContext, intent);

        // Act & Assert
        synchronized (mEngine.mLock) {
            assertFalse("Request should not be satisfied if battery is not present",
                    mEngine.isRequestSatisfied(request));
        }
    }

    @Test
    public void testIsRequestSatisfied_minimumStorageSpaceMet_returnsTrue() throws Exception {
        // Arrange
        RebootRequest request = new RebootRequest();
        RebootRequestConditions conditions = new RebootRequestConditions();
        conditions.minimumSpaceBytes = 100L;
        request.conditions = conditions;

        java.util.UUID storageUuid = java.util.UUID.randomUUID();
        when(mStorageManager.getUuidForPath(any(java.io.File.class)))
                .thenReturn(storageUuid);
        when(mStorageStatsManager.getFreeBytes(storageUuid)).thenReturn(500L);

        // Act & Assert
        synchronized (mEngine.mLock) {
            assertTrue(
                    "Request should be satisfied when current available storage (500) "
                            + "meets minimum required (100)",
                    mEngine.isRequestSatisfied(request));
        }
    }

    @Test
    public void testIsRequestSatisfied_minimumStorageSpaceNotMet_returnsFalse() throws Exception {
        // Arrange
        RebootRequest request = new RebootRequest();
        RebootRequestConditions conditions = new RebootRequestConditions();
        conditions.minimumSpaceBytes = 1000L;
        request.conditions = conditions;

        java.util.UUID storageUuid = java.util.UUID.randomUUID();
        when(mStorageManager.getUuidForPath(any(java.io.File.class)))
                .thenReturn(storageUuid);
        when(mStorageStatsManager.getFreeBytes(storageUuid)).thenReturn(500L);

        // Act & Assert
        synchronized (mEngine.mLock) {
            assertFalse(
                    "Request should not be satisfied when current available storage (500) "
                            + "is below minimum required (1000)",
                    mEngine.isRequestSatisfied(request));
        }
    }

    @Test
    public void testIsRequestSatisfied_storageSpaceException_returnsFalse() throws Exception {
        // Arrange
        RebootRequest request = new RebootRequest();
        RebootRequestConditions conditions = new RebootRequestConditions();
        conditions.minimumSpaceBytes = 100L;
        request.conditions = conditions;

        when(mStorageManager.getUuidForPath(any(java.io.File.class)))
                .thenThrow(new java.io.IOException("test"));

        // Act & Assert
        synchronized (mEngine.mLock) {
            assertFalse(
                    "Request should not be satisfied if storage check throws exception",
                    mEngine.isRequestSatisfied(request));
        }
    }


    static class TestCondition implements Condition {
        private final String mAction;
        private boolean wasUpdated = false;

        public TestCondition(String action) {
            mAction = action;
        }

        @Override
        public boolean isMet() {
            return false;
        }

        @Override
        public List<String> getIntentActions() {
            return List.of(mAction);
        }

        @Override
        public void updateState(Intent intent) {
            wasUpdated = true;
        }

        @Override
        public ConditionIdentifier getId() {
            return ConditionIdentifier.CHARGING_REQUIRED;
        }
    }

    @Test
    public void testIsRequestSatisfied_networkAvailable_returnsTrue() {
        RebootRequest request = new RebootRequest();
        request.mechanism = android.scheduling.RebootRequestMechanism.RESUME_ON_REBOOT;
        request.conditions = null;

        synchronized (mEngine.mLock) {
            assertTrue("RESUME_ON_REBOOT request should be satisfied when network is available",
                    mEngine.isRequestSatisfied(request));
        }
    }

    @Test
    public void testIsRequestSatisfied_networkNotAvailable_returnsFalse() {
        RebootRequest request = new RebootRequest();
        request.mechanism = android.scheduling.RebootRequestMechanism.RESUME_ON_REBOOT;
        request.conditions = null;

        when(mConnectivityManager.getAllNetworks()).thenReturn(new Network[0]);
        // Re-create engine to pick up new network state
        Engine engine = new Engine(mContext, requests -> {});

        synchronized (engine.mLock) {
            assertFalse("RESUME_ON_REBOOT request should not be satisfied when network is not available",
                    engine.isRequestSatisfied(request));
        }
    }

    @Test
    public void testIsRequestSatisfied_regularReboot_ignoresNetworkCondition() {
        RebootRequest request = new RebootRequest();
        request.mechanism = android.scheduling.RebootRequestMechanism.REGULAR_REBOOT;
        request.conditions = null;

        when(mConnectivityManager.getAllNetworks()).thenReturn(new Network[0]);
        Engine engine = new Engine(mContext, requests -> {});

        synchronized (engine.mLock) {
            assertTrue("REGULAR_REBOOT request should ignore network condition",
                    engine.isRequestSatisfied(request));
        }
    }

    @Test
    public void testIsRequestSatisfied_criticalUrgency_bypassesAlarmsAndIdle() {
        RebootRequest request = new RebootRequest();
        request.mechanism = android.scheduling.RebootRequestMechanism.REGULAR_REBOOT;
        request.urgency = RebootRequestUrgency.CRITICAL;

        // Set up alarm and non-idle state
        AlarmManager.AlarmClockInfo mockAlarm = mock(AlarmManager.AlarmClockInfo.class);
        // 1 min away
        when(mockAlarm.getTriggerTime()).thenReturn(System.currentTimeMillis() + 60000L);
        when(mAlarmManager.getNextAlarmClock()).thenReturn(mockAlarm);
        when(mPowerManager.isInteractive()).thenReturn(true);
        Engine engine = new Engine(mContext, requests -> {});

        synchronized (engine.mLock) {
            assertTrue("CRITICAL request should be satisfied even when not idle and alarm is soon",
                    engine.isRequestSatisfied(request));
        }
    }

    @Test
    public void testIsRequestSatisfied_securitySensitiveUrgency_bypassesIdleButChecksAlarms() {
        RebootRequest request = new RebootRequest();
        request.mechanism = android.scheduling.RebootRequestMechanism.REGULAR_REBOOT;
        request.urgency = RebootRequestUrgency.SECURITY_SENSITIVE;

        when(mPowerManager.isInteractive()).thenReturn(true); // not idle
        when(mAlarmManager.getNextAlarmClock()).thenReturn(null); // no alarm
        Engine engine = new Engine(mContext, requests -> {});

        synchronized (engine.mLock) {
            assertTrue("SECURITY_SENSITIVE request should bypass idle",
                    engine.isRequestSatisfied(request));
        }

        // Now add an alarm that is soon
        AlarmManager.AlarmClockInfo mockAlarm = mock(AlarmManager.AlarmClockInfo.class);
        when(mockAlarm.getTriggerTime()).thenReturn(System.currentTimeMillis() + 60000L);
        when(mAlarmManager.getNextAlarmClock()).thenReturn(mockAlarm);
        Intent intent = new Intent(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);
        engine.mConditionReceiver.onReceive(mContext, intent);

        synchronized (engine.mLock) {
            assertFalse("SECURITY_SENSITIVE request should fail when an alarm is soon",
                    engine.isRequestSatisfied(request));
        }
    }

    @Test
    public void testFilterEligibleRequests_mostAggressiveWinningUrgencyWins() {
        RebootRequest criticalReq = new RebootRequest();
        criticalReq.clientId = new RebootClientId();
        criticalReq.clientId.packageName = "com.critical";
        criticalReq.urgency = RebootRequestUrgency.CRITICAL;

        RebootRequest normalReq = new RebootRequest();
        normalReq.clientId = new RebootClientId();
        normalReq.clientId.packageName = "com.normal";
        normalReq.urgency = RebootRequestUrgency.NORMAL;

        // Make device NOT idle so NORMAL request fails on its own
        when(mPowerManager.isInteractive()).thenReturn(true);
        Engine engine = new Engine(mContext, requests -> {});

        Set<RebootRequest> eligible = engine.filterEligibleRequests(List.of(normalReq, criticalReq));

        assertTrue(eligible.contains(criticalReq));
        assertFalse(eligible.contains(normalReq));
    }
}
