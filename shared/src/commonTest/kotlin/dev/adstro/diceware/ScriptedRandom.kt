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

/** Hands out the scripted bytes in order; fails like a broken CSPRNG once they run out. */
class ScriptedRandom(vararg bytes: Int) : RandomBytes {
    private val script = ArrayDeque(bytes.toList())

    override fun fill(bytes: ByteArray) {
        for (i in bytes.indices) {
            bytes[i] = (script.removeFirstOrNull() ?: throw RandomnessUnavailableException("script exhausted")).toByte()
        }
    }

    val remaining get() = script.size
}

/** Bytes that make [Dice] produce exactly these faces (face f comes from byte f - 1). */
fun diceBytes(vararg faces: Int): IntArray = faces.map { it - 1 }.toIntArray()
