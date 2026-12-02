package com.kontur.market

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AdminPageParityTest {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6.copy(screenWidth = 824, screenHeight = 1678, density = Density.XHIGH),
        theme = "android:Theme.Material.NoActionBar", maxPercentDifference = .1)
    private val fixture get() = JSONObject(checkNotNull(javaClass.getResource("/fixtures/admin_parity.json")).readText())

    private fun frame(name: String) {
        val data = fixture
        val invites = data.getJSONArray("invites").list()
        val users = data.getJSONArray("users").list()
        val error = if (name.startsWith("error")) "Раздел временно недоступен" else null
        val member = users[1]
        if (name in setOf("revoked","block","blocked","unblocked","delete","deleted")) invites.first().put("status","revoked")
        if (name == "blocked") member.put("blocked",true)
        val rows = if (name == "deleted") users.filter { it.optInt("id") != 3 } else users
        val loading = name == "loading" || error != null
        val empty = name.startsWith("empty")
        val anchor = when (name) {
            "users","deleted","unblocked","blocked","block","delete","empty-users","error-users" -> 2
            "revoked","revoke" -> 1
            else -> 0
        }
        paparazzi.snapshot {
            CompositionLocalProvider(LocalStill provides true, LocalContentColor provides Nb.text) {
                NebulaTheme {
                    Box(Modifier.fillMaxSize().background(Nb.bg)) {
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f)) {
                                when {
                                    name == "guest" || name == "login" -> PeopleAccess("", {}, {})
                                    name == "member" || name == "joined" -> PeopleAccess("Vega", {}, {}, join = name == "joined")
                                    name.startsWith("join") || name == "invalid" -> JoinBody(name == "join-loading",
                                        if (name == "invalid") "Срок приглашения истёк" else null,
                                        if (name == "join-rejected") "Логин уже занят" else null, false, {}, {},
                                        initialName = if (name in setOf("join-mismatch","join-rejected")) "Polaris" else "",
                                        initialPassword = if (name in setOf("join-mismatch","join-rejected")) "test-only-sample" else "",
                                        initialRepeat = when(name) {"join-rejected" -> "test-only-sample"; "join-mismatch" -> "test-only-other"; else -> ""},
                                        initialError = if(name == "join-mismatch") "Пароли не совпадают" else null) { _,_ -> }
                                    else -> AdminBody(if (loading) null else if (empty) emptyList() else invites,
                                        if (loading) null else if (empty) emptyList() else rows, error,error,"Orion",{},{},{},{},
                                        rememberLazyListState(anchor),data.getDouble("now"))
                                }
                            }
                            SiteDock(Tab.HOME, false, {}, {}, {}, {})
                        }
                        val issued = data.getJSONObject("issued")
                        when {
                            name == "login" -> PilotLoginSheet(Api(paparazzi.context), {}, {}, {})
                            name.startsWith("invite") || name == "copied" -> AdminInviteSheet(
                                if (name in setOf("invite","invite-options")) "" else "Для команды", {},
                                if (name in setOf("invite","invite-options")) "7" else "3", {},
                                if (name == "invite-link" || name == "copied") "https://nebula.example/join?invite=fixture%2Binvite%2F42" else null,
                                issued.opt("expires"), if (name == "invite-error") "Не удалось создать приглашение" else null,
                                false, {}, {}, {}, selectOpen = name == "invite-options", initialCopied = name == "copied")
                            name == "revoke" -> AdminConfirmation(AdminAction.revoke(41), {}, {})
                            name == "block" -> AdminConfirmation(AdminAction.block(member), {}, {})
                            name == "delete" -> AdminConfirmation(AdminAction.delete(users[2]), {}, {})
                        }
                    }
                }
            }
        }
    }

    @Test fun main() = frame("main")
    @Test fun users() = frame("users")
    @Test fun empty() = frame("empty")
    @Test fun emptyUsers() = frame("empty-users")
    @Test fun error() = frame("error")
    @Test fun errorUsers() = frame("error-users")
    @Test fun loading() = frame("loading")
    @Test fun invite() = frame("invite")
    @Test fun inviteDays() = frame("invite-days")
    @Test fun inviteOptions() = frame("invite-options")
    @Test fun inviteError() = frame("invite-error")
    @Test fun inviteLink() = frame("invite-link")
    @Test fun copied() = frame("copied")
    @Test fun revoke() = frame("revoke")
    @Test fun revoked() = frame("revoked")
    @Test fun block() = frame("block")
    @Test fun blocked() = frame("blocked")
    @Test fun unblocked() = frame("unblocked")
    @Test fun delete() = frame("delete")
    @Test fun deleted() = frame("deleted")
    @Test fun guest() = frame("guest")
    @Test fun login() = frame("login")
    @Test fun member() = frame("member")
    @Test fun invalid() = frame("invalid")
    @Test fun joined() = frame("joined")
    @Test fun join() = frame("join")
    @Test fun joinLoading() = frame("join-loading")
    @Test fun joinMismatch() = frame("join-mismatch")
    @Test fun joinRejected() = frame("join-rejected")

    @Test fun adminContracts() {
        val row=fixture.getJSONArray("users").getJSONObject(1)
        val block=AdminAction.block(row)
        assertEquals("user/block",block.path)
        assertTrue(block.body().getBoolean("blocked"))
        assertFalse(AdminAction.block(row.put("blocked", true)).body().getBoolean("blocked"))
        assertEquals("Vega",row.getString("username"))
        assertEquals("{\"id\":2}",AdminAction.delete(row).body().toString())
        assertEquals(listOf("1","3","7","30"),invitationDurations.map { it.first })
    }
}
