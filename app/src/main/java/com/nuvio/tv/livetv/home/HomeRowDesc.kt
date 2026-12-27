package com.nuvio.tv.livetv.home

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/**
 * A Live TV, Sports or On Demand row's line in Reorder Home Catalogs: "Sports · up to 20 games", or just
 * "Sports" for a row that shows everything ([HomeLiveRow.ALL] is 0, which read "up to 0 games").
 */
@Composable
internal fun homeRowDesc(@StringRes desc: Int, type: String, limit: Int): String =
    if (limit == HomeLiveRow.ALL) type else stringResource(desc, type, limit)
