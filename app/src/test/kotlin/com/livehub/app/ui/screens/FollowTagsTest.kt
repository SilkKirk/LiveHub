package com.livehub.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.livehub.app.ui.Screen
import com.livehub.app.ui.UiAction
import com.livehub.app.ui.UiState
import com.livehub.core.designsystem.LiveHubTheme
import com.livehub.core.model.Platform
import com.livehub.core.model.Streamer
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Labels on the follow list: the chip row that filters by them, and the long-press editor.
 *
 * The chips sit in the same row as the live and platform filters, and a tag filters the grid the
 * same way those do. The editor is behind a long press because the card already carries a tap and a
 * star; a third visible control on a 140dp tile would cost more than the feature is worth.
 *
 * Rendered inside [LiveHubTheme] so the two rows are compared in the app's own type scale: the
 * header they sit under is `titleLarge`/`labelMedium` text and the sheet's notes are `bodySmall`,
 * so where the tag row starts is a function of that scale — measured under Material's defaults,
 * `tagTop > liveTop` would be a claim about the fixture's header, not the product's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp")
class FollowTagsTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val tagged = Streamer(
    platform = Platform.DOUYU,
    roomId = "1",
    streamerName = "团团",
    title = "标题 1",
    isLive = true,
  )

  /**
   * One live room and one offline, so the live/platform row is drawn.
   *
   * With both live that row is hidden (nothing to narrow), and the layout assertion below would be
   * comparing against a chip that is not there — a fixture detail, not a behaviour, but exactly the
   * kind of thing that makes a test pass or fail for the wrong reason.
   */
  private val plain = Streamer(
    platform = Platform.DOUYU,
    roomId = "2",
    streamerName = "宝宝",
    title = "标题 2",
    isLive = false,
  )

  private fun state(tagFilter: String? = null) = UiState(
    screen = Screen.Follow,
    followed = listOf(tagged, plain),
    followTags = mapOf(tagged.key to listOf("常看")),
    followTagFilter = tagFilter,
  )

  /**
   * A screen whose state actually changes when a chip is tapped.
   *
   * The filter lives in `UiState`, so a frozen state would leave the grid unfiltered and the
   * assertion would be hunting a bug that the test itself created.
   */
  private fun render(initial: UiState): MutableState<UiState> {
    val state = mutableStateOf(initial)
    composeRule.setContent {
      LiveHubTheme {
        Box(modifier = Modifier.size(320.dp, 640.dp)) {
          FollowScreen(
            state = state.value,
            onAction = { action ->
              state.value = when (action) {
                is UiAction.SetFollowTagFilter -> state.value.copy(followTagFilter = action.tag)
                else -> state.value
              }
            },
          )
        }
      }
    }
    composeRule.waitForIdle()
    return state
  }

  @Test
  fun `a tagged room gets a chip, and the chip narrows the grid`() {
    render(state())

    composeRule.onNodeWithText("#常看").assertIsDisplayed()
    composeRule.onNodeWithText("#常看").performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithText("标题 1").assertIsDisplayed()
    composeRule.onNodeWithText("标题 2").assertDoesNotExist()
  }

  /** No tags in use: no chips, and nothing else in the row changes because of them. */
  @Test
  fun `a list without tags draws no tag chips`() {
    render(state().copy(followTags = emptyMap()))

    composeRule.onNodeWithText("#常看").assertDoesNotExist()
    composeRule.onNodeWithText("标题 1").assertIsDisplayed()
  }

  @Test
  fun `long pressing a card opens the tag editor`() {
    render(state())

    composeRule.onNodeWithText("标题 1").performTouchInput { longClick() }
    composeRule.waitForIdle()

    composeRule.onNodeWithText("完成").assertIsDisplayed()
    composeRule.onNodeWithText("标签只用于关注页筛选，会随关注列表一起同步到已配对的设备。")
      .assertIsDisplayed()
  }

  /** An empty draft is not something to add; the button must not look live and clear nothing. */
  @Test
  fun `an empty draft cannot be added`() {
    render(state())
    composeRule.onNodeWithText("标题 1").performTouchInput { longClick() }
    composeRule.waitForIdle()

    editorAddButton().assertIsNotEnabled()
  }

  /** A tag already on the room is a no-op; entering it must not present a live add button. */
  @Test
  fun `a tag that is already present cannot be added twice`() {
    render(state())
    composeRule.onNodeWithText("标题 1").performTouchInput { longClick() }
    composeRule.waitForIdle()

    composeRule.onNode(hasSetTextAction()).performTextInput("常看")
    composeRule.waitForIdle()

    editorAddButton().assertIsNotEnabled()
  }

  /**
   * The editor's 添加 button, not the 添加 label under the avatar strip behind the sheet.
   *
   * The strip's label is plain text; the action is the node with the Button role. Without this
   * distinction `onNodeWithText("添加")` matches both and the assertion never reaches its subject.
   */
  private fun editorAddButton() = composeRule.onNode(
    hasText("添加") and
      SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button),
  )

  @Test
  fun `an empty tag filter names the tag`() {
    render(state(tagFilter = "不存在"))

    composeRule.onNodeWithText("没有带「不存在」的主播").assertIsDisplayed()
    composeRule.onNodeWithText("清空筛选").assertIsDisplayed()
  }

  /**
   * The tag chips have a row to themselves.
   *
   * For one round they shared the live/platform row, and that row scrolls horizontally — on the
   * 320dp render the first tag was already past the right edge, so the feature existed and could
   * not be seen. Presence was true the whole time, which is why this asserts the *position*.
   */
  @Test
  fun `tag chips sit on a row of their own`() {
    render(state())

    val liveTop = topOf("全部")
    val tagTop = topOf("#常看")
    assertTrue("the tag chip is level with the live filters ($tagTop vs $liveTop)", tagTop > liveTop)
  }

  /** The top edge of a node, in dp. */
  private fun topOf(text: String): Float = with(composeRule.density) {
    composeRule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top.toDp().value
  }
}
