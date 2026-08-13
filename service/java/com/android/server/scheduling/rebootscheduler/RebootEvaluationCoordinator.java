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
package com.android.server.scheduling.rebootscheduler;

import static java.lang.annotation.RetentionPolicy.SOURCE;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresFlag;
import android.content.Context;
import android.os.Handler;
import android.os.PowerManager;
import android.os.RecoverySystem;
import android.scheduling.IRebootSchedulerListener;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestMechanism;
import android.telephony.TelephonyManager;
import android.util.Log;

import com.android.internal.util.Preconditions;
import com.android.scheduling.flags.Flags;
import com.android.server.scheduling.rebootscheduler.condition.Engine;
import com.android.server.scheduling.rebootscheduler.connection.OneShotServiceCall;
import com.android.server.scheduling.rebootscheduler.connection.RebootListenerCallsFactory;
import com.android.server.scheduling.rebootscheduler.connection.RebootListenerCallsFactory.PreparedRebootResult;
import com.android.server.scheduling.rebootscheduler.connection.SequentialServiceCallExecutor;

import java.io.IOException;
import java.lang.annotation.Retention;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Coordinates the evaluation and execution of reboot requests.
 *
 * <p>This class manages the lifecycle of a reboot operation, including checking pre-reboot
 * conditions, notifying clients about the upcoming reboot, waiting for user confirmation (if
 * applicable), and finally triggering the actual reboot mechanism (e.g., regular reboot or
 * resume-on-reboot).
 *
 * <p>During the reboot evaluation a partial wake lock will be kept. If the evaluation fails, {@link
 * Callback#onRebootFailed} will be called on the main thread. The wake lock will be released once
 * {@code onRebootFailed} finishes.
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
final class RebootEvaluationCoordinator {

    static final int FAILURE_REASON_NONE = 0;

    /** Failure due to an unexpected internal error. */
    static final int FAILURE_REASON_INTERNAL_ERROR = 1;

    /** Failure because the Lock Screen Knowledge Factor (LSKF) was not captured. */
    static final int FAILURE_REASON_NOT_CAPTURED_LSKF = 2;

    /** Failure during the execution of a resume-on-reboot request. */
    static final int FAILURE_REASON_RESUME_ON_REBOOT_FAILED = 3;

    /** Failure during the execution of a regular reboot request. */
    static final int FAILURE_REASON_REGULAR_REBOOT_FAILED = 4;

    /** Failure to properly notify clients about the upcoming reboot. */
    static final int FAILURE_REASON_CLIENT_NOTIFICATION_FAILED = 5;

    /** Failure dure to SIM-Pin replay error. */
    static final int FAILURE_REASON_SIM_PIN_REPLAY_FAILED = 6;

    /** Failure because pre-reboot conditions are not met. */
    static final int FAILURE_REASON_REBOOT_CONDITIONS_NOT_MET = 7;

    /** Denotes the reason for a reboot failure. */
    @Retention(SOURCE)
    @IntDef({
        FAILURE_REASON_NONE,
        FAILURE_REASON_INTERNAL_ERROR,
        FAILURE_REASON_NOT_CAPTURED_LSKF,
        FAILURE_REASON_RESUME_ON_REBOOT_FAILED,
        FAILURE_REASON_REGULAR_REBOOT_FAILED,
        FAILURE_REASON_CLIENT_NOTIFICATION_FAILED,
        FAILURE_REASON_SIM_PIN_REPLAY_FAILED,
        FAILURE_REASON_REBOOT_CONDITIONS_NOT_MET,
    })
    @interface FailureReason {}

    /** Callback interface for reporting the outcome of a reboot evaluation. */
    interface Callback {
        /**
         * Called when the reboot evaluation or execution fails.
         *
         * <p>This method will be called on the main thread. The partial wake lock kept during the
         * reboot evaluation will be released once this method finishes.
         *
         * @param reason The reason for the failure.
         */
        void onRebootFailed(@FailureReason int reason);
    }

    private static final String TAG = "RebootScheduler";

    private static final int STATE_STARTUP = 0;
    private static final int STATE_CONDITION_CHECK = 1;
    private static final int STATE_CLIENT_PREPARATION = 2;
    private static final int STATE_DIALOG_AWAIT = 3;
    private static final int STATE_REBOOT = 4;
    private static final int STATE_COMPLETED = 5;

    @Retention(SOURCE)
    @IntDef({
        STATE_STARTUP,
        STATE_CONDITION_CHECK,
        STATE_CLIENT_PREPARATION,
        STATE_DIALOG_AWAIT,
        STATE_REBOOT,
        STATE_COMPLETED,
    })
    private @interface State {}

    private final Injector mInjector;
    private final Handler mHandler;
    private @Nullable PowerManager.WakeLock mWakeLock = null;
    private final Callback mCallback;

    private final AtomicBoolean mExecuting = new AtomicBoolean(false);
    private @FailureReason int mFailureReason = FAILURE_REASON_NONE;

    private List<RebootRequest> mRequests;
    private int mPreRebootCallsFailedCount = 0;
    private int mSelectedRebootMechanism = RebootRequestMechanism.RESUME_ON_REBOOT;

    /** Dependency injector to allow for easier testing by abstracting away system interactions. */
    static class Injector {
        private static final String REBOOT_REASON = "Reboot performed by RebootScheduler";
        private static final String WAKE_LOCK_TAG = "RebootEvaluationCoordinator";
        // TODO(b/514667814): Refine timeout value
        private static final long WAKE_LOCK_TIMEOUT_MILLIS = 120_000;

        private final Context mContext;
        private final LskfPreparationMonitor mLskfMonitor;
        private final PowerManager mPowerManager;
        private final TelephonyManager mTelephonyManager;
        private final Engine mEngine;

        Injector(Context context, LskfPreparationMonitor lskfMonitor) {
            this(context, lskfMonitor, new Engine(context, requests -> {}));
        }

        Injector(Context context, LskfPreparationMonitor lskfMonitor, Engine engine) {
            mContext = context;
            mLskfMonitor = lskfMonitor;
            mPowerManager = context.getSystemService(PowerManager.class);
            mTelephonyManager = context.getSystemService(TelephonyManager.class);
            mEngine = engine;
        }

        /** Returns the context associated with this injector. */
        Context getContext() {
            return mContext;
        }

        /** Creates a partial wake lock to keep the device awake during reboot evaluation. */
        PowerManager.WakeLock createWakeLock() {
            return mPowerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG);
        }

        /** Returns the maximum duration, in milliseconds, that the wake lock should be held. */
        long getWakeLockTimeoutMillis() {
            return WAKE_LOCK_TIMEOUT_MILLIS;
        }

        LskfPreparationMonitor getLsfkMonitor() {
            return mLskfMonitor;
        }

        TelephonyManager getTelephonyManager() {
            return mTelephonyManager;
        }

        Engine getEngine() {
            return mEngine;
        }

        /**
         * Executes a standard device reboot. If the operation succeeds the execution will stop
         * here.
         *
         * <p>Clears any pending unattended update state before triggering the reboot via the power
         * manager.
         */
        void performRegularReboot() {
            try {
                RecoverySystem.clearPrepareForUnattendedUpdate(mContext);
                mPowerManager.reboot(REBOOT_REASON);
            } catch (IOException exception) {
                Log.e(TAG, "Failed to clear prepared resume on reboot", exception);
            } catch (UnsupportedOperationException exception) {
                Log.e(TAG, "Failed to perform regular reboot", exception);
            }
        }

        /**
         * Executes a resume-on-reboot operation. If the operation succeeds the execution will stop
         * here.
         *
         * @return The {@link RecoverySystem#ResumeOnRebootRebootErrorCode} error code in case the
         *     operation fails.
         */
        int performResumeOnReboot() {
            try {
                // TODO: Add handling for cases where a client may have switched the A/B slots
                return RecoverySystem.rebootAndApply(mContext, REBOOT_REASON, false);
            } catch (IOException exception) {
                Log.e(TAG, "Failed to perform resume on reboot", exception);
                return RecoverySystem.RESUME_ON_REBOOT_REBOOT_ERROR_UNSPECIFIED;
            }
        }

        /**
         * Creates a one-shot service call to notify a client about a prepared reboot.
         *
         * @param request The reboot request containing the client information.
         * @return A {@link OneShotServiceCall} configured to notify the specific client.
         */
        OneShotServiceCall<IRebootSchedulerListener, PreparedRebootResult> createPreparedRebootCall(
                RebootRequest request) {
            return RebootListenerCallsFactory.createPreparedRebootCall(mContext, request.clientId);
        }
    }

    RebootEvaluationCoordinator(Injector injector, Handler handler, Callback callback) {
        mInjector = injector;
        mHandler = handler;
        mCallback = callback;
    }

    /**
     * Starts the reboot evaluation and execution process for the given requests.
     *
     * @param requests The list of reboot requests to evaluate.
     * @throws IllegalStateException if a reboot evaluation is already in progress.
     * @throws IllegalArgumentException if {@link requests} are null or empty.
     */
    void launch(@NonNull List<RebootRequest> requests) {
        if (mExecuting.getAndSet(true)) {
            throw new IllegalStateException("RebootEvaluationCoordinator is already running");
        }

        if (requests == null || requests.isEmpty()) {
            throw new IllegalArgumentException("Passed requests are null or empty");
        }
        handleStartup(requests);
    }

    /**
     * Returns whether a reboot evaluation is currently in progress.
     *
     * @return true if currently executing, false otherwise.
     */
    boolean isExecuting() {
        return mExecuting.get();
    }

    private void transitionToState(@State int state) {
        Preconditions.checkArgument(
                state != STATE_STARTUP,
                "Transitioning to startup state is allowed only on launching");
        mHandler.post(
                () -> {
                    switch (state) {
                        case STATE_CONDITION_CHECK -> handleConditionCheck();
                        case STATE_CLIENT_PREPARATION -> handleClientPreparation();
                        case STATE_DIALOG_AWAIT -> handleDialogAwait();
                        case STATE_REBOOT -> handleReboot();
                        case STATE_COMPLETED -> handleComplete();
                    }
                });
    }

    private void transitionToComplete(@FailureReason int failureReason) {
        mFailureReason = failureReason;
        transitionToState(STATE_COMPLETED);
    }

    private void handleStartup(List<RebootRequest> requests) {
        Log.i(TAG, "Starting up the reboot evaluation");

        getWakeLock().acquire(mInjector.getWakeLockTimeoutMillis());
        mRequests = requests;
        mFailureReason = FAILURE_REASON_NONE;

        int mechanism = RebootRequestMechanism.RESUME_ON_REBOOT;
        if (isAnyRegularRebootRequested()) {
            Log.d(TAG, "Selected regular reboot mechanism due to an explicit request");
            mechanism = RebootRequestMechanism.REGULAR_REBOOT;
        } else if (!mInjector.getLsfkMonitor().isResumeOnRebootNecessary()) {
            Log.d(
                    TAG,
                    "Selected regular reboot mechanism because resume-on-reboot is not necessary");
            mechanism = RebootRequestMechanism.REGULAR_REBOOT;
        }

        mSelectedRebootMechanism = mechanism;
        transitionToState(STATE_CONDITION_CHECK);
    }

    private void handleConditionCheck() {
        Log.i(TAG, "Checking pre-reboot conditions");

        if (mSelectedRebootMechanism == RebootRequestMechanism.RESUME_ON_REBOOT
                && !mInjector.getLsfkMonitor().isLsfkPrepared()) {
            transitionToComplete(FAILURE_REASON_NOT_CAPTURED_LSKF);
            return;
        }

        Set<RebootRequest> eligibleRequests =
                mInjector.getEngine().filterEligibleRequests(mRequests);
        if (eligibleRequests.isEmpty()) {
            transitionToComplete(FAILURE_REASON_REBOOT_CONDITIONS_NOT_MET);
            return;
        }

        mRequests = new ArrayList<>(eligibleRequests);
        transitionToState(STATE_CLIENT_PREPARATION);
    }

    private void handleClientPreparation() {
        var preparedRebootCalls = filterAndCreatePreparedRebootCalls(mRequests);

        if (preparedRebootCalls.isEmpty()) {
            transitionToState(STATE_DIALOG_AWAIT);
            return;
        }

        Log.i(TAG, "Notifying clients about prepared reboot");
        mPreRebootCallsFailedCount = 0;
        SequentialServiceCallExecutor.Callback<PreparedRebootResult> callback =
                new SequentialServiceCallExecutor.Callback<>() {
                    @Override
                    public boolean onServiceCallSuccess(
                            int index, @Nullable PreparedRebootResult result) {

                        if (!result.isSuccessful()) {
                            Log.w(
                                    TAG,
                                    String.format(
                                            "Client %s failed to prepare because: %s",
                                            preparedRebootCalls.get(index), result.getFailure()));
                            mPreRebootCallsFailedCount++;
                        }
                        return true;
                    }

                    @Override
                    public boolean onServiceCallFailed(
                            int index, @OneShotServiceCall.FailureType int failure) {

                        Log.e(
                                TAG,
                                String.format(
                                        "Failed to connect to %s because of the failure %d",
                                        preparedRebootCalls.get(index), failure));
                        mPreRebootCallsFailedCount++;
                        return true;
                    }

                    @Override
                    public void onSequenceCompleted() {
                        if (mPreRebootCallsFailedCount < preparedRebootCalls.size()) {
                            transitionToState(STATE_DIALOG_AWAIT);
                        } else {
                            transitionToComplete(FAILURE_REASON_CLIENT_NOTIFICATION_FAILED);
                        }
                    }
                };

        SequentialServiceCallExecutor<IRebootSchedulerListener, PreparedRebootResult> executor =
                new SequentialServiceCallExecutor<>(preparedRebootCalls, callback);
        executor.executeAll();
    }

    private void handleDialogAwait() {
        // TODO(b/509467883): Add reboot timer dialogue awaiting logic
        transitionToState(STATE_REBOOT);
    }

    private void handleReboot() {
        if (!prepareSimPinReplayIfPossible()) {
            transitionToComplete(FAILURE_REASON_SIM_PIN_REPLAY_FAILED);
            return;
        }

        @FailureReason
        int failureReason =
                switch (mSelectedRebootMechanism) {
                    case RebootRequestMechanism.REGULAR_REBOOT -> performRegularReboot();
                    case RebootRequestMechanism.RESUME_ON_REBOOT -> performResumeOnReboot();
                    default -> {
                        Log.e(TAG, "Invalid reboot mechanism passed: " + mSelectedRebootMechanism);
                        yield FAILURE_REASON_INTERNAL_ERROR;
                    }
                };

        transitionToComplete(failureReason);
    }

    private void handleComplete() {
        try {
            mCallback.onRebootFailed(mFailureReason);
        } catch (Exception exception) {
            Log.e(TAG, "Exception occurred while calling the reboot failed callback", exception);
        } finally {
            getWakeLock().release();
            mExecuting.set(false);
        }
    }

    private @FailureReason int performRegularReboot() {
        Log.i(TAG, "Performing regular reboot");
        mInjector.performRegularReboot();
        return FAILURE_REASON_REGULAR_REBOOT_FAILED;
    }

    private @FailureReason int performResumeOnReboot() {
        Log.i(TAG, "Performing resume on reboot");

        if (!mInjector.getLsfkMonitor().isLsfkPrepared()) {
            return FAILURE_REASON_NOT_CAPTURED_LSKF;
        }

        return switch (mInjector.performResumeOnReboot()) {
            case RecoverySystem.RESUME_ON_REBOOT_REBOOT_ERROR_LSKF_NOT_CAPTURED -> {
                yield FAILURE_REASON_NOT_CAPTURED_LSKF;
            }
            default -> {
                yield FAILURE_REASON_RESUME_ON_REBOOT_FAILED;
            }
        };
    }

    private boolean prepareSimPinReplayIfPossible() {
        Log.i(TAG, "Preparing sim-pin replay");
        try {
            int result = mInjector.getTelephonyManager().prepareForUnattendedReboot();
            return result == TelephonyManager.PREPARE_UNATTENDED_REBOOT_SUCCESS;
        } catch (UnsupportedOperationException exception) {
            Log.d(TAG, "Sim-pin replay operation failed because it's not supported");
            return true;
        }
    }

    private PowerManager.WakeLock getWakeLock() {
        if (mWakeLock == null) {
            mWakeLock = mInjector.createWakeLock();
            mWakeLock.setReferenceCounted(false);
        }
        return mWakeLock;
    }

    private List<OneShotServiceCall<IRebootSchedulerListener, PreparedRebootResult>>
            filterAndCreatePreparedRebootCalls(List<RebootRequest> requests) {

        return requests.stream()
                .filter((request) -> request.requiresPreRebootNotification)
                .map(mInjector::createPreparedRebootCall)
                .collect(Collectors.toList());
    }

    private boolean isAnyRegularRebootRequested() {
        return mRequests.stream()
                .anyMatch(r -> r.mechanism == RebootRequestMechanism.REGULAR_REBOOT);
    }
}
