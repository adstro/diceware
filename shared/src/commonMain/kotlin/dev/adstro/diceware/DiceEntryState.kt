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

/** What the next Roll of Dice entry is for. */
enum class DiceStep { WORD, DIGIT, SYMBOL, DONE }

/**
 * Dice entry screen state: the Words whose Rolls are complete, and the dice entered so far for the current
 * Roll, which needs [diceInRoll] dice. [rerollDigit] asks for a new two-dice Roll after an unmapped digit outcome.
 */
data class DiceEntryState(
    val words: List<String> = emptyList(),
    val wordCount: Int = 0,
    val step: DiceStep = DiceStep.WORD,
    val diceInRoll: Int = 0,
    val roll: List<Int> = emptyList(),
    val rerollDigit: Boolean = false,
)
