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
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.PowerManager;

import com.android.scheduling.flags.Flags;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Condition to check if the device is currently idle. */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public class DeviceIdleCondition implements Condition {

    private static final List<String> INTENT_ACTIONS = List.of(
            Intent.ACTION_SCREEN_ON,
            Intent.ACTION_SCREEN_OFF,
            PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED);

    private final PowerManager mPowerManager;
    private final AudioManager mAudioManager;
    private final AtomicBoolean mIsAudioPlaybackActive;
    private final AtomicBoolean mIsIdle;

    private final AudioManager.AudioPlaybackCallback mAudioPlaybackCallback =
            new AudioManager.AudioPlaybackCallback() {
                @Override
                public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
                    boolean isActive = false;
                    if (configs != null) {
                        for (AudioPlaybackConfiguration config : configs) {
                            if (config.isActive()) {
                                isActive = true;
                                break;
                            }
                        }
                    }
                    mIsAudioPlaybackActive.set(isActive);
                    mIsIdle.set(evaluateIdleState());
                }
            };

    private DeviceIdleCondition(PowerManager powerManager, AudioManager audioManager) {
        mPowerManager = powerManager;
        mAudioManager = audioManager;
        mIsAudioPlaybackActive = new AtomicBoolean(
                mAudioManager != null && mAudioManager.isMusicActive());
        mIsIdle = new AtomicBoolean(evaluateIdleState());
        if (mAudioManager != null) {
            mAudioManager.registerAudioPlaybackCallback(mAudioPlaybackCallback, null);
        }
    }

    /**
     * Factory method to create a new DeviceIdleCondition.
     */
    public static Condition create(Context context) {
        PowerManager powerManager = context.getSystemService(PowerManager.class);
        AudioManager audioManager = context.getSystemService(AudioManager.class);
        return new DeviceIdleCondition(powerManager, audioManager);
    }

    private boolean evaluateIdleState() {
        boolean isUiIdle = mPowerManager == null
                || mPowerManager.isDeviceIdleMode()
                || !mPowerManager.isInteractive();

        return isUiIdle && !mIsAudioPlaybackActive.get();
    }

    @Override
    public boolean isMet() {
        return mIsIdle.get();
    }

    @Override
    public List<String> getIntentActions() {
        return INTENT_ACTIONS;
    }

    @Override
    public void updateState(Intent intent) {
        if (intent != null && getIntentActions().contains(intent.getAction())) {
            mIsIdle.set(evaluateIdleState());
        }
    }

    @Override
    public ConditionIdentifier getId() {
        return ConditionIdentifier.DEVICE_IDLE;
    }
}
