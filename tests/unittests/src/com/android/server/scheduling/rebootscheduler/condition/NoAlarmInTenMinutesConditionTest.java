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

import android.app.AlarmManager;
import android.content.Context;
import android.content.Intent;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

public class NoAlarmInTenMinutesConditionTest {

    private Context mContext;
    private AlarmManager mAlarmManager;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mAlarmManager = mock(AlarmManager.class);
        when(mContext.getSystemService(AlarmManager.class)).thenReturn(mAlarmManager);
    }

    @Test
    public void testInitialState_noAlarm() {
        // Arrange
        when(mAlarmManager.getNextAlarmClock()).thenReturn(null);

        // Act
        Condition condition = NoAlarmInTenMinutesCondition.create(mContext);

        // Assert
        assertTrue("Condition should be met initially when no alarm is set", condition.isMet());
    }

    @Test
    public void testInitialState_alarmInMoreThanTenMinutes() {
        // Arrange
        AlarmManager.AlarmClockInfo mockAlarm = mock(AlarmManager.AlarmClockInfo.class);
        long triggerTime = System.currentTimeMillis() + (15 * 60 * 1000); // 15 minutes
        when(mockAlarm.getTriggerTime()).thenReturn(triggerTime);
        when(mAlarmManager.getNextAlarmClock()).thenReturn(mockAlarm);

        // Act
        Condition condition = NoAlarmInTenMinutesCondition.create(mContext);

        // Assert
        assertTrue("Condition should be met initially when alarm is set far in future",
            condition.isMet());
    }

    @Test
    public void testInitialState_alarmInLessThanTenMinutes() {
        // Arrange
        AlarmManager.AlarmClockInfo mockAlarm = mock(AlarmManager.AlarmClockInfo.class);
        long triggerTime = System.currentTimeMillis() + (5 * 60 * 1000); // 5 minutes
        when(mockAlarm.getTriggerTime()).thenReturn(triggerTime);
        when(mAlarmManager.getNextAlarmClock()).thenReturn(mockAlarm);

        // Act
        Condition condition = NoAlarmInTenMinutesCondition.create(mContext);

        // Assert
        assertFalse(
            "Condition should NOT be met initially when alarm is inside the 10 minutes window",
            condition.isMet());
    }

    @Test
    public void testInitialState_nullAlarmManager() {
        // Arrange
        when(mContext.getSystemService(AlarmManager.class)).thenReturn(null);

        // Act
        Condition condition = NoAlarmInTenMinutesCondition.create(mContext);

        // Assert
        assertTrue("Condition should be met when AlarmManager is unavailable", condition.isMet());
    }

    @Test
    public void testGetIntentActions() {
        // Arrange
        Condition condition = NoAlarmInTenMinutesCondition.create(mContext);

        // Act
        List<String> actions = condition.getIntentActions();

        // Assert
        assertEquals(1, actions.size());
        assertTrue(actions.contains(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED));
    }

    @Test
    public void testGetId() {
        // Arrange
        Condition condition = NoAlarmInTenMinutesCondition.create(mContext);

        // Act & Assert
        assertEquals(ConditionRegistry.NO_ALARM_IN_TEN_MINUTES_ID, condition.getId());
    }

    @Test
    public void testUpdateState_NextAlarmClockChanged_toAlarmSet() {
        // Arrange
        when(mAlarmManager.getNextAlarmClock()).thenReturn(null);
        Condition condition = NoAlarmInTenMinutesCondition.create(mContext);
        assertTrue(condition.isMet());

        AlarmManager.AlarmClockInfo mockAlarm = mock(AlarmManager.AlarmClockInfo.class);
        long triggerTime = System.currentTimeMillis() + (4 * 60 * 1000); // 4 minutes
        when(mockAlarm.getTriggerTime()).thenReturn(triggerTime);
        when(mAlarmManager.getNextAlarmClock()).thenReturn(mockAlarm);
        Intent intent = new Intent(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);

        // Act
        condition.updateState(intent);

        // Assert
        assertFalse(
            "Condition state should update to false after NEXT_ALARM_CLOCK_CHANGED broadcast with close alarm",
            condition.isMet());
    }

    @Test
    public void testUpdateState_NextAlarmClockChanged_toNoAlarm() {
        // Arrange
        AlarmManager.AlarmClockInfo mockAlarm = mock(AlarmManager.AlarmClockInfo.class);
        long triggerTime = System.currentTimeMillis() + (3 * 60 * 1000); // 3 minutes
        when(mockAlarm.getTriggerTime()).thenReturn(triggerTime);
        when(mAlarmManager.getNextAlarmClock()).thenReturn(mockAlarm);
        Condition condition = NoAlarmInTenMinutesCondition.create(mContext);
        assertFalse(condition.isMet());

        when(mAlarmManager.getNextAlarmClock()).thenReturn(null);
        Intent intent = new Intent(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);

        // Act
        condition.updateState(intent);

        // Assert
        assertTrue(
            "Condition state should update to true after NEXT_ALARM_CLOCK_CHANGED broadcast when alarm is canceled",
            condition.isMet());
    }

    @Test
    public void testUpdateState_unrelatedIntent_ignored() {
        // Arrange
        when(mAlarmManager.getNextAlarmClock()).thenReturn(null);
        Condition condition = NoAlarmInTenMinutesCondition.create(mContext);
        assertTrue(condition.isMet());

        AlarmManager.AlarmClockInfo mockAlarm = mock(AlarmManager.AlarmClockInfo.class);
        long triggerTime = System.currentTimeMillis() + (4 * 60 * 1000);
        when(mockAlarm.getTriggerTime()).thenReturn(triggerTime);
        when(mAlarmManager.getNextAlarmClock()).thenReturn(mockAlarm);
        Intent unrelatedIntent = new Intent(Intent.ACTION_SCREEN_ON);

        // Act
        condition.updateState(unrelatedIntent);

        // Assert
        assertTrue("An unrelated intent should be ignored and not update internal state",
            condition.isMet());
    }
}
