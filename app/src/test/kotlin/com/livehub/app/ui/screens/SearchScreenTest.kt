package com.livehub.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.livehub.app.ui.Screen
import com.livehub.app.ui.UiAction
import com.livehub.app.ui.UiState
import com.livehub.core.model.Platform
import com.livehub.core.model.Streamer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the search screen shows, and at which moment.
 *
 * The page keyed its empty state on the text field rather than on the keyword that had actually
 * been searched. The field changes on every keystroke and a search only runs on submit, so the
 * first character typed replaced the page with "没有找到「英」" — a claim about a search that had
 * not happened. A second symptom of the same mix-up: after a search, editing the field renamed
 * the empty state to the new text while the results on screen still answered the old one.
 *
 * The results themselves are rows, not grid tiles (`StreamerCardStyle.Search` in the reference
 * client). The layout assertions measure instead of counting nodes, because a result row and a
 * grid tile both contain the title, the streamer name and the viewer count — only their
 * positions differ.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp")
class SearchScreenTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun streamer(
    id: String,
    name: String,
    title: String,
    viewers: Long = 0,
    live: Boolean = true,
    platform: Platform = Platform.DOUYU,
  ) = Streamer(
    platform = platform,
    roomId = id,
    streamerName = name,
    title = title,
    viewerCount = viewers,
    isLive = live,
  )

  private fun searchState() = UiState(platform = Platform.DOUYU, screen = Screen.Search)

  private fun render(state: UiState, onAction: (UiAction) -> Unit = {}) {
    composeRule.setContent {
      Box(modifier = Modifier.size(320.dp, 640.dp)) {
        SearchScreen(state = state, onAction = onAction)
      }
    }
    composeRule.waitForIdle()
  }

  /**
   * The node's box in the composed window, in dp.
   *
   * `useUnmergedTree` is what makes this measure the text rather than the card: a result row is
   * clickable, and a clickable container merges its children's semantics into itself, so the
   * merged node answers to every text it contains. Matching the merged node made the title and
   * the viewer count resolve to the same box — 92dp tall, the whole card — and the position
   * assertions then compared a node with itself.
   */
  private fun boxOf(node: SemanticsNodeInteraction): NodeBox = with(composeRule.density) {
    val rect = node.fetchSemanticsNode().boundsInRoot
    NodeBox(
      left = rect.left.toDp().value,
      top = rect.top.toDp().value,
      height = rect.height.toDp().value,
    )
  }

  private fun bounds(text: String): NodeBox =
    boxOf(composeRule.onNodeWithText(text, useUnmergedTree = true))

  private data class NodeBox(val left: Float, val top: Float, val height: Float)

  // 清空历史's alignment (round 154: it carried `start = 4.dp` on top of `TextButton`'s own 12dp of
  // inner padding) has **no assertion on purpose**. The label's left edge is not measurable in this
  // suite: Robolectric measures 中文 at roughly a pixel per character, so `TextButton` — minimum width
  // 58dp — centres a four-character label inside itself and the label lands at 27dp whatever the
  // surrounding inset is. The evidence for that fix is the render (`10-search-history`), where the
  // label, the 最近搜索 title and the chips all start at the same 12dp.

  @Test
  fun `typing alone never claims the keyword was not found`() {
    render(searchState().copy(searchQuery = "英雄"))

    composeRule.onNodeWithText("搜索主播或直播间").assertIsDisplayed()
    composeRule.onNodeWithText("没有找到「英雄」").assertDoesNotExist()
  }

  /**
   * The idle message sits in a scroll container, so a bigger text size cannot make it unreachable.
   *
   * `30-search-idle-large-font` showed the hint's last line cut in half: the message was measured
   * against what the platform row and the two "recent" strips left it, and nothing on this page
   * scrolled, so the rest of the sentence had no way of coming into view. The assertion is on the
   * scroll action rather than on the rendered box, because Robolectric measures 中文 at about a pixel
   * per character — the overflow never happens there, and only the render shows it.
   */
  @Test
  fun `the idle message can be scrolled when the space is short`() {
    render(searchState())

    composeRule.onNode(
      hasScrollAction() and hasAnyDescendant(hasText("搜索主播或直播间")),
    ).assertExists()
  }

  @Test
  fun `the no-result state names the keyword that was searched, not the edited text`() {
    render(
      searchState().copy(
        searchQuery = "英雄联盟s",
        lastSearchQuery = "英雄联盟",
      ),
    )

    composeRule.onNodeWithText("没有找到「英雄联盟」").assertIsDisplayed()
    composeRule.onNodeWithText("没有找到「英雄联盟s」").assertDoesNotExist()
  }

  @Test
  fun `results are one per row, not two per row`() {
    render(
      searchState().copy(
        searchQuery = "英雄联盟",
        lastSearchQuery = "英雄联盟",
        searchResults = listOf(
          streamer("1", "一条小团团", "今天继续冲分！冲击王者一百星", 128_500),
          streamer("2", "旭旭宝宝", "DNF 深渊日常，出货就送", 96_300),
        ),
      ),
    )

    val first = bounds("今天继续冲分！冲击王者一百星")
    val second = bounds("DNF 深渊日常，出货就送")

    // A two-column grid puts the second card on the same row, half a screen to the right.
    assertEquals("the second result starts a new column: $first vs $second", first.left, second.left, 1f)
    assertTrue("the second result must be below the first: $first vs $second", second.top > first.top)
  }

  /**
   * The viewer count belongs in the text column.
   *
   * On the grid tile it is an overlay inside the cover, which puts it *above* the title; a row
   * has room for it as plain text under the title, which is where the reference client puts it.
   */
  @Test
  fun `the viewer count sits under the title instead of on the cover`() {
    render(
      searchState().copy(
        searchQuery = "英雄联盟",
        lastSearchQuery = "英雄联盟",
        searchResults = listOf(streamer("1", "一条小团团", "今天继续冲分！冲击王者一百星", 128_500)),
      ),
    )

    val title = bounds("今天继续冲分！冲击王者一百星")
    val viewers = bounds("12.9万")

    assertTrue("the viewer count is drawn on the cover: $viewers vs $title", viewers.top > title.top)
  }

  /**
   * The follow action belongs to the row, not to the cover.
   *
   * On the grid tile the star is drawn over the thumbnail's top-right corner, i.e. *above* the
   * title; a row puts it at the trailing edge, level with the text. This is the assertion the
   * two-line title could not carry: Robolectric measures text at roughly one pixel per
   * character, so a realistic Chinese title never wraps here and a height comparison proves
   * nothing either way. The 2-line clamp is visible in `11-search-results.png` instead, which is
   * captured on a device.
   */
  @Test
  fun `the follow action sits at the end of the row, level with the text`() {
    render(
      searchState().copy(
        searchQuery = "英雄联盟",
        lastSearchQuery = "英雄联盟",
        searchResults = listOf(streamer("1", "一条小团团", "今天继续冲分！冲击王者一百星", 128_500)),
      ),
    )

    val title = bounds("今天继续冲分！冲击王者一百星")
    val star = boxOf(composeRule.onNodeWithContentDescription("关注", useUnmergedTree = true))

    assertTrue("the follow star is still drawn on the cover: $star vs $title", star.top > title.top)
    assertTrue("the follow star is not at the trailing edge: $star vs $title", star.left > title.left)
  }

  /**
   * A failure replaces the list it failed to answer.
   *
   * The view model clears the previous keyword's results on a failed search (see
   * `SearchPagingTest`); this is the render that proves the screen shows the failure rather than
   * a stale list, which is what "no results but an error" looked like before.
   */
  @Test
  fun `a failed search offers a retry`() {
    render(
      searchState().copy(
        searchQuery = "英雄联盟",
        lastSearchQuery = "英雄联盟",
        error = "斗鱼返回了网页而不是数据，请稍后重试",
      ),
    )

    composeRule.onNodeWithText("搜索失败").assertIsDisplayed()
    composeRule.onNodeWithText("重试").assertIsDisplayed()
    composeRule.onNodeWithText("斗鱼返回了网页而不是数据，请稍后重试").assertIsDisplayed()
  }

  /**
   * A failed second page leaves the valid first page alone and offers a retry at the list's end.
   *
   * With `searchHasMore` still true this is exactly the state that used to show only a transient
   * snackbar: the page looked complete, and infinite scroll had no new state change to trigger on.
   */
  @Test
  fun `a failed next page stays in the results with a retry`() {
    val actions = mutableListOf<UiAction>()
    render(
      searchState().copy(
        searchQuery = "英雄联盟",
        lastSearchQuery = "英雄联盟",
        searchResults = listOf(streamer("1", "一条小团团", "今天继续冲分！冲击王者一百星")),
        searchHasMore = true,
        searchPagingError = "网络开小差了，请稍后重试",
      ),
      onAction = { actions += it },
    )

    composeRule.onNodeWithText("今天继续冲分！冲击王者一百星").assertIsDisplayed()
    composeRule.onNodeWithText("网络开小差了，请稍后重试").assertIsDisplayed()
    composeRule.onNodeWithText("重试").performClick()
    composeRule.waitForIdle()

    assertEquals(listOf<UiAction>(UiAction.LoadMoreSearch), actions)
  }

  /** A home-screen load failure must not be reported here as a search failure. */
  @Test
  fun `a load error from another screen is not a search failure`() {
    render(searchState().copy(error = "无法连接到服务器，请检查网络后重试"))

    composeRule.onNodeWithText("搜索主播或直播间").assertIsDisplayed()
    composeRule.onNodeWithText("搜索失败").assertDoesNotExist()
  }

  /**
   * The submit button does not disappear the moment the field becomes usable.
   *
   * The trailing slot used to be either/or: as soon as there was text in the field, 清空 replaced the
   * submit button, so the screen offered no tappable way to run the search — only the keyboard's own
   * search key, which several IMEs keep one panel deep. Both buttons are now drawn together.
   */
  @Test
  fun `the submit button is still there once the field has text`() {
    val actions = mutableListOf<UiAction>()
    render(searchState().copy(searchQuery = "英雄联盟"), onAction = { actions += it })

    composeRule.onNodeWithContentDescription("清空").assertExists()
    composeRule.onNodeWithContentDescription("搜索").assertExists()

    composeRule.onNodeWithContentDescription("搜索").performClick()
    composeRule.waitForIdle()

    assertEquals(listOf<UiAction>(UiAction.SubmitSearch), actions)
  }

  /**
   * The follow star is a 48dp target, like the grid tile's.
   *
   * `IconButton` applies Material's minimum interactive size only when it is not given an explicit
   * one, so this row's star was a 36dp target: the control closest to the screen edge, and a miss
   * opens the room instead of following it.
   */
  @Test
  fun `the follow star is a 48dp target`() {
    render(
      searchState().copy(
        searchQuery = "英雄联盟",
        lastSearchQuery = "英雄联盟",
        searchResults = listOf(streamer("1", "一条小团团", "今天继续冲分！冲击王者一百星", 128_500)),
      ),
    )

    // The merged node, i.e. the button rather than the 20dp glyph inside it.
    val star = boxOf(composeRule.onNodeWithContentDescription("关注"))
    assertTrue("the star is only ${star.height}dp tall", star.height >= 48f)
  }

  /**
   * The cross-platform mode groups by platform and says which platform could not answer.
   *
   * The cards carry no platform label on purpose (they used to repeat the search field's own label),
   * so in this mode the platform has to come from a section header — otherwise four sources end up
   * in one list with nothing saying where a row came from. And a platform that failed has to be
   * visible: 抖音 without a login is not "nothing matched".
   */
  @Test
  fun `the cross platform mode groups results and names the failures`() {
    render(
      searchState().copy(
        searchQuery = "团团",
        lastSearchQuery = "团团",
        searchAllPlatforms = true,
        searchResults = listOf(
          streamer("1", "一条小团团", "斗鱼的直播间"),
          streamer("2", "小团团", "B 站的直播间", platform = Platform.BILIBILI),
        ),
        searchFailures = mapOf(Platform.DOUYIN to "需要登录后按昵称搜索"),
      ),
    )

    composeRule.onNodeWithText("斗鱼的直播间").assertIsDisplayed()
    composeRule.onNodeWithText("B 站的直播间").assertIsDisplayed()
    composeRule.onNodeWithText("抖音：需要登录后按昵称搜索").assertIsDisplayed()
    composeRule.onAllNodesWithText("全部")[0].assertIsSelected()
  }
}
