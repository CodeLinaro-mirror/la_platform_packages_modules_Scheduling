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

import android.annotation.Nullable;
import android.annotation.RequiresFlag;
import android.annotation.RequiresNoPermission;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.RemoteException;
import android.scheduling.IPreparedRebootCallback;
import android.scheduling.IRebootSchedulerListener;
import android.scheduling.RebootClientId;

import com.android.scheduling.flags.Flags;

import java.util.List;
import java.util.function.Consumer;

/**
 * Factory class for creating {@link OneShotServiceCall} instances that communicate with {@link
 * IRebootSchedulerListener} services.
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_INTERNAL_IMPLEMENTATION)
public final class RebootListenerCallsFactory {

    /**
     * Creates a {@link OneShotServiceCall} that notifies a client when a reboot is prepared.
     *
     * @param context the context to use for binding to the service
     * @param clientId the identifier of the client to notify
     * @return a new service call instance ready to be executed
     */
    public static PreparedRebootOneShotCall createPreparedRebootCall(
            Context context, RebootClientId clientId) {
        return new PreparedRebootOneShotCall(context, clientId);
    }

    /** Represents the result of a prepared reboot notification call. */
    public static final class PreparedRebootResult {
        private final String mFailureReason;

        PreparedRebootResult(@Nullable String failureReason) {
            mFailureReason = failureReason;
        }

        /**
         * Checks if the reboot preparation was successful.
         *
         * @return true if successful, false if a failure occurred
         */
        public boolean isSuccessful() {
            return mFailureReason == null;
        }

        /**
         * Gets the reason for the failure, if any.
         *
         * @return the failure reason, or null if the preparation was successful
         */
        @Nullable
        public String getFailure() {
            return mFailureReason;
        }
    }

    public static final class PreparedRebootOneShotCall
            extends RebootListenerOneShotCallBase<PreparedRebootResult> {

        private PreparedRebootOneShotCall(Context context, RebootClientId clientId) {
            super(clientId, context);
        }

        @Override
        protected final void invokeRemoteMethod(
                IRebootSchedulerListener service, Consumer<PreparedRebootResult> finishCallback)
                throws RemoteException {

            IPreparedRebootCallback callback =
                    new IPreparedRebootCallback.Stub() {
                        @Override
                        @RequiresNoPermission
                        public void onSuccess() {
                            finishCallback.accept(new PreparedRebootResult(null));
                        }

                        @Override
                        @RequiresNoPermission
                        public void onFailure(String reason) {
                            finishCallback.accept(new PreparedRebootResult(reason));
                        }
                    };

            service.onRebootPrepared(getClientId().submoduleTag, callback);
        }
    }

    private abstract static class RebootListenerOneShotCallBase<R>
            extends OneShotServiceCall<IRebootSchedulerListener, R> {
        private RebootClientId mClientId;

        private RebootListenerOneShotCallBase(RebootClientId clientId, Context context) {
            super(context);
            mClientId = clientId;
        }

        protected final IRebootSchedulerListener asInterface(IBinder service) {
            return IRebootSchedulerListener.Stub.asInterface(service);
        }

        RebootClientId getClientId() {
            return mClientId;
        }

        @Override
        @Nullable
        protected final ComponentName getServiceComponentName() {
            PackageManager packageManager = mContext.getPackageManager();

            // TODO: Replace the hardcoded action with
            // RebootSchedulerBinderProvider.ACTION_BIND_REBOOT_SCHEDULER_LISTENER
            // after ag/38912677 is integrated
            Intent intent = new Intent("android.scheduling.action.BIND_REBOOT_SCHEDULER_LISTENER");
            intent.setPackage(mClientId.packageName);

            List<ResolveInfo> services = packageManager.queryIntentServices(intent, 0);

            if (services == null || services.isEmpty()) {
                return null;
            }

            for (ResolveInfo resolveInfo : services) {
                ServiceInfo serviceInfo = resolveInfo.serviceInfo;
                if (serviceInfo != null) {
                    return new ComponentName(serviceInfo.packageName, serviceInfo.name);
                }
            }

            return null;
        }
    }

    private RebootListenerCallsFactory() {}
}
