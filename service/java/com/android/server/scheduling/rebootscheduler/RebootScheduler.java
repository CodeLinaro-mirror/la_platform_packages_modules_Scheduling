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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresFlag;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.OutcomeReceiver;
import android.os.SystemProperties;
import android.scheduling.AidlConverter;
import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.RebootWindow;
import android.scheduling.UnifiedRebootWindow;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.modules.utils.BackgroundThread;
import com.android.scheduling.flags.Flags;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Manages the scheduling and execution of system reboots.
 *
 * <p>This class contains the main implementation of the reboot scheduling service. It orchestrates
 * the overall reboot process by maintaining the state of all active reboot requests and scheduling
 * reboots to occur at an optimal time within the configured reboot window.
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public class RebootScheduler implements RebootEvaluationCoordinator.Callback {
    private static final String TAG = "RebootScheduler";

    private static final int DEFAULT_REBOOT_WINDOW_START_HOUR = 2;
    private static final int DEFAULT_REBOOT_WINDOW_END_HOUR = 4;
    private static final long REBOOT_PROCESS_MAX_DURATION_MILLIS = 20 * 60 * 1000;

    private static final String ACTION_REBOOT_EVALUATION =
            "com.android.server.scheduling.rebootscheduler.action.REBOOT_EVALUATION";

    private final Context mContext;
    private final PackageManager mPackageManager;
    private final AlarmManager mAlarmManager;
    private final Handler mMainThreadHandler = new Handler(Looper.getMainLooper());

    final RebootSchedulerDataStore mDataStore;
    final RebootRequestTracker mRequestTracker;
    private final Handler mBackgroundHandler;

    @GuardedBy("mRebootEvaluationSchedulingLock")
    private @Nullable Instant mEarliestRebootTime = null;

    @GuardedBy("mRebootEvaluationSchedulingLock")
    private @Nullable RebootWindowGroup mCurrentRebootGroup = null;

    private final RebootEvaluationCoordinator mRebootCoordinator;
    private final LskfPreparationMonitor mLskfPreparationMonitor;

    private final AtomicReference<RebootWindow> mRebootWindow;

    private final Object mRebootEvaluationSchedulingLock = new Object();

    public RebootScheduler(Context context) {
        this(
                context,
                new RebootWindow(
                        LocalTime.of(DEFAULT_REBOOT_WINDOW_START_HOUR, 0),
                        LocalTime.of(DEFAULT_REBOOT_WINDOW_END_HOUR, 0)),
                new RebootSchedulerDataStore(),
                BackgroundThread.getHandler(),
                new LskfPreparationMonitor(context),
                null);
    }

    @VisibleForTesting
    RebootScheduler(
            Context context,
            RebootWindow defaultRebootWindow,
            RebootSchedulerDataStore dataStore,
            Handler backgroundHandler,
            LskfPreparationMonitor lskfPreparationMonitor,
            @Nullable RebootEvaluationCoordinator rebootCoordinator) {
        mContext = context;
        mPackageManager = context.getPackageManager();
        mAlarmManager = context.getSystemService(AlarmManager.class);
        mRebootWindow = new AtomicReference<>(defaultRebootWindow);
        if (rebootCoordinator == null) {
            var injector =
                    new RebootEvaluationCoordinator.Injector(context, lskfPreparationMonitor);
            mRebootCoordinator =
                    new RebootEvaluationCoordinator(injector, mMainThreadHandler, this);
        } else {
            mRebootCoordinator = rebootCoordinator;
        }
        mDataStore = dataStore;
        mBackgroundHandler = backgroundHandler;
        mRequestTracker = new RebootRequestTracker(dataStore, backgroundHandler);
        mLskfPreparationMonitor = lskfPreparationMonitor;
    }

    /**
     * Initializes the reboot scheduler during system startup by restoring the persisted unified
     * reboot window, loading requests from disk according to the boot lifecycle, registering
     * receivers, and scheduling reboot evaluations.
     */
    public void onStart() {
        registerRebootEvaluationReceiver();

        mBackgroundHandler.post(
                () -> {
                    try {
                        RebootWindow persistedWindow = mDataStore.readUnifiedRebootWindowSync();
                        if (persistedWindow != null) {
                            mRebootWindow.set(persistedWindow);
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Failed to read persisted unified reboot window on start", e);
                    }
                });

        OutcomeReceiver<Void, Exception> receiver =
                new OutcomeReceiver<Void, Exception>() {
                    @Override
                    public void onResult(Void result) {
                        synchronized (mRebootEvaluationSchedulingLock) {
                            rescheduleNextRebootEvaluation();
                        }
                    }

                    @Override
                    public void onError(@NonNull Exception e) {
                        Log.e(TAG, "Failed to initialize reboot requests on start", e);
                    }
                };

        if (isSoftReboot()) {
            mRequestTracker.loadRequests(receiver);
        } else {
            mRequestTracker.clearRequests(receiver);
        }
    }

    /**
     * @return the current unified reboot window in AIDL format.
     */
    public UnifiedRebootWindow getUnifiedRebootWindow() {
        return AidlConverter.toUnifiedRebootWindow(mRebootWindow.get());
    }

    /**
     * Sets the unified reboot window using AIDL format.
     *
     * @param window the new reboot window in AIDL format
     */
    public void setUnifiedRebootWindow(UnifiedRebootWindow window) {
        enforcePermissionsForRebootWindowChange();

        Log.i(TAG, "Setting unified reboot window to " + window);
        withCleanCallingIdentity(
                () -> {
                    RebootWindow rebootWindow;
                    try {
                        rebootWindow = AidlConverter.toRebootWindow(window);
                    } catch (IllegalArgumentException e) {
                        Log.e(TAG, "Failed to convert unified reboot window: " + window, e);
                        return;
                    }
                    mBackgroundHandler.post(
                            () -> {
                                try {
                                    mDataStore.updateUnifiedRebootWindowSync(rebootWindow);
                                    mRebootWindow.set(rebootWindow);
                                    synchronized (mRebootEvaluationSchedulingLock) {
                                        rescheduleNextRebootEvaluation();
                                    }
                                } catch (Exception e) {
                                    Log.e(TAG, "Failed to persist unified reboot window", e);
                                }
                            });
                });
    }

    /**
     * Schedules a new reboot request or overrides an existing one for the same client.
     *
     * @param request the {@link RebootRequest} containing the client's reboot preferences
     */
    public void scheduleReboot(RebootRequest request) {
        enforcePermissionsForRebootScheduling();
        enforcePackageValidity(request.clientId.packageName);

        scheduleRebootInternal(request);
    }

    /**
     * Cancels an active reboot request for a specific client.
     *
     * @param clientId the identifier of the client whose request should be cancelled
     */
    public void cancelReboot(RebootClientId clientId) {
        enforcePermissionsForRebootScheduling();
        enforcePackageValidity(clientId.packageName);

        cancelRebootInternal(clientId);
    }

    /**
     * Retrieves the active reboot request for a specific client.
     *
     * @param clientId the identifier of the client whose request should be retrieved
     * @return the {@link RebootRequest} associated with the client, or null if none exists
     */
    public @Nullable RebootRequest getScheduledReboot(RebootClientId clientId) {
        enforcePermissionsForRebootScheduling();
        enforcePackageValidity(clientId.packageName);

        return getScheduledRebootInternal(clientId);
    }

    /**
     * Schedules a new reboot request or overrides an existing one for the same client.
     *
     * <p><b>Warning:</b> This method does not check caller permissions or package validity and is
     * meant only for internal usage.
     *
     * @param request the {@link RebootRequest} containing the client's reboot preferences
     */
    void scheduleRebootInternal(RebootRequest request) {
        setupRebootRequest(request);

        Log.i(TAG, "Client " + request.clientId + " is requesting a reboot " + request);
        withCleanCallingIdentity(
                () -> {
                    mRequestTracker.addRequest(
                            request,
                            new OutcomeReceiver<Void, Exception>() {
                                @Override
                                public void onResult(Void result) {
                                    synchronized (mRebootEvaluationSchedulingLock) {
                                        rescheduleNextRebootEvaluation();
                                    }
                                }

                                @Override
                                public void onError(@NonNull Exception e) {
                                    Log.e(
                                            TAG,
                                            "Failed to persist reboot request for client "
                                                    + request.clientId,
                                            e);
                                }
                            });
                });
    }

    /**
     * Cancels an active reboot request for a specific client.
     *
     * <p><b>Warning:</b> This method does not check caller permissions or package validity and is
     * meant only for internal usage.
     *
     * @param clientId the identifier of the client whose request should be cancelled
     */
    void cancelRebootInternal(RebootClientId clientId) {
        setupClientId(clientId);

        Log.i(TAG, "Client " + clientId + " is cancelling its request");
        withCleanCallingIdentity(
                () -> {
                    mRequestTracker.removeRequest(
                            clientId,
                            new OutcomeReceiver<Void, Exception>() {
                                @Override
                                public void onResult(Void result) {
                                    synchronized (mRebootEvaluationSchedulingLock) {
                                        rescheduleNextRebootEvaluation();
                                    }
                                }

                                @Override
                                public void onError(@NonNull Exception e) {
                                    Log.e(
                                            TAG,
                                            "Failed to persist cancel reboot request for client "
                                                    + clientId,
                                            e);
                                }
                            });
                });
    }

    /**
     * Retrieves the active reboot request for a specific client.
     *
     * <p><b>Warning:</b> This method does not check caller permissions or package validity and is
     * meant only for internal usage.
     *
     * @param clientId the identifier of the client whose request should be retrieved
     * @return the {@link RebootRequest} associated with the client, or null if none exists
     */
    @Nullable
    RebootRequest getScheduledRebootInternal(RebootClientId clientId) {
        setupClientId(clientId);

        synchronized (mRebootEvaluationSchedulingLock) {
            return mRequestTracker.getClientRequest(clientId);
        }
    }

    @GuardedBy("mRebootEvaluationSchedulingLock")
    private void rescheduleNextRebootEvaluation() {
        RebootWindowGroup rebootGroup =
                mRequestTracker.findEarliestRebootWindowGroup(
                        mRebootWindow.get(), getDeviceCurrentZoneId(), getEarliestRebootTime());

        cancelPreviousRebootEvaluation();
        mCurrentRebootGroup = null;
        if (rebootGroup == null) {
            Log.i(TAG, "No window reboot request in pending, no reboot evaluation scheduled");
            return;
        }

        mLskfPreparationMonitor.launchPreparationIfNeeded();
        mCurrentRebootGroup = rebootGroup;

        long evaluationTimeMillis = genRandomRebootTimeMillis(rebootGroup.getTimeInterval());
        Log.i(TAG, "Scheduling reboot for " + evaluationTimeMillis + " UTC time");
        scheduleRebootEvaluationAt(evaluationTimeMillis);
    }

    private void onRebootEvaluation() {
        LocalTime currentLocalTime = getCurrentLocalTime();
        if (!RebootTimeUtils.isTimeInRebootWindow(currentLocalTime, mRebootWindow.get())) {
            Log.w(TAG, "Reboot evaluation was triggered outside of the reboot window");
            synchronized (mRebootEvaluationSchedulingLock) {
                rescheduleNextRebootEvaluation();
            }
            return;
        }

        try {
            if (mRebootCoordinator.isExecuting()) {
                Log.w(
                        TAG,
                        "Reboot coordinator is already executing cannot launch another execution");
                return;
            }
            List<RebootRequest> requests;
            synchronized (mRebootEvaluationSchedulingLock) {
                requests = mRequestTracker.getAllRebootRequests();
            }
            mRebootCoordinator.launch(requests);
        } catch (Exception exception) {
            Log.e(TAG, "Failed to launch reboot coordination", exception);
        }
    }

    @Override
    public void onRebootFailed(@RebootEvaluationCoordinator.FailureReason int reason) {
        Log.w(TAG, "Reboot evaluation failed with the error code: " + reason);
        synchronized (mRebootEvaluationSchedulingLock) {
            if (mCurrentRebootGroup != null) {
                setEarliestRebootTime(mCurrentRebootGroup.getTimeInterval().getEndTime());
            }
            rescheduleNextRebootEvaluation();
        }
    }

    @GuardedBy("mRebootEvaluationSchedulingLock")
    private void setEarliestRebootTime(@Nullable Instant earliestRebootTime) {
        mEarliestRebootTime = earliestRebootTime;
    }

    @GuardedBy("mRebootEvaluationSchedulingLock")
    private Instant getEarliestRebootTime() {
        Instant earliestRebootTime = Instant.now();
        if (mEarliestRebootTime != null && mEarliestRebootTime.isAfter(earliestRebootTime)) {
            earliestRebootTime = mEarliestRebootTime;
        }
        return earliestRebootTime;
    }

    @GuardedBy("mRebootEvaluationSchedulingLock")
    private void scheduleRebootEvaluationAt(long timestampMillis) {
        mAlarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, timestampMillis, createRebootEvaluationPendingIntent());
    }

    @GuardedBy("mRebootEvaluationSchedulingLock")
    private void cancelPreviousRebootEvaluation() {
        mAlarmManager.cancel(createRebootEvaluationPendingIntent());
    }

    private void registerRebootEvaluationReceiver() {
        BroadcastReceiver receiver =
                new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context context, Intent intent) {
                        onRebootEvaluation();
                    }
                };
        mContext.registerReceiver(
                receiver,
                new IntentFilter(ACTION_REBOOT_EVALUATION),
                Context.RECEIVER_NOT_EXPORTED);
    }

    private PendingIntent createRebootEvaluationPendingIntent() {
        Intent intent = new Intent(ACTION_REBOOT_EVALUATION);
        intent.setPackage(mContext.getPackageName());
        return PendingIntent.getBroadcast(mContext, 0, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    @VisibleForTesting
    void enforcePermissionsForRebootScheduling() {
        if (mContext.checkCallingOrSelfPermission(android.Manifest.permission.REBOOT)
                != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException(
                    "Caller must have "
                            + android.Manifest.permission.REBOOT
                            + " for scheduling a reboot.");
        }
    }

    @VisibleForTesting
    void enforcePermissionsForRebootWindowChange() {
        // TODO: After ag/41302207 is integrated change the enforced permission to
        // `android.Manifest.permission.WRITE_SECURE_SETTINGS`
        if (mContext.checkCallingOrSelfPermission(android.Manifest.permission.REBOOT)
                != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException(
                    "Caller must have "
                            + android.Manifest.permission.REBOOT
                            + " for changing the reboot window.");
        }
    }

    @VisibleForTesting
    void enforcePackageValidity(String packageName) {
        int callingUid = Binder.getCallingUid();

        int packageUid;
        try {
            packageUid = mPackageManager.getPackageUid(packageName, 0);
        } catch (PackageManager.NameNotFoundException e) {
            throw new SecurityException("Package " + packageName + " not found", e);
        }

        if (packageUid != callingUid) {
            throw new SecurityException(
                    "Package " + packageName + " does not belong to calling UID " + callingUid);
        }
    }

    private void setupRebootRequest(RebootRequest request) {
        setupClientId(request.clientId);
        /* The timestamp is set on the system service side, any value written on the client will be
        ignored and overridden. */
        request.timestampSeconds = getCurrentTimestampSeconds();
    }

    private void setupClientId(RebootClientId clientId) {
        clientId.uid = Binder.getCallingUid();
    }

    private void withCleanCallingIdentity(Runnable operation) {
        final long clientIdToken = Binder.clearCallingIdentity();
        try {
            operation.run();
        } finally {
            Binder.restoreCallingIdentity(clientIdToken);
        }
    }

    private long genRandomRebootTimeMillis(RebootWindowGroup.UtcTimeInterval timeInterval) {
        long startTimeMillis = timeInterval.getStartTime().toEpochMilli();
        long endTimeMillis = timeInterval.getEndTime().toEpochMilli();
        long availableDurationMillis =
                endTimeMillis - startTimeMillis - REBOOT_PROCESS_MAX_DURATION_MILLIS;

        long evaluationTimeMillis = startTimeMillis;
        if (availableDurationMillis > 0) {
            evaluationTimeMillis += ThreadLocalRandom.current().nextLong(availableDurationMillis);
        }

        return evaluationTimeMillis;
    }

    private static long getCurrentTimestampSeconds() {
        return System.currentTimeMillis() / 1000;
    }

    private static LocalTime getCurrentLocalTime() {
        return Instant.now().atZone(getDeviceCurrentZoneId()).toLocalTime();
    }

    private static ZoneId getDeviceCurrentZoneId() {
        return ZoneId.systemDefault();
    }

    @VisibleForTesting
    static boolean isSoftReboot() {
        return SystemProperties.getBoolean("sys.boot_completed", false);
    }
}
