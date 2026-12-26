// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.personal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalDataTest {

    @Test
    fun aContactSurvivesTheVCardWithItsSpecialCharacters() {
        val person = PersonalData.Person(
            given = "Q;x",
            family = "Smith,Jane",
            display = "Jane Smith",
            phones = listOf(PersonalData.Phone("+91 98765 43210", 2)),
            emails = listOf(PersonalData.Mail("a,b@example.com", 1)),
            company = "Acme; Ltd",
            note = "line one\nline two with a \\ backslash",
        )
        val back = PersonalData.parseVCards(PersonalData.vCard(person)).single()
        assertEquals("Smith,Jane", back.family)
        assertEquals("Q;x", back.given)
        assertEquals("Jane Smith", back.display)
        assertEquals(person.phones, back.phones)
        assertEquals(person.emails, back.emails)
        assertEquals("Acme; Ltd", back.company)
        assertEquals(person.note, back.note)
    }

    @Test
    fun foldedLinesAreJoined() {
        val text = "BEGIN:VCARD\r\nFN:Ann\r\nNOTE:abc\r\n def\r\nEND:VCARD\r\n"
        assertEquals("abcdef", PersonalData.parseVCards(text).single().note)
    }

    @Test
    fun phoneTypesAreRead() {
        val text = "BEGIN:VCARD\nFN:T\nTEL;TYPE=WORK,VOICE:1\nTEL;TYPE=HOME:2\nTEL;TYPE=CELL:3\nEND:VCARD\n"
        assertEquals(listOf(3, 1, 2), PersonalData.parseVCards(text).single().phones.map { it.type })
    }

    @Test
    fun csvKeepsQuotesCommasAndLineBreaks() {
        val body = "Hello, \"friend\"\nsee you"
        val line = PersonalData.csvLine(listOf("+1555", "1700000000000", body))
        val rows = PersonalData.parseCsv("address,date,body\r\n$line\r\n")
        assertEquals(listOf("address", "date", "body"), rows[0])
        assertEquals(body, rows[1][2])
        assertEquals(2, rows.size)
    }

    @Test
    fun phoneKeysIgnoreFormatting() {
        assertEquals("p:919876543210", PersonalData.phoneKey("+91 98765-43210"))
        assertNull(PersonalData.phoneKey("12"))
    }

    @Test
    fun aPersonIsKnownByTheirNumbersOrTheirName() {
        val withPhone = PersonalData.Person("", "", "Ann", listOf(PersonalData.Phone("9876543210", 2)), emptyList(), "", "")
        assertEquals(listOf("p:9876543210"), withPhone.keys())
        val nameOnly = PersonalData.Person("", "", " Ben ", emptyList(), emptyList(), "", "")
        assertEquals(listOf("n:ben"), nameOnly.keys())
    }

    @Test
    fun callAndMessageKeysAreStable() {
        assertEquals(PersonalData.callKey("1", 5L, 2), PersonalData.callKey("1", 5L, 2))
        assertTrue(PersonalData.smsKey("1", 5L, 1, "hi") != PersonalData.smsKey("1", 5L, 2, "hi"))
    }
}
