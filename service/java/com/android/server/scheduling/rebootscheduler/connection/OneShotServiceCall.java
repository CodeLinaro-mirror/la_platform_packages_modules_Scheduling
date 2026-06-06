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

import static java.lang.annotation.RetentionPolicy.SOURCE;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresFlag;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.DeadObjectException;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;

import com.android.scheduling.flags.Flags;

import java.lang.annotation.Retention;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * An abstract helper class to perform a one-shot asynchronous call to a bound service.
 *
 * <p>This class handles binding to the service, executing a specified remote method, receiving the
 * result via a callback, and automatically unbinding from the service. It also handles timeouts,
 * disconnections, and prevents multiple executions of the same instance.
 *
 * @param <S> the type of the service interface
 * @param <R> the type of the result returned by the remote method
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_INTERNAL_IMPLEMENTATION)
public abstract class OneShotServiceCall<S, R> {
    private static final String TAG = "OneShotServiceCall";
    // TODO(b/514667814): Refine timeout value
    private static final long DEFAULT_TIMEOUT_MILLIS = 10_000; // 10 seconds

    protected final Context mContext;
    private final Handler mHandler;
    private final long mTimeoutMillis;
    private @Nullable Callback<R> mCallback;

    private boolean mBound = false;
    private final AtomicBoolean mExecuting = new AtomicBoolean(false);
    private final AtomicBoolean mFinished = new AtomicBoolean(false);

    public static final int FAILURE_TYPE_NONE = 0;
    public static final int FAILURE_TYPE_UNKNOWN = 1;
    public static final int FAILURE_TYPE_DISCONNECTED = 2;
    public static final int FAILURE_TYPE_UNAUTHORIZED = 3;
    public static final int FAILURE_TYPE_TIMEOUT = 4;

    /** Defines the types of failures that can occur during the service call. */
    @Retention(SOURCE)
    @IntDef({
        FAILURE_TYPE_NONE,
        FAILURE_TYPE_UNKNOWN,
        FAILURE_TYPE_DISCONNECTED,
        FAILURE_TYPE_UNAUTHORIZED,
        FAILURE_TYPE_TIMEOUT,
    })
    public @interface FailureType {}

    /**
     * Callback interface to receive the result of the service call.
     *
     * @param <R> the type of the result
     */
    public interface Callback<R> {
        /**
         * Called when the service call finishes either successfully or with a failure.
         *
         * @param result the result of the remote call, or null if it failed
         * @param failure the type of failure that occurred, or {@link #FAILURE_TYPE_NONE} on
         *     success
         */
        void onFinished(@Nullable R result, @FailureType int failure);
    }

    /**
     * Creates a new one-shot service call with the default timeout.
     *
     * @param context the context used to bind to the service
     */
    public OneShotServiceCall(Context context) {
        this(context, DEFAULT_TIMEOUT_MILLIS);
    }

    /**
     * Creates a new one-shot service call with a custom timeout.
     *
     * @param context the context used to bind to the service
     * @param timeoutMillis the maximum time to wait for the call to finish, in milliseconds
     */
    public OneShotServiceCall(Context context, long timeoutMillis) {
        mContext = context;
        mHandler = new Handler(Looper.getMainLooper());
        mTimeoutMillis = timeoutMillis;
    }

    /**
     * Starts the execution of the service call.
     *
     * <p>This method binds to the service and invokes the remote method. It can only be called
     * once.
     *
     * @param callback the callback to be invoked when the call finishes
     * @throws IllegalStateException if called more than once
     */
    public final void execute(Callback<R> callback) {
        if (mExecuting.getAndSet(true)) {
            throw new IllegalStateException("Execute can be called only once");
        }
        mCallback = callback;

        ComponentName component = getServiceComponentName();
        if (component == null) {
            finish(null, FAILURE_TYPE_UNAUTHORIZED);
            return;
        }

        Intent intent = new Intent();
        intent.setComponent(component);

        mBound =
                mContext.bindService(
                        intent, mConnection, Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT);
        if (mBound) {
            mHandler.postDelayed(this::onExecutionTimeout, mTimeoutMillis);
        } else {
            finish(null, FAILURE_TYPE_UNAUTHORIZED);
        }
    }

    /**
     * Invokes the specific remote method on the bound service.
     *
     * @param service the interface of the bound service
     * @param finishCallback a callback to be invoked by the subclass when the remote method
     *     provides a result
     * @throws RemoteException if the remote method call fails
     */
    protected abstract void invokeRemoteMethod(S service, Consumer<R> finishCallback)
            throws RemoteException;

    /**
     * Provides the component name of the service to bind to.
     *
     * @return the {@link ComponentName} of the service, or null if it cannot be determined
     */
    @Nullable
    protected abstract ComponentName getServiceComponentName();

    /**
     * Converts an {@link IBinder} into the specific service interface.
     *
     * @param service the bound binder object
     * @return the specific service interface
     */
    @NonNull
    protected abstract S asInterface(@NonNull IBinder service);

    private ServiceConnection mConnection =
            new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName name, IBinder service) {
                    if (mFinished.get()) {
                        return;
                    }
                    S serviceInterface = asInterface(service);
                    try {
                        invokeRemoteMethod(
                                serviceInterface, OneShotServiceCall.this::onRemoteCallFinished);
                    } catch (DeadObjectException e) {
                        finish(null, FAILURE_TYPE_DISCONNECTED);
                    } catch (RemoteException e) {
                        Log.w(TAG, "Failed to execute service call", e);
                        finish(null, FAILURE_TYPE_UNKNOWN);
                    }
                }

                @Override
                public void onServiceDisconnected(ComponentName name) {
                    finish(null, FAILURE_TYPE_DISCONNECTED);
                }

                @Override
                public void onBindingDied(ComponentName name) {
                    finish(null, FAILURE_TYPE_DISCONNECTED);
                }

                @Override
                public void onNullBinding(ComponentName name) {
                    finish(null, FAILURE_TYPE_UNAUTHORIZED);
                }
            };

    private void onRemoteCallFinished(R result) {
        finish(result, FAILURE_TYPE_NONE);
    }

    private void onExecutionTimeout() {
        finish(null, FAILURE_TYPE_TIMEOUT);
    }

    private void finish(@Nullable R result, @FailureType int failure) {
        if (mFinished.getAndSet(true)) {
            return;
        }

        mHandler.post(
                () -> {
                    mHandler.removeCallbacks(this::onExecutionTimeout);
                    if (mBound) {
                        mContext.unbindService(mConnection);
                        mBound = false;
                    }
                    mCallback.onFinished(result, failure);
                });
    }
}
