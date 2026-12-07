package com.cinehub.exoplayer

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.keyDown
import androidx.compose.ui.test.keyUp
import androidx.compose.ui.test.ExperimentalTestApi
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class CineHubDpadModifierTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun horizontalOverloadRunsCallbacksOnlyOnKeyUpAndConsumesBothEvents() {
        val leftCalls = mutableIntStateOf(0)
        val rightCalls = mutableIntStateOf(0)
        val enterCalls = mutableIntStateOf(0)
        val parentEvents = mutableIntStateOf(0)
        val requester = FocusRequester()

        composeRule.setContent {
            Box(
                Modifier.onKeyEvent {
                    parentEvents.intValue++
                    false
                }
            ) {
                Box(
                    Modifier
                        .focusRequester(requester)
                        .handleDPadKeyEvents(
                            onLeft = { leftCalls.intValue++ },
                            onRight = { rightCalls.intValue++ },
                            onEnter = { enterCalls.intValue++ }
                        )
                        .focusable()
                        .testTag("dpad-target")
                )
            }
        }
        composeRule.runOnIdle { requester.requestFocus() }
        composeRule.onNodeWithTag("dpad-target").assertIsFocused()

        composeRule.onNodeWithTag("dpad-target").performKeyInput {
            keyDown(Key.DirectionLeft)
            keyUp(Key.DirectionLeft)
            keyDown(Key.DirectionRight)
            keyUp(Key.DirectionRight)
            keyDown(Key.Enter)
            keyUp(Key.Enter)
        }

        composeRule.runOnIdle {
            assertEquals(1, leftCalls.intValue)
            assertEquals(1, rightCalls.intValue)
            assertEquals(1, enterCalls.intValue)
            assertEquals("Preview handler consumes DOWN and UP", 0, parentEvents.intValue)
        }
    }

    @Test
    fun horizontalOverloadLeavesMappedKeysUnconsumedWhenCallbackIsNull() {
        val parentEvents = mutableIntStateOf(0)
        val requester = FocusRequester()

        composeRule.setContent {
            Box(
                Modifier.onKeyEvent {
                    parentEvents.intValue++
                    false
                }
            ) {
                Box(
                    Modifier
                        .focusRequester(requester)
                        .handleDPadKeyEvents()
                        .focusable()
                        .testTag("dpad-target")
                )
            }
        }
        composeRule.runOnIdle { requester.requestFocus() }

        composeRule.onNodeWithTag("dpad-target").performKeyInput {
            keyDown(Key.DirectionLeft)
            keyUp(Key.DirectionLeft)
        }

        composeRule.runOnIdle {
            assertEquals("Null callback leaves both events unconsumed", 2, parentEvents.intValue)
        }
    }

    @Test
    fun fiveDirectionOverloadInvokesAllCallbacksOnlyOnKeyUp() {
        val calls = mutableIntStateOf(0)
        val parentEvents = mutableIntStateOf(0)
        val requester = FocusRequester()

        composeRule.setContent {
            Box(
                Modifier.onKeyEvent {
                    parentEvents.intValue++
                    false
                }
            ) {
                Box(
                    Modifier
                        .focusRequester(requester)
                        .handleDPadKeyEvents(
                            onLeft = { calls.intValue++ },
                            onRight = { calls.intValue++ },
                            onUp = { calls.intValue++ },
                            onDown = { calls.intValue++ },
                            onEnter = { calls.intValue++ }
                        )
                        .focusable()
                        .testTag("dpad-target")
                )
            }
        }
        composeRule.runOnIdle { requester.requestFocus() }

        composeRule.onNodeWithTag("dpad-target").performKeyInput {
            keyDown(Key.DirectionLeft)
            keyUp(Key.DirectionLeft)
            keyDown(Key.DirectionRight)
            keyUp(Key.DirectionRight)
            keyDown(Key.DirectionUp)
            keyUp(Key.DirectionUp)
            keyDown(Key.DirectionDown)
            keyUp(Key.DirectionDown)
            keyDown(Key.Enter)
            keyUp(Key.Enter)
        }

        composeRule.runOnIdle {
            assertEquals("Each direction and Enter runs once", 5, calls.intValue)
            assertEquals(
                "Streampose onKeyEvent receives DOWN at parent, consumes UP",
                5,
                parentEvents.intValue
            )
        }
    }

    @Test
    fun fiveDirectionOverloadConsumesMappedKeyUpEvenWhenCallbackIsNull() {
        val parentEvents = mutableIntStateOf(0)
        val requester = FocusRequester()

        composeRule.setContent {
            Box(
                Modifier.onKeyEvent {
                    parentEvents.intValue++
                    false
                }
            ) {
                Box(
                    Modifier
                        .focusRequester(requester)
                        .handleDPadKeyEvents()
                        .focusable()
                        .testTag("dpad-target")
                )
            }
        }
        composeRule.runOnIdle { requester.requestFocus() }

        composeRule.onNodeWithTag("dpad-target").performKeyInput {
            keyDown(Key.DirectionLeft)
            keyUp(Key.DirectionLeft)
        }

        composeRule.runOnIdle {
            assertEquals("Five-direction overload consumes UP with null callback", 1, parentEvents.intValue)
        }
    }

    @Test
    fun fiveDirectionOverloadDoesNotConsumeUnmappedKeys() {
        val parentEvents = mutableIntStateOf(0)
        val requester = FocusRequester()

        composeRule.setContent {
            Box(
                Modifier.onKeyEvent {
                    parentEvents.intValue++
                    false
                }
            ) {
                Box(
                    Modifier
                        .focusRequester(requester)
                        .handleDPadKeyEvents()
                        .focusable()
                        .testTag("dpad-target")
                )
            }
        }
        composeRule.runOnIdle { requester.requestFocus() }

        composeRule.onNodeWithTag("dpad-target").performKeyInput {
            keyDown(Key.A)
            keyUp(Key.A)
        }

        composeRule.runOnIdle {
            assertEquals("Unmapped keys propagate", 2, parentEvents.intValue)
        }
    }
}
