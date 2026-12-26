// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.personal

import android.content.ContentProviderOperation
import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import java.io.File

/** Contacts as one vCard file (3.0). Restore adds the contacts that are not on the phone yet, found by phone number or name. */
object ContactsBackup {

    private const val BATCH = 300

    private class Builder {
        var display = ""
        var given = ""
        var family = ""
        var company = ""
        var note = ""
        val phones = ArrayList<PersonalData.Phone>()
        val emails = ArrayList<PersonalData.Mail>()

        fun build() = PersonalData.Person(given, family, display, phones.toList(), emails.toList(), company, note)
    }

    fun export(context: Context, file: File): Int {
        val people = readAll(context)
        file.bufferedWriter(Charsets.UTF_8).use { w -> people.forEach { w.write(PersonalData.vCard(it)) } }
        return people.size
    }

    private fun readAll(context: Context): List<PersonalData.Person> {
        val byRaw = LinkedHashMap<Long, Builder>()
        val cursor = context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(
                ContactsContract.Data.RAW_CONTACT_ID,
                ContactsContract.Data.MIMETYPE,
                ContactsContract.Data.DATA1,
                ContactsContract.Data.DATA2,
                ContactsContract.Data.DATA3,
            ),
            null,
            null,
            ContactsContract.Data.RAW_CONTACT_ID,
        ) ?: return emptyList()
        cursor.use { c ->
            while (c.moveToNext()) {
                val raw = c.getLong(0)
                val mime = c.getString(1) ?: continue
                val b = byRaw.getOrPut(raw) { Builder() }
                val d1 = c.getString(2).orEmpty()
                val type = if (c.isNull(3)) 0 else c.getInt(3)
                when (mime) {
                    StructuredName.CONTENT_ITEM_TYPE -> {
                        b.display = d1
                        b.given = c.getString(3).orEmpty()
                        b.family = c.getString(4).orEmpty()
                    }
                    Phone.CONTENT_ITEM_TYPE -> if (d1.isNotBlank()) b.phones.add(PersonalData.Phone(d1, type))
                    Email.CONTENT_ITEM_TYPE -> if (d1.isNotBlank()) b.emails.add(PersonalData.Mail(d1, type))
                    Organization.CONTENT_ITEM_TYPE -> b.company = d1
                    Note.CONTENT_ITEM_TYPE -> b.note = d1
                }
            }
        }
        return byRaw.values.map { it.build() }.filter { it.display.isNotBlank() || it.phones.isNotEmpty() || it.emails.isNotEmpty() }
    }

    fun restore(context: Context, file: File): Int {
        val people = PersonalData.parseVCards(file.readText(Charsets.UTF_8))
        val known = knownKeys(context)
        val resolver = context.contentResolver
        val ops = ArrayList<ContentProviderOperation>()
        var added = 0
        for (p in people) {
            val keys = p.keys()
            if (keys.any { it in known }) continue
            known.addAll(keys)
            val raw = ops.size
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                    .build()
            )
            ops.add(
                dataRow(raw, StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(StructuredName.DISPLAY_NAME, p.display.ifBlank { "${p.given} ${p.family}".trim() })
                    .withValue(StructuredName.GIVEN_NAME, p.given)
                    .withValue(StructuredName.FAMILY_NAME, p.family)
                    .build()
            )
            for (ph in p.phones) {
                ops.add(dataRow(raw, Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, ph.number).withValue(Phone.TYPE, ph.type).build())
            }
            for (m in p.emails) {
                ops.add(dataRow(raw, Email.CONTENT_ITEM_TYPE).withValue(Email.ADDRESS, m.address).withValue(Email.TYPE, m.type).build())
            }
            if (p.company.isNotBlank()) {
                ops.add(dataRow(raw, Organization.CONTENT_ITEM_TYPE).withValue(Organization.COMPANY, p.company).build())
            }
            if (p.note.isNotBlank()) {
                ops.add(dataRow(raw, Note.CONTENT_ITEM_TYPE).withValue(Note.NOTE, p.note).build())
            }
            added++
            // a person's operations always go in one batch, so the back references stay valid
            if (ops.size >= BATCH) {
                resolver.applyBatch(ContactsContract.AUTHORITY, ops)
                ops.clear()
            }
        }
        if (ops.isNotEmpty()) resolver.applyBatch(ContactsContract.AUTHORITY, ops)
        return added
    }

    private fun dataRow(raw: Int, mime: String): ContentProviderOperation.Builder =
        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, raw)
            .withValue(ContactsContract.Data.MIMETYPE, mime)

    /** Keys of the contacts already on the phone (numbers and names). */
    private fun knownKeys(context: Context): MutableSet<String> {
        val keys = HashSet<String>()
        context.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.NUMBER), null, null, null)?.use { c ->
            while (c.moveToNext()) PersonalData.phoneKey(c.getString(0).orEmpty())?.let(keys::add)
        }
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.DATA1),
            ContactsContract.Data.MIMETYPE + " = ?",
            arrayOf(StructuredName.CONTENT_ITEM_TYPE),
            null,
        )?.use { c ->
            while (c.moveToNext()) PersonalData.nameKey(c.getString(0).orEmpty())?.let(keys::add)
        }
        return keys
    }
}
