package com.livehub.app.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.livehub.app.di.AppContainer
import com.livehub.app.di.UserSettings
import com.livehub.core.model.Category
import com.livehub.core.model.LiveStatus
import com.livehub.core.model.Platform
import com.livehub.core.model.PlaybackSource
import com.livehub.core.model.RoomPage
import com.livehub.core.model.Streamer
import com.livehub.platform.api.DanmakuEvent
import com.livehub.platform.api.LivePlatformAdapter
import com.livehub.platform.api.PlatformNotFoundException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 首页's catalogue and grid have to belong to the platform the bottom tab names.
 *
 * The search screen's picker writes the shared `UiState.platform`, so switching 斗鱼 → 虎牙 there
 * used to leave 斗鱼's categories and rooms in place. 首页 then drew them under the 虎牙 tab, and
 * paging asked 虎牙 for 斗鱼's category id. The fixture returns a distinct catalogue, room and
 * search row per platform so a stale value cannot pass by being equal to the new one.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SearchPlatformBrowseConsistencyTest {

  private lateinit var viewModel: MainViewModel
  private val roomCalls = mutableListOf<String>()

  @Before
  fun setUp() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val container = AppContainer(
      context,
      adaptersOverride = Platform.entries.map { platform -> fake(platform) },
    )
    // DataStore is process-wide, so an earlier test's lastPlatform must not choose the fixture.
    container.preferences.update { UserSettings() }
    viewModel = MainViewModel(container)
    awaitCondition {
      !viewModel.state.value.loading &&
        viewModel.state.value.platform == Platform.DOUYU &&
        viewModel.state.value.rooms.isNotEmpty()
    }
  }

  private fun idle() {
    shadowOf(Looper.getMainLooper()).idle()
  }

  private fun awaitCondition(timeoutMillis: Long = 5_000, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMillis
    while (System.currentTimeMillis() < deadline) {
      idle()
      if (condition()) return
      Thread.sleep(10)
    }
    idle()
    assertTrue("condition not met within ${timeoutMillis}ms", condition())
  }

  private fun room(platform: Platform, id: String) = Streamer(
    platform = platform,
    roomId = id,
    streamerName = "${platform.shortName}主播",
    title = "${platform.shortName}直播间",
    isLive = true,
  )

  private fun fake(platform: Platform): LivePlatformAdapter = object : LivePlatformAdapter {
    override val platform: Platform = platform

    override suspend fun categories(): List<Category> = listOf(
      Category(this.platform, "${platform.id}-cat", "${platform.shortName}分区", "group", "分组"),
    )

    override suspend fun rooms(categoryId: String, cursor: String?, slug: String?): RoomPage {
      roomCalls += "${platform.id}:$categoryId"
      return RoomPage(rooms = listOf(room(platform, "${platform.id}-room")), nextCursor = null)
    }

    override suspend fun search(keyword: String, cursor: String?): RoomPage =
      RoomPage(rooms = listOf(room(platform, "${platform.id}-search-$keyword")), nextCursor = null)

    override suspend fun roomDetail(roomId: String): Streamer? = null

    override suspend fun liveStatus(roomId: String): LiveStatus? = null

    override suspend fun playback(
      roomId: String,
      preferredQuality: Int?,
      preferredLine: String?,
    ): PlaybackSource = throw PlatformNotFoundException("没有这个房间", platform)

    override fun danmaku(roomId: String): Flow<DanmakuEvent> = emptyFlow()
  }

  @Test
  fun `switching search to another platform reloads home with that platform's catalogue`() {
    assertEquals("setup opens 斗鱼's room", listOf("douyu:douyu-cat"), roomCalls)

    viewModel.onAction(UiAction.UpdateQuery("团团"))
    idle()
    viewModel.onAction(UiAction.SubmitSearch)
    awaitCondition {
      !viewModel.state.value.loading && viewModel.state.value.searchResults.any { it.key == "douyu:douyu-search-团团" }
    }

    viewModel.onAction(UiAction.SelectSearchPlatform(Platform.HUYA))
    awaitCondition {
      !viewModel.state.value.loading &&
        viewModel.state.value.platform == Platform.HUYA &&
        viewModel.state.value.searchResults.any { it.key == "huya:huya-search-团团" }
    }

    val afterSwitch = viewModel.state.value
    assertEquals(Screen.Search, afterSwitch.screen)
    assertTrue("斗鱼's catalogue must not remain under the 虎牙 selection", afterSwitch.categories.isEmpty())
    assertTrue("斗鱼's rooms must not remain under the 虎牙 selection", afterSwitch.rooms.isEmpty())

    val callsBeforeHome = roomCalls.size
    viewModel.onAction(UiAction.Navigate(Screen.Home))
    awaitCondition {
      val state = viewModel.state.value
      state.screen == Screen.Home && !state.loading &&
        state.categories.any { it.platform == Platform.HUYA } &&
        state.rooms.any { it.key == "huya:huya-room" }
    }

    val home = viewModel.state.value
    assertEquals(Platform.HUYA, home.platform)
    assertEquals(Platform.HUYA, home.selectedCategory?.platform)
    assertEquals(listOf("huya:huya-room"), home.rooms.map { it.key })
    assertTrue(
      "entering 首页 must fetch 虎牙's category, not page 斗鱼's: ${roomCalls.drop(callsBeforeHome)}",
      roomCalls.drop(callsBeforeHome).contains("huya:huya-cat"),
    )
    assertTrue(
      "no 斗鱼 category id may be sent after switching: $roomCalls",
      roomCalls.none { it.startsWith("huya:douyu") },
    )
  }
}
