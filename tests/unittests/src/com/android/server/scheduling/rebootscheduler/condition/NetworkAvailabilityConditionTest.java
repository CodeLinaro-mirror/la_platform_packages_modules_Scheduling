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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

public class NetworkAvailabilityConditionTest {

    private Context mContext;
    private ConnectivityManager mConnectivityManager;
    private Network mNetwork;
    private NetworkCapabilities mNetworkCapabilities;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mConnectivityManager = mock(ConnectivityManager.class);
        mNetwork = mock(Network.class);
        mNetworkCapabilities = mock(NetworkCapabilities.class);

        when(mContext.getSystemService(ConnectivityManager.class))
            .thenReturn(mConnectivityManager);
        when(mConnectivityManager.getAllNetworks()).thenReturn(new Network[] { mNetwork });
        when(mConnectivityManager.getNetworkCapabilities(mNetwork))
            .thenReturn(mNetworkCapabilities);
    }

    private void setupValidCapabilities() {
        when(mNetworkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
                .thenReturn(true);
        when(mNetworkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
                .thenReturn(true);
        when(mNetworkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))
                .thenReturn(true);
        when(mNetworkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED))
                .thenReturn(true);
    }

    @Test
    public void testInitialState_noNetwork() {
        when(mConnectivityManager.getAllNetworks()).thenReturn(new Network[0]);
        Condition condition = NetworkAvailabilityCondition.create(mContext);
        assertFalse("Condition should not be met when there are no networks", condition.isMet());
    }

    @Test
    public void testInitialState_validNetwork() {
        setupValidCapabilities();
        Condition condition = NetworkAvailabilityCondition.create(mContext);
        assertTrue("Condition should be met when a valid network is available", condition.isMet());
    }

    @Test
    public void testInitialState_missingInternet() {
        setupValidCapabilities();
        when(mNetworkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
                .thenReturn(false);
        Condition condition = NetworkAvailabilityCondition.create(mContext);
        assertFalse("Condition should not be met if network lacks INTERNET capability",
                condition.isMet());
    }

    @Test
    public void testInitialState_captivePortal() {
        setupValidCapabilities();
        when(mNetworkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
                .thenReturn(false);
        Condition condition = NetworkAvailabilityCondition.create(mContext);
        assertFalse("Condition should not be met if network is not VALIDATED (e.g. captive portal)",
                condition.isMet());
    }

    @Test
    public void testInitialState_vpn() {
        setupValidCapabilities();
        when(mNetworkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))
                .thenReturn(false);
        Condition condition = NetworkAvailabilityCondition.create(mContext);
        assertFalse("Condition should not be met if network is a VPN", condition.isMet());
    }

    @Test
    public void testInitialState_restricted() {
        setupValidCapabilities();
        when(mNetworkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED))
                .thenReturn(false);
        Condition condition = NetworkAvailabilityCondition.create(mContext);
        assertFalse("Condition should not be met if network is restricted", condition.isMet());
    }

    @Test
    public void testNetworkCallback_onAvailable() {
        when(mConnectivityManager.getAllNetworks()).thenReturn(new Network[0]);
        Condition condition = NetworkAvailabilityCondition.create(mContext);
        assertFalse(condition.isMet());

        ArgumentCaptor<ConnectivityManager.NetworkCallback> captor =
                ArgumentCaptor.forClass(ConnectivityManager.NetworkCallback.class);
        verify(mConnectivityManager).registerNetworkCallback(any(NetworkRequest.class),
            captor.capture());

        // Now make a valid network available
        when(mConnectivityManager.getAllNetworks()).thenReturn(new Network[] { mNetwork });
        setupValidCapabilities();

        captor.getValue().onAvailable(mNetwork);
        assertTrue("Condition should be met after onAvailable with valid network",
            condition.isMet());
    }

    @Test
    public void testNetworkCallback_onLost() {
        setupValidCapabilities();
        Condition condition = NetworkAvailabilityCondition.create(mContext);
        assertTrue(condition.isMet());

        ArgumentCaptor<ConnectivityManager.NetworkCallback> captor =
                ArgumentCaptor.forClass(ConnectivityManager.NetworkCallback.class);
        verify(mConnectivityManager).registerNetworkCallback(any(NetworkRequest.class),
            captor.capture());

        // Now lose the network
        when(mConnectivityManager.getAllNetworks()).thenReturn(new Network[0]);

        captor.getValue().onLost(mNetwork);
        assertFalse("Condition should not be met after onLost", condition.isMet());
    }

    @Test
    public void testNetworkCallback_onCapabilitiesChanged() {
        setupValidCapabilities();
        Condition condition = NetworkAvailabilityCondition.create(mContext);
        assertTrue(condition.isMet());

        ArgumentCaptor<ConnectivityManager.NetworkCallback> captor =
                ArgumentCaptor.forClass(ConnectivityManager.NetworkCallback.class);
        verify(mConnectivityManager).registerNetworkCallback(any(NetworkRequest.class),
            captor.capture());

        // Now capabilities change (e.g., captive portal login expired / validation lost)
        when(mNetworkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
                .thenReturn(false);

        captor.getValue().onCapabilitiesChanged(mNetwork, mNetworkCapabilities);
        assertFalse("Condition should not be met after capabilities change to invalid",
            condition.isMet());
    }

    @Test
    public void testGetIntentActions() {
        Condition condition = NetworkAvailabilityCondition.create(mContext);
        List<String> actions = condition.getIntentActions();
        assertTrue("Intent actions should be empty for network condition", actions.isEmpty());
    }

    @Test
    public void testUpdateState() {
        setupValidCapabilities();
        Condition condition = NetworkAvailabilityCondition.create(mContext);
        assertTrue(condition.isMet());

        // Intent update should be a no-op
        condition.updateState(new Intent());
        assertTrue(condition.isMet());
    }

    @Test
    public void testGetId() {
        Condition condition = NetworkAvailabilityCondition.create(mContext);
        assertEquals(ConditionRegistry.NETWORK_AVAILABILITY_ID, condition.getId());
    }

    @Test
    public void testInitialState_nullConnectivityManager() {
        when(mContext.getSystemService(ConnectivityManager.class)).thenReturn(null);
        Condition condition = NetworkAvailabilityCondition.create(mContext);
        assertFalse("Condition should not be met if ConnectivityManager is null",
            condition.isMet());
    }
}
