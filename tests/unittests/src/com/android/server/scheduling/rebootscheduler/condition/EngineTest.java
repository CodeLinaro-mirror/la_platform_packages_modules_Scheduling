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
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.Intent;
import android.os.BatteryManager;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

public class EngineTest {

    private Context mContext;
    private BatteryManager mBatteryManager;
    private Engine mEngine;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mBatteryManager = mock(BatteryManager.class);
        when(mContext.getSystemService(BatteryManager.class)).thenReturn(mBatteryManager);
        when(mBatteryManager.isCharging()).thenReturn(false);

        mEngine = new Engine(mContext, requests -> {});
    }

    @Test
    public void testConditionReceiver_updatesMatchingCondition() {
        TestCondition condition = new TestCondition("TEST_ACTION");
        mEngine.mConfigurableConditions.clear();
        mEngine.mConfigurableConditions.add(condition);

        Intent intent = new Intent("TEST_ACTION");
        mEngine.mConditionReceiver.onReceive(mContext, intent);

        assertTrue("Condition should be updated for matching action", condition.wasUpdated);
    }

    @Test
    public void testConditionReceiver_ignoresNonMatchingAction() {
        TestCondition condition = new TestCondition("TEST_ACTION");
        mEngine.mConfigurableConditions.clear();
        mEngine.mConfigurableConditions.add(condition);

        Intent intent = new Intent("UNRELATED_ACTION");
        mEngine.mConditionReceiver.onReceive(mContext, intent);

        assertFalse("Condition should not be updated for non-matching action",
        condition.wasUpdated);
    }

    @Test
    public void testBatteryConditionUpdated() {
        // Engine should be initialized with ChargingRequiredCondition by default
        Condition batteryCondition = null;
        for (Condition condition : mEngine.mConfigurableConditions) {
            if (condition instanceof ChargingRequiredCondition) {
                batteryCondition = condition;
                break;
            }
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

        Condition batteryCondition = null;
        for (Condition condition : engine.mConfigurableConditions) {
            if (condition instanceof ChargingRequiredCondition) {
                batteryCondition = condition;
                break;
            }
        }
        assertTrue("ChargingRequiredCondition should be registered", batteryCondition != null);
        assertTrue(
            "Charging condition should be met initially based on BatteryManager",
            batteryCondition.isMet());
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
