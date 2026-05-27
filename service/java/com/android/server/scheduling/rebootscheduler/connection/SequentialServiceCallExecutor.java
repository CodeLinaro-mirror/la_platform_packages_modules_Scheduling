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
package com.android.server.scheduling.rebootscheduler.connection;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresFlag;

import com.android.scheduling.flags.Flags;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Executes a sequence of {@link OneShotServiceCall} instances one after the other.
 *
 * <p>Each call outcome notifies the callback via {@link Callback#onServiceCallSuccess} or {@link
 * Callback#onServiceCallFailed}. If the callback returns true, the execution continues to the next
 * call; otherwise, it stops. Upon completion of sequence execution, the callback is notified via
 * {@link Callback#onSequenceCompleted}.
 *
 * @param <S> the type of the service interface for the calls
 * @param <R> the type of the result returned by each call
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_INTERNAL_IMPLEMENTATION)
public class SequentialServiceCallExecutor<S, R> {

    private final List<? extends OneShotServiceCall<S, R>> mServiceCalls;
    private final Callback<R> mCallback;
    private final AtomicBoolean mExecuted = new AtomicBoolean(false);
    private int mCurrentIndex = 0;

    /**
     * Callback interface to receive the outcome of the sequential execution.
     *
     * @param <R> the type of the result produced by the service calls
     */
    public interface Callback<R> {
        /**
         * Called when a service call in the sequence has completed successfully.
         *
         * @param index the index of the service call that succeeded
         * @param result the result returned by the service call
         * @return true to continue execution with the next call, false to stop
         */
        boolean onServiceCallSuccess(int index, @Nullable R result);

        /**
         * Called when a service call in the sequence fails.
         *
         * @param index the index of the service call that failed
         * @param failure the type of failure that occurred
         * @return true to continue execution with the next call, false to stop
         */
        boolean onServiceCallFailed(int index, @OneShotServiceCall.FailureType int failure);

        /** Called when all service calls in the sequence have completed. */
        void onSequenceCompleted();
    }

    /**
     * Creates a new executor for the given sequence of service calls.
     *
     * @param serviceCalls the list of service calls to execute sequentially
     * @param callback the callback to be notified of the sequence's outcome
     */
    public SequentialServiceCallExecutor(
            @NonNull List<? extends OneShotServiceCall<S, R>> serviceCalls,
            @NonNull Callback<R> callback) {
        mServiceCalls = serviceCalls;
        mCallback = callback;
    }

    /**
     * Starts the sequential execution of the service calls.
     *
     * <p>This method can only be called once.
     *
     * @throws IllegalStateException if called more than once
     */
    public void executeAll() {
        if (mExecuted.getAndSet(true)) {
            throw new IllegalStateException("Execute all can be called only once");
        }

        if (mServiceCalls == null || mServiceCalls.isEmpty()) {
            mCallback.onSequenceCompleted();
            return;
        }
        mCurrentIndex = 0;
        executeNext();
    }

    private void executeNext() {
        if (mCurrentIndex >= mServiceCalls.size()) {
            mCallback.onSequenceCompleted();
            return;
        }

        OneShotServiceCall<S, R> serviceCall = mServiceCalls.get(mCurrentIndex);
        serviceCall.execute(this::onRemoteCallFinished);
    }

    private void onRemoteCallFinished(
            @Nullable R result, @OneShotServiceCall.FailureType int failure) {
        if (failure != OneShotServiceCall.FAILURE_TYPE_NONE) {
            if (mCallback.onServiceCallFailed(mCurrentIndex, failure)) {
                mCurrentIndex++;
                executeNext();
            } else {
                mCallback.onSequenceCompleted();
            }
        } else {
            if (mCallback.onServiceCallSuccess(mCurrentIndex, result)) {
                mCurrentIndex++;
                executeNext();
            } else {
                mCallback.onSequenceCompleted();
            }
        }
    }
}
