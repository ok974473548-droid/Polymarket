package com.kontur.market

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/** 3.15, блок «Общие элементы»: what errors say, how long the strip stays, letters, dates, retries and the network. */
class CommonBlockLogicTest {
    @Test fun networkErrorsSayWhatHappened() {
        assertEquals(NetworkFailure.TIMEOUT, networkFailureOf(java.net.SocketTimeoutException()))
        assertEquals(NetworkFailure.UNREACHABLE, networkFailureOf(java.net.ConnectException()))
        assertEquals(NetworkFailure.UNREACHABLE, networkFailureOf(java.net.UnknownHostException()))
        assertEquals(NetworkFailure.BROKEN, networkFailureOf(java.io.IOException()))
        // «проверьте интернет» only when the phone really has none
        assertTrue(networkErrorText(NetworkFailure.TIMEOUT, false).startsWith("Нет интернета"))
        assertTrue(networkErrorText(NetworkFailure.TIMEOUT, true).startsWith("Сервер не ответил"))
        assertTrue(networkErrorText(NetworkFailure.UNREACHABLE, true).contains("выключен или перезапускаться"))
        assertFalse(networkErrorText(NetworkFailure.BROKEN, true).contains("интернет"))
    }

    @Test fun serverErrorsAreTold() {
        assertTrue(serverErrorText(503).startsWith("Сервер перезапускается"))
        assertEquals("Сбой на сервере (500)", serverErrorText(500))
        assertEquals("Не найдено на сервере (404)", serverErrorText(404))
        assertTrue(serverErrorText(429).contains("подождите"))
        assertEquals("Ошибка сервера (418)", serverErrorText(418))
    }

    @Test fun theStripStaysLongerForLongWordsUndoAndTalkBack() {
        assertEquals(UNDO_MILLIS, undoMillis("Заявка отменена", false, false))
        assertEquals(UNDO_MILLIS + 1000, undoMillis("Заявка отменена", true, false))
        assertTrue(undoMillis("x".repeat(90), false, false) > UNDO_MILLIS)
        assertEquals(9000L, undoMillis("x".repeat(500), true, false))
        assertEquals(2 * undoMillis("Готово", true, false), undoMillis("Готово", true, true))
    }

    @Test fun aPictureFallsBackToTheFirstLetter() {
        assertEquals("B", pictureLetter("bitcoin above 120K?"))
        assertEquals("В", pictureLetter("«Выборы в Чили»"))
        assertEquals("2", pictureLetter(" 2026 World Cup"))
        assertNull(pictureLetter("   "))
        assertNull(pictureLetter(null))
    }

    @Test fun datesAreSaidTheSameWayEverywhere() {
        val utc = ZoneOffset.UTC
        val now = Instant.parse("2026-12-08T15:00:00Z").epochSecond
        assertEquals("только что", Fmt.ago(now - 20, now, utc))
        assertEquals("5 мин назад", Fmt.ago(now - 300, now, utc))
        assertEquals("3 ч назад", Fmt.ago(now - 3 * 3600, now, utc))
        assertEquals("вчера в 14:05", Fmt.ago(Instant.parse("2026-12-07T14:05:00Z").epochSecond, now, utc))
        assertEquals("4 дн назад", Fmt.ago(Instant.parse("2026-12-04T10:00:00Z").epochSecond, now, utc))
        assertEquals("12 ноя", Fmt.ago(Instant.parse("2026-11-12T10:00:00Z").epochSecond, now, utc))
        assertEquals("12 дек 2025", Fmt.ago(Instant.parse("2025-12-12T10:00:00Z").epochSecond, now, utc))
        // the old helpers now say it the same way
        assertEquals("2 мин назад", ratingAge(0, 125))
        assertEquals("только что", historyAgo(100.0, 110.0))
    }

    @Test fun staleDataSaysWhenItIsFrom() {
        val utc = ZoneOffset.UTC
        val now = Instant.parse("2026-12-08T15:00:00Z").toEpochMilli()
        assertEquals("Не обновилось · данные 12 мин назад", staleText(now - 12 * 60_000, now, utc))
        assertEquals("Не обновилось · данные от 12 ноя", staleText(Instant.parse("2026-11-12T10:00:00Z").toEpochMilli(), now, utc))
        assertEquals("Не обновилось — показаны прошлые данные", staleText(0, now, utc))
    }

    @Test fun anErrorTriesAgainLessAndLessOften() {
        assertEquals(listOf(15, 30, 60, 60), (0..3).map(::errorRetrySeconds))
    }

    @Test fun theNetworkComingBackCountsOnce() {
        val start = NetworkWatch.returns
        NetworkWatch.changed(false)
        assertFalse(NetworkWatch.online)
        NetworkWatch.changed(false)
        NetworkWatch.changed(true)
        NetworkWatch.changed(true)
        assertTrue(NetworkWatch.online)
        assertEquals(start + 1, NetworkWatch.returns)
    }

    @Test fun badgeTonesAreDistinct() {
        assertEquals(BadgeTone.entries.size, BadgeTone.entries.map { badgeColors(it).first }.toSet().size)
    }
}
