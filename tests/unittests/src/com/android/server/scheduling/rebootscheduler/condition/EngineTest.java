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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestConditions;
import android.content.Intent;
import android.os.BatteryManager;
import android.app.AlarmManager;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

public class EngineTest {

    private Context mContext;
    private BatteryManager mBatteryManager;
    private AlarmManager mAlarmManager;
    private Engine mEngine;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mBatteryManager = mock(BatteryManager.class);
        mAlarmManager = mock(AlarmManager.class);
        when(mContext.getSystemService(BatteryManager.class)).thenReturn(mBatteryManager);
        when(mContext.getSystemService(AlarmManager.class)).thenReturn(mAlarmManager);
        when(mBatteryManager.isCharging()).thenReturn(false);
        when(mAlarmManager.getNextAlarmClock()).thenReturn(null);

        mEngine = new Engine(mContext, requests -> {});
    }

    @Test
    public void testConditionReceiver_updatesMatchingCondition() {
        TestCondition condition = new TestCondition("TEST_ACTION");
        synchronized (mEngine.mLock) {
            mEngine.mConfigurableConditions.clear();
            mEngine.mConfigurableConditions.put("TEST_CONDITION", condition);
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
            mEngine.mConfigurableConditions.put("TEST_CONDITION", condition);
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
                get(Condition.CHARGING_REQUIRED_ID);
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
                get(Condition.CHARGING_REQUIRED_ID);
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
    public void testNoAlarmCondition_whenNoAlarmSet_isMet() {
        when(mAlarmManager.getNextAlarmClock()).thenReturn(null);
        Condition condition = NoAlarmInTenMinutesCondition.create(mContext);

        assertTrue("With no alarm set, the condition should be met", condition.isMet());
    }

    @Test
    public void testNoAlarmCondition_whenAlarmSetInMoreThanTenMinutes_isMet() {
        AlarmManager.AlarmClockInfo mockAlarm = mock(AlarmManager.AlarmClockInfo.class);
        // Trigger time: 15 minutes from now
        long triggerTime = System.currentTimeMillis() + (15 * 60 * 1000);
        when(mockAlarm.getTriggerTime()).thenReturn(triggerTime);
        when(mAlarmManager.getNextAlarmClock()).thenReturn(mockAlarm);

        Condition condition = NoAlarmInTenMinutesCondition.create(mContext);

        assertTrue("With alarm 15 min away, the condition should be met", condition.isMet());
    }

    @Test
    public void testNoAlarmCondition_whenAlarmSetInLessThanTenMinutes_isNotMet() {
        AlarmManager.AlarmClockInfo mockAlarm = mock(AlarmManager.AlarmClockInfo.class);
        // Trigger time: 5 minutes from now
        long triggerTime = System.currentTimeMillis() + (5 * 60 * 1000);
        when(mockAlarm.getTriggerTime()).thenReturn(triggerTime);
        when(mAlarmManager.getNextAlarmClock()).thenReturn(mockAlarm);

        Condition condition = NoAlarmInTenMinutesCondition.create(mContext);

        assertFalse("With alarm 5 min away, the condition should NOT be met", condition.isMet());
    }

    @Test
    public void testNoAlarmCondition_getIntentActions_returnsNextAlarmClockChanged() {
        Condition condition = NoAlarmInTenMinutesCondition.create(mContext);
        assertTrue("Should listen to ACTION_NEXT_ALARM_CLOCK_CHANGED",
                condition.getIntentActions().
                    contains(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED));
    }

    @Test
    public void testNoAlarmCondition_updatesStateOnBroadcast() {
        when(mAlarmManager.getNextAlarmClock()).thenReturn(null);
        Condition condition = NoAlarmInTenMinutesCondition.create(mContext);
        assertTrue(condition.isMet());

        // Trigger change: alarm in 4 minutes
        AlarmManager.AlarmClockInfo mockAlarm = mock(AlarmManager.AlarmClockInfo.class);
        long triggerTime = System.currentTimeMillis() + (4 * 60 * 1000);
        when(mockAlarm.getTriggerTime()).thenReturn(triggerTime);
        when(mAlarmManager.getNextAlarmClock()).thenReturn(mockAlarm);

        // Send broadcast to update the state
        Intent intent = new Intent(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);
        condition.updateState(intent);

        assertFalse("Condition state should be updated to false after broadcast",
            condition.isMet());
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
    }
}
