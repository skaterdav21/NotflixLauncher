package com.nuvio.tv.livetv.home

/**
 * A Sports row that shows several leagues. Its source is `leagues:<id>,<id>,…`, next to the
 * single-league `league:<id>` and single-sport `sport:<SPORT>` sources.
 */
object HomeSportsSource {
    const val LEAGUES_PREFIX = "leagues:"

    fun leagues(ids: Collection<String>): String = LEAGUES_PREFIX + ids.distinct().joinToString(",")

    fun isLeagues(source: String): Boolean = source.startsWith(LEAGUES_PREFIX)

    fun leagueIds(source: String): Set<String> =
        source.removePrefix(LEAGUES_PREFIX).split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
}
