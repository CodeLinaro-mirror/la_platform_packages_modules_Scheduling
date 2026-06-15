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
import static org.mockito.Mockito.when;

import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.os.storage.StorageManager;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.util.UUID;

public class MinimumStorageSpaceMonitorTest {

    private Context mContext;
    private StorageStatsManager mStorageStatsManager;
    private StorageManager mStorageManager;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mStorageStatsManager = mock(StorageStatsManager.class);
        mStorageManager = mock(StorageManager.class);
    }

    @Test
    public void testGetId() {
        when(mContext.getSystemService(StorageStatsManager.class))
                .thenReturn(mStorageStatsManager);
        when(mContext.getSystemService(StorageManager.class))
                .thenReturn(mStorageManager);
        MinimumStorageSpaceMonitor monitor = new MinimumStorageSpaceMonitor(mContext);
        assertEquals(ConditionRegistry.MINIMUM_STORAGE_SPACE_ID, monitor.getId());
    }

    @Test
    public void testIsMinimumSpaceMet_invalidRequiredBytes_returnsTrue() {
        when(mContext.getSystemService(StorageStatsManager.class))
                .thenReturn(mStorageStatsManager);
        when(mContext.getSystemService(StorageManager.class))
                .thenReturn(mStorageManager);
        MinimumStorageSpaceMonitor monitor = new MinimumStorageSpaceMonitor(mContext);
        assertTrue(monitor.isMinimumSpaceMet(-100));
    }

    @Test
    public void testIsMinimumSpaceMet_nullStorageStatsManager_returnsFalse() {
        when(mContext.getSystemService(StorageStatsManager.class)).thenReturn(null);
        when(mContext.getSystemService(StorageManager.class)).thenReturn(mStorageManager);
        MinimumStorageSpaceMonitor monitor = new MinimumStorageSpaceMonitor(mContext);
        assertFalse(monitor.isMinimumSpaceMet(100));
    }

    @Test
    public void testIsMinimumSpaceMet_nullStorageManager_returnsFalse() {
        when(mContext.getSystemService(StorageStatsManager.class)).thenReturn(mStorageStatsManager);
        when(mContext.getSystemService(StorageManager.class)).thenReturn(null);
        MinimumStorageSpaceMonitor monitor = new MinimumStorageSpaceMonitor(mContext);
        assertFalse(monitor.isMinimumSpaceMet(100));
    }

    @Test
    public void testIsMinimumSpaceMet_ioExceptionOnGetUuid_returnsFalse() throws Exception {
        when(mContext.getSystemService(StorageStatsManager.class))
                .thenReturn(mStorageStatsManager);
        when(mContext.getSystemService(StorageManager.class))
                .thenReturn(mStorageManager);
        when(mStorageManager.getUuidForPath(any(File.class)))
                .thenThrow(new IOException("test"));

        MinimumStorageSpaceMonitor monitor = new MinimumStorageSpaceMonitor(mContext);
        assertFalse(monitor.isMinimumSpaceMet(100));
    }

    @Test
    public void testIsMinimumSpaceMet_ioExceptionOnGetFreeBytes_returnsFalse() throws Exception {
        when(mContext.getSystemService(StorageStatsManager.class))
                .thenReturn(mStorageStatsManager);
        when(mContext.getSystemService(StorageManager.class))
                .thenReturn(mStorageManager);
        UUID storageUuid = UUID.randomUUID();
        when(mStorageManager.getUuidForPath(any(File.class))).thenReturn(storageUuid);
        when(mStorageStatsManager.getFreeBytes(storageUuid)).thenThrow(new IOException("test"));

        MinimumStorageSpaceMonitor monitor = new MinimumStorageSpaceMonitor(mContext);
        assertFalse(monitor.isMinimumSpaceMet(100));
    }

    @Test
    public void testIsMinimumSpaceMet_storageSpaceMet_returnsTrue() throws Exception {
        when(mContext.getSystemService(StorageStatsManager.class))
                .thenReturn(mStorageStatsManager);
        when(mContext.getSystemService(StorageManager.class))
                .thenReturn(mStorageManager);
        UUID storageUuid = UUID.randomUUID();
        when(mStorageManager.getUuidForPath(any(File.class))).thenReturn(storageUuid);
        when(mStorageStatsManager.getFreeBytes(storageUuid)).thenReturn(500L);

        MinimumStorageSpaceMonitor monitor = new MinimumStorageSpaceMonitor(mContext);
        assertTrue(monitor.isMinimumSpaceMet(100));
        assertTrue(monitor.isMinimumSpaceMet(500));
    }

    @Test
    public void testIsMinimumSpaceMet_storageSpaceNotMet_returnsFalse() throws Exception {
        when(mContext.getSystemService(StorageStatsManager.class))
                .thenReturn(mStorageStatsManager);
        when(mContext.getSystemService(StorageManager.class))
                .thenReturn(mStorageManager);
        UUID storageUuid = UUID.randomUUID();
        when(mStorageManager.getUuidForPath(any(File.class))).thenReturn(storageUuid);
        when(mStorageStatsManager.getFreeBytes(storageUuid)).thenReturn(50L);

        MinimumStorageSpaceMonitor monitor = new MinimumStorageSpaceMonitor(mContext);
        assertFalse(monitor.isMinimumSpaceMet(100));
    }
}
