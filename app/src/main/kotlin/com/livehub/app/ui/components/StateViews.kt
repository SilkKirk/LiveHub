package com.livehub.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Full-screen state message with an optional action, used by every list screen. */
@Composable
fun StateMessage(
  icon: ImageVector,
  title: String,
  modifier: Modifier = Modifier,
  description: String? = null,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
  secondaryLabel: String? = null,
  onSecondary: (() -> Unit)? = null,
  /**
   * Whether the message scrolls when the space left for it is shorter than the message.
   *
   * Off by default, because most of these fill a whole screen and can never overflow. On the search
   * screen the message shares the page with the platform row and the two "recent" strips above it, so
   * at 1.5× and 2.0× text sizes it used to be measured against what was left, clipped by the parent,
   * and — since nothing on that page scrolls — permanently unreadable (`30-search-idle-large-font`
   * lost the last line of the hint).
   *
   * With it on, the column is at least as tall as the space it was given (`heightIn(min = maxHeight)`)
   * so the centred look is unchanged when it fits, and grows — and scrolls — when it does not.
   */
  scrollable: Boolean = false,
) {
  val body: @Composable ColumnScope.() -> Unit = {
    Icon(
      imageVector = icon,
      contentDescription = null,
      modifier = Modifier.size(56.dp),
      tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
    )
    Text(
      text = title,
      style = MaterialTheme.typography.titleMedium,
      fontWeight = FontWeight.SemiBold,
      textAlign = TextAlign.Center,
      modifier = Modifier.padding(top = 16.dp),
    )
    if (!description.isNullOrBlank()) {
      Text(
        text = description,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 8.dp),
      )
    }
    if (actionLabel != null && onAction != null) {
      OutlinedButton(onClick = onAction, modifier = Modifier.padding(top = 20.dp)) {
        Text(actionLabel)
      }
    }
    if (secondaryLabel != null && onSecondary != null) {
      TextButton(onClick = onSecondary, modifier = Modifier.padding(top = 4.dp)) {
        Text(secondaryLabel)
      }
    }
  }

  if (scrollable) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
      Column(
        // `heightIn` before `verticalScroll`: the first gives the column a floor of the space available
        // (so `Center` still centres), the second lets it exceed that floor instead of being clipped.
        // Both are before the padding, which therefore still insets the text from the screen edges.
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = maxHeight)
          .verticalScroll(rememberScrollState())
          .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        content = body,
      )
    }
  } else {
    Column(
      modifier = modifier.fillMaxSize().padding(32.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
      content = body,
    )
  }
}

/** The standard "network failed" state. */
@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
  StateMessage(
    icon = Icons.Outlined.CloudOff,
    title = "加载失败",
    description = message,
    actionLabel = "重试",
    onAction = onRetry,
    modifier = modifier,
  )
}

/** The standard "nothing here" state. */
@Composable
fun EmptyState(
  title: String,
  modifier: Modifier = Modifier,
  description: String? = null,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
  icon: ImageVector = Icons.Outlined.LiveTv,
  /** See [StateMessage]: on for the search screen, which has other content above the message. */
  scrollable: Boolean = false,
) {
  StateMessage(
    icon = icon,
    title = title,
    description = description,
    actionLabel = actionLabel,
    onAction = onAction,
    modifier = modifier,
    scrollable = scrollable,
  )
}

/**
 * A one-line failure notice for a list that already has content.
 *
 * [ErrorState] is the full-screen version and only fits an empty list. A refresh that fails over
 * existing rooms had no rendering path at all: the indicator retracted and the grid simply stayed
 * as it was, so "the network is down" looked exactly like "nothing is on air". This is the inline
 * counterpart — a row above the content, with the reason and a retry, without taking the page away.
 *
 * The plate is `surfaceContainerHigh`, not `errorContainer`: this project's scheme never sets the
 * error container tokens, so reading them would pull Material's baseline purple-grey into a page
 * that is otherwise all brand neutrals (the same trap the card-surface note in `Theme.kt`
 * describes). The failure is carried by the `error` tint on the text and icon instead.
 */
@Composable
fun InlineErrorNotice(
  message: String,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier
      .fillMaxWidth()
      .padding(horizontal = 12.dp, vertical = 6.dp)
      .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp))
      .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(
      imageVector = Icons.Outlined.CloudOff,
      contentDescription = null,
      modifier = Modifier.size(16.dp),
      tint = MaterialTheme.colorScheme.error,
    )
    Text(
      text = message,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f).padding(start = 8.dp),
    )
    TextButton(onClick = onRetry) { Text("重试", style = MaterialTheme.typography.labelMedium) }
  }
}

