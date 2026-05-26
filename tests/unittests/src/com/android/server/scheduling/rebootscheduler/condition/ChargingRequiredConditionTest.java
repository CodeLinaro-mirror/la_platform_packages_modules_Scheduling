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
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.Intent;
import android.os.BatteryManager;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

public class ChargingRequiredConditionTest {

    private Context mContext;
    private BatteryManager mBatteryManager;
    private ChargingRequiredCondition mCondition;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mBatteryManager = mock(BatteryManager.class);
        when(mContext.getSystemService(BatteryManager.class)).thenReturn(mBatteryManager);
        when(mBatteryManager.isCharging()).thenReturn(false);
        mCondition = ChargingRequiredCondition.create(mContext);
    }

    @Test
    public void testInitialState() {
        assertFalse("Condition should not be met initially", mCondition.isMet());
    }

    @Test
    public void testInitialState_charging() {
        when(mBatteryManager.isCharging()).thenReturn(true);
        ChargingRequiredCondition condition = ChargingRequiredCondition.create(mContext);
        assertTrue("Condition should be met initially if charging", condition.isMet());
    }

    @Test
    public void testGetIntentActions() {
        List<String> actions = mCondition.getIntentActions();
        assertEquals(2, actions.size());
        assertTrue(actions.contains(Intent.ACTION_POWER_CONNECTED));
        assertTrue(actions.contains(Intent.ACTION_POWER_DISCONNECTED));
    }

    @Test
    public void testUpdateState_PowerConnected() {
        Intent intent = new Intent(Intent.ACTION_POWER_CONNECTED);
        mCondition.updateState(intent);
        assertTrue("Condition should be met when power is connected", mCondition.isMet());
    }

    @Test
    public void testUpdateState_PowerDisconnected() {
        Intent connectedIntent = new Intent(Intent.ACTION_POWER_CONNECTED);
        mCondition.updateState(connectedIntent);
        assertTrue(mCondition.isMet());

        Intent disconnectedIntent = new Intent(Intent.ACTION_POWER_DISCONNECTED);
        mCondition.updateState(disconnectedIntent);
        assertFalse("Condition should not be met when power is disconnected", mCondition.isMet());
    }

    @Test
    public void testUpdateState_UnrelatedIntent() {
        Intent unrelatedIntent = new Intent(Intent.ACTION_BATTERY_LOW);
        mCondition.updateState(unrelatedIntent);
        assertFalse("Condition should not be met for unrelated intents", mCondition.isMet());
    }

    @Test
    public void testInitialState_nullBatteryManager() {
        // Verifies correct behavior when BatteryManager is unavailable.
        // Scenario: getSystemService returns null.
        // Expected outcome: The condition is created successfully and defaults to not met (false).
        when(mContext.getSystemService(BatteryManager.class)).thenReturn(null);

        ChargingRequiredCondition condition = ChargingRequiredCondition.create(mContext);

        assertFalse("Condition should not be met if BatteryManager is unavailable",
            condition.isMet());
    }

    @Test
    public void testUpdateState_NullAction() {
        // Verifies that an Intent with a null action is handled gracefully.
        // Scenario: An Intent without an action is passed to updateState.
        // Expected outcome: No NullPointerException is thrown, and the state remains unchanged.
        Intent nullActionIntent = new Intent(); // Action is null by default

        mCondition.updateState(nullActionIntent);

        assertFalse("Condition should remain unmet for null action intents", mCondition.isMet());
    }
}
