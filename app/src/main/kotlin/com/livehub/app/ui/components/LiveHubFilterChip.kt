package com.livehub.app.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * The one chip in the app: a filled pill, no border, brand container when selected.
 *
 * There were seventeen raw `FilterChip` call sites and they had drifted into two languages for the
 * same state: the home group row showed selection as a pink fill, the partition row as a pink fill
 * *plus a check icon*, and both drew an outline while unselected. Ten or thirty outlined pills on a
 * page is most of what made the home screen feel busy — and two rows of the same tree looking
 * different made two levels of one control read as two kinds of control.
 *
 * Filled and borderless also makes the selected state legible on its own: the pill changes both
 * value and hue, so it needs no icon to say it is on. That is why the check mark is gone rather than
 * being moved into this component.
 */
@Composable
fun LiveHubFilterChip(
  selected: Boolean,
  onClick: () -> Unit,
  label: @Composable () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
) {
  FilterChip(
    selected = selected,
    onClick = onClick,
    label = label,
    modifier = modifier,
    enabled = enabled,
    shape = RoundedCornerShape(50),
    // No outline: an unselected chip is a filled pill one shade off the page, which is exactly the
    // amount of structure a filter needs. The border was the loudest repeating element on screen.
    border = null,
    colors = FilterChipDefaults.filterChipColors(
      containerColor = MaterialTheme.colorScheme.surfaceVariant,
      labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
      selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
      selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ),
  )
}

/**
 * The same pill, for a one-tap action rather than a filter.
 *
 * The search screen's 最近搜索 row drew Material's stock `AssistChip`, which has an outline, about 70dp
 * below the platform row's filled, borderless pills. Two chip styles on one screen, at the same size,
 * and the outlined one — the *secondary* control — is the heavier of the two: the eye found the recent
 * keywords before the platform switcher. `AssistChip` is still the right component (it is an action, and
 * it publishes the right role and ripple); only its colours and border change, so the app has one pill
 * language again.
 */
@Composable
fun LiveHubAssistChip(
  onClick: () -> Unit,
  label: @Composable () -> Unit,
  modifier: Modifier = Modifier,
) {
  AssistChip(
    onClick = onClick,
    label = label,
    modifier = modifier,
    shape = RoundedCornerShape(50),
    border = null,
    colors = AssistChipDefaults.assistChipColors(
      containerColor = MaterialTheme.colorScheme.surfaceVariant,
      labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ),
  )
}