/**
 * A grid of shimmering placeholder cards shown while the first page loads.
 *
 * A bare spinner on an empty screen gives no sense of what is coming; skeletons keep
 * the layout stable and make the load feel faster.
 */
@Composable
fun StreamerGridSkeleton(
  modifier: Modifier = Modifier,
  itemCount: Int = 6,
) {
  LazyVerticalGrid(
    // Must match the real grid in HomeScreen/FollowScreen exactly, or the column count changes the
    // moment the first page arrives and every tile jumps sideways. Both use [CardMinWidth].
    columns = GridCells.Adaptive(minSize = CardMinWidth),
    modifier = modifier.fillMaxSize(),
    // The two insets and the two arrangements are the grid's own (`RoomGrid`): 12dp at the sides, 10dp
    // top and bottom, 10dp between columns, 12dp between rows. They used to be 12dp all round and 10dp
    // both ways, which is why the first page arrived with every tile a little off.
    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    userScrollEnabled = false,
  ) {
    items(count = itemCount) {
      Column {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .padding(0.dp)
            .background(
              MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
              RoundedCornerShape(12.dp),
            ),
        )
        // The text block under the cover is 68dp on a real tile — `StreamerCard`: 8dp above the title,
        // two `titleSmall` lines (2 × 20dp), 4dp, then the `labelMedium` name line (16dp). The bars
        // here used to be 8+12 plus 6+10 = 36dp, so every row of the skeleton was 32dp shorter than the
        // tile it promised and the grid jumped 34dp per row when data arrived (`04-home-loading`).
        //
        // These heights are dp, not `MaterialTheme` values on purpose: they describe the *shape* of a
        // tile, and a skeleton that grew with the type scale would be promising a layout the real tile
        // fills differently (its two title lines are the type scale's business, not the skeleton's).
        SkeletonBar(widthFraction = 0.9f, topPadding = 8.dp, height = 20.dp)
        SkeletonBar(widthFraction = 0.9f, topPadding = 0.dp, height = 20.dp)
        SkeletonBar(widthFraction = 0.55f, topPadding = 4.dp, height = 16.dp)
      }
    }
  }
}

/**
 * The list-shaped version of [StreamerGridSkeleton], for screens that render rows.
 *
 * The search screen switched from a two-column grid to a single-column list of result rows;
 * the grid skeleton would have promised a layout that never arrives, and the change of shape
 * mid-load is more distracting than no skeleton at all.
 */
@Composable
fun StreamerListSkeleton(
  modifier: Modifier = Modifier,
  itemCount: Int = 6,
) {
  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
    userScrollEnabled = false,
  ) {
    items(count = itemCount) {
      Row(
        // The numbers are `StreamerSearchCard`'s own: 2dp at the sides, 6dp above and below, a 10dp gap
        // and a 104×68 cover. The comment here claimed all of that while the code said 8dp, a 100×66
        // cover and an 8dp gap — so the cover moved 6dp left and grew 4dp when results arrived, and the
        // whole column of thumbnails flicked sideways on the frame the load finished (`11d-search-loading`).
        modifier = Modifier.padding(start = 2.dp, top = 6.dp, end = 2.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Box(
          modifier = Modifier
            .size(width = SEARCH_COVER_WIDTH, height = SEARCH_COVER_HEIGHT)
            .background(
              MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
              RoundedCornerShape(10.dp),
            ),
        )
        Column(modifier = Modifier.weight(1f)) {
          SkeletonBar(widthFraction = 0.9f, topPadding = 6.dp)
          SkeletonBar(widthFraction = 0.55f, topPadding = 8.dp, height = 10.dp)
        }
      }
    }
  }
}

@Composable
private fun SkeletonBar(
  widthFraction: Float,
  topPadding: androidx.compose.ui.unit.Dp,
  height: androidx.compose.ui.unit.Dp = 12.dp,
) {
  Box(
    modifier = Modifier
      .fillMaxWidth(widthFraction)
      .padding(top = topPadding)
      .height(height)
      .background(
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        RoundedCornerShape(4.dp),
      ),
  )
}

/** Centered spinner used for "load more" footers and inline refreshes. */
@Composable
fun InlineLoader(modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 56.dp) {
  Box(modifier = modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
  }
}
