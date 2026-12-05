/*
 * Copyright 2026 Adam Stroud
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.adstro.diceware

import java.security.SecureRandom

// Default constructor on purpose: the platform picks its strongest provider (never SHA1PRNG).
actual fun secureRandomBytes(): RandomBytes {
    val random = SecureRandom()
    return RandomBytes { bytes ->
        // Any provider failure must surface as unavailable randomness, never a crash or a weaker fallback.
        @Suppress("TooGenericExceptionCaught")
        try {
            random.nextBytes(bytes)
        } catch (e: RuntimeException) {
            throw RandomnessUnavailableException("SecureRandom failed", e)
        }
    }
}
