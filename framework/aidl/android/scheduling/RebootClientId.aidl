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
package android.scheduling;

/**
 * Identifier for a client that requests a reboot.
 * @hide
 */
@JavaDerive(equals=true, toString=true)
parcelable RebootClientId {
    /**
     * The UID of the application requesting the reboot action.
     */
    int uid;

    /**
     * The fully qualified package name of the application initiating the request.
     */
    String packageName;

    /**
     * An optional identifier used to distinguish between logical submodules
     * within a single monolithic application package.
     */
    @nullable String submoduleTag;
}
