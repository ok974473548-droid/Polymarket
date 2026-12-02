package com.kontur.market

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun StableCopyProfileFixture(api: Api, profiles: JSONArray, trades: JSONArray) {
    val loadedProfiles = remember(profiles) { Loaded<List<JSONObject>>().apply { data = profiles.list() } }
    val loadedTrades = remember(trades) { Loaded<List<JSONObject>>().apply { data = trades.list() } }
    CopyProfileBody(
        api = api,
        id = profiles.optJSONObject(0)?.optInt("id") ?: 0,
        profiles = loadedProfiles,
        rows = loadedTrades,
        tab = "copies",
        status = "",
        signedOut = {},
        open = {},
        selectTab = {},
        selectStatus = {},
    )
}
