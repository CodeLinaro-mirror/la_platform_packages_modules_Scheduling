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
import android.app.AlarmManager;
import android.content.Context;
import android.content.Intent;

import com.android.scheduling.flags.Flags;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Condition to check if there is no alarm set in the next 10 minutes. */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public class NoAlarmInTenMinutesCondition implements Condition {

    private static final List<String> INTENT_ACTIONS = List.of(
            AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);

    private static final long ALARM_BUFFER_MS = 10 * 60 * 1000; // 10 minutes

    private final AlarmManager mAlarmManager;

    private final AtomicBoolean mNoAlarmInTenMinutes;

    private NoAlarmInTenMinutesCondition(AlarmManager alarmManager) {
        mAlarmManager = alarmManager;
        mNoAlarmInTenMinutes = new AtomicBoolean(evaluateAlarmState());
    }

    /**
     * Factory method to create a new NoAlarmInTenMinutesCondition.
     */
    public static Condition create(Context context) {
        AlarmManager alarmManager = context.getSystemService(AlarmManager.class);
        return new NoAlarmInTenMinutesCondition(alarmManager);
    }

    private boolean evaluateAlarmState() {
        if (mAlarmManager == null) {
            return true;
        }
        AlarmManager.AlarmClockInfo nextAlarm = mAlarmManager.getNextAlarmClock();
        if (nextAlarm == null) {
            return true;
        }
        long triggerTime = nextAlarm.getTriggerTime();
        long now = System.currentTimeMillis();
        return (triggerTime - now) >= ALARM_BUFFER_MS;
    }

    @Override
    public boolean isMet() {
        return mNoAlarmInTenMinutes.get();
    }

    @Override
    public List<String> getIntentActions() {
        return INTENT_ACTIONS;
    }

    @Override
    public void updateState(Intent intent) {
        if (AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED.equals(intent.getAction())) {
            mNoAlarmInTenMinutes.set(evaluateAlarmState());
        }
    }

    @Override
    public ConditionIdentifier getId() {
        return ConditionIdentifier.NO_ALARM_IN_TEN_MINUTES;
    }
}
