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
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;

import com.android.scheduling.flags.Flags;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Condition to check if there is a validated, non-restricted, non-VPN network available.
 * This ensures that after a presumed reboot (e.g., for Resume on Reboot), network connectivity
 * will be available without user intervention
 * (such as logging into a captive portal or starting a VPN).
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public class NetworkAvailabilityCondition implements Condition {

    private static final List<String> INTENT_ACTIONS = List.of();

    private final ConnectivityManager mConnectivityManager;
    private final AtomicBoolean mIsNetworkAvailable;

    private final ConnectivityManager.NetworkCallback mNetworkCallback =
            new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    mIsNetworkAvailable.set(evaluateNetworkState());
                }

                @Override
                public void onLost(Network network) {
                    mIsNetworkAvailable.set(evaluateNetworkState());
                }

                @Override
                public void onCapabilitiesChanged(
                        Network network, NetworkCapabilities networkCapabilities) {
                    mIsNetworkAvailable.set(evaluateNetworkState());
                }
            };

    private NetworkAvailabilityCondition(ConnectivityManager connectivityManager) {
        mConnectivityManager = connectivityManager;
        mIsNetworkAvailable = new AtomicBoolean(evaluateNetworkState());
        if (mConnectivityManager != null) {
            NetworkRequest request = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    // NET_CAPABILITY_VALIDATED excludes NET_CAPABILITY_CAPTIVE_PORTAL.
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                    .build();
            mConnectivityManager.registerNetworkCallback(request, mNetworkCallback);
        }
    }

    /**
     * Factory method to create a new NetworkAvailabilityCondition.
     */
    public static Condition create(Context context) {
        ConnectivityManager connectivityManager =
                context.getSystemService(ConnectivityManager.class);
        return new NetworkAvailabilityCondition(connectivityManager);
    }

    private boolean evaluateNetworkState() {
        if (mConnectivityManager == null) {
            return false;
        }
        Network[] networks = mConnectivityManager.getAllNetworks();
        if (networks != null) {
            for (Network network : networks) {
                NetworkCapabilities capabilities =
                        mConnectivityManager.getNetworkCapabilities(network);
                if (capabilities != null
                        && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                        && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                        && capabilities.hasCapability(
                                NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean isMet() {
        return mIsNetworkAvailable.get();
    }

    @Override
    public List<String> getIntentActions() {
        return INTENT_ACTIONS;
    }

    @Override
    public void updateState(Intent intent) {
        // Updates are handled via NetworkCallback, no broadcast intents required.
    }

    @Override
    public ConditionIdentifier getId() {
        return ConditionIdentifier.NETWORK_AVAILABILITY;
    }
}
